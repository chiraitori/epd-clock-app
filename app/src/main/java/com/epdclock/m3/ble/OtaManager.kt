package com.epdclock.m3.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.epdclock.m3.protocol.EpdProtocol
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Firmware update transport.
 *
 * Two independent state machines are implemented:
 *
 *  * **nRF52 — Nordic Secure DFU.** This follows the public Nordic protocol
 *    used by the reference web client: select object, create object, stream
 *    the packet characteristic, verify the CRC and execute. Packets from a
 *    `.zip` are read through `manifest.json` (`dat_file` = init packet,
 *    `bin_file` = firmware).
 *  * **DA14585 — Dialog SUOTA.** The standard DA14585 SUOTA profile
 *    (`0000fef5-…`) is used: select the SPI flash with `MEM_DEV`, announce the
 *    block length with `PATCH_LEN`, stream `[blockIndex LE, data…]` blocks to
 *    `PATCH_DATA` and wait for the `SERV_STATUS` end bit. The spec also lists
 *    `0000221f-…` as a DA14585 DFU service; it is accepted as an alias for the
 *    same characteristics because no byte layout is documented for it.
 *  * **HMCLOCK — in-application OTA.** The custom `0xFF00` service carries the
 *    update on the same `0xFF01` long value the clock uses for commands: `0xA0`
 *    erases the inactive image, `0xA2`/`0xA3` write each 256-byte page and
 *    `0xA4` restarts the clock. The app link must be released first.
 *
 * Note: the reference web app only implements Nordic Secure DFU. The DA14585
 * path below is written from Dialog's documented SUOTA profile and is
 * therefore defensive: it refuses to write when the expected characteristics
 * are missing instead of guessing a layout.
 */
class OtaManager(context: Context) {

  private val appContext = context.applicationContext
  private val bluetoothManager =
    appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val operationMutex = Mutex()

  private val _progress = MutableStateFlow(
    OtaProgress(OtaPhase.IDLE, 0, "Select a firmware package to begin."),
  )
  val progress: StateFlow<OtaProgress> = _progress.asStateFlow()

  private val _lastError = MutableStateFlow<String?>(null)
  val lastError: StateFlow<String?> = _lastError.asStateFlow()

  // ------------------------------------------------------------ package I/O

  /** Reads and parses a `.zip` package or a raw `.bin` file. */
  fun loadPackage(
    uri: Uri,
    target: OtaTarget? = null,
    imageType: String = IMAGE_APPLICATION,
  ): OtaPackage {
    val name = uri.lastPathSegment?.substringAfterLast('/') ?: "firmware"
    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
      ?: throw OtaException("Could not open $name")
    return parsePackage(bytes, name, target, imageType)
  }

  /** Loads the bundled `hmclock.img` firmware packaged in app assets. */
  fun loadBundledHmClockPackage(assetName: String = "hmclock.img"): OtaPackage {
    val bytes = appContext.assets.open(assetName).use { it.readBytes() }
    return parseHmClockReleaseBytes(bytes, assetName, versionLabel = "Tích hợp")
  }

  /** Parses an HMCLOCK `.img` / `.bin` downloaded from GitHub Releases or bundled assets. */
  fun parseHmClockReleaseBytes(
    bytes: ByteArray,
    sourceName: String,
    versionLabel: String? = null,
    buildCodeHint: Int? = null,
    isNrf52811: Boolean? = null,
  ): OtaPackage {
    val pkg = parsePackage(bytes, sourceName, OtaTarget.HMCLOCK_OTA)
    val image = pkg.firmware
    val detectedArch = pkg.arch.takeIf { it != EpdProtocol.HmClockArch.UNKNOWN }
      ?: EpdProtocol.detectHmClockArch(image)
    val resolvedNrf = isNrf52811 ?: (detectedArch == EpdProtocol.HmClockArch.NRF52811)
    val resolvedBuild = pkg.buildCode
      ?: buildCodeHint?.takeIf { it > 0 }
      ?: EpdProtocol.hmClockPackageBuild(bytes, isNrf52811 = resolvedNrf)
      ?: EpdProtocol.hmClockBuildForTag(versionLabel?.removePrefix("GitHub ")?.trim(), isNrf52811 = resolvedNrf)
    val crcHex = if (image.size > EpdProtocol.HMCLOCK_OTA_HEADER) {
      val code = image.copyOfRange(EpdProtocol.HMCLOCK_OTA_HEADER, image.size)
      "%08X".format(EpdProtocol.crc32(code))
    } else {
      null
    }
    val buildTag = EpdProtocol.formatHmClockBuild(resolvedBuild, isNrf52811 = resolvedNrf)
    val knownTag = EpdProtocol.hmClockTagForBuild(resolvedBuild, isNrf52811 = resolvedNrf)
    val ver = when {
      !versionLabel.isNullOrBlank() && buildTag != null && crcHex != null ->
        if (knownTag != null && versionLabel.contains(knownTag)) {
          "$versionLabel (build #$resolvedBuild · CRC $crcHex)"
        } else {
          "$versionLabel · $buildTag (CRC $crcHex)"
        }
      !versionLabel.isNullOrBlank() && crcHex != null -> "$versionLabel (CRC $crcHex)"
      buildTag != null && crcHex != null -> "$buildTag (CRC $crcHex)"
      !versionLabel.isNullOrBlank() -> versionLabel
      crcHex != null -> "CRC $crcHex"
      else -> pkg.version
    }
    return OtaPackage(
      target = pkg.target,
      images = pkg.images,
      version = ver,
      sourceName = sourceName,
      buildCode = resolvedBuild,
      arch = detectedArch,
    )
  }

  /**
   * Parses an in-memory package. `target` overrides detection; when omitted the
   * file name decides (anything mentioning DA14585/Dialog/SUOTA becomes SUOTA,
   * everything else is treated as Nordic).
   */
  fun parsePackage(
    data: ByteArray,
    name: String = "firmware",
    target: OtaTarget? = null,
    imageType: String = IMAGE_APPLICATION,
  ): OtaPackage {
    if (data.isEmpty()) throw OtaException("The selected file is empty")
    if (isZip(data)) return parseZip(data, name, target, imageType)
    val resolved = target ?: guessTarget(name)
    if (resolved == OtaTarget.NRF52_SECURE_DFU) {
      throw OtaException(
        "A raw .bin has no init packet. Select a .zip Secure DFU package instead.",
      )
    }
    if (resolved == OtaTarget.HMCLOCK_OTA) {
      val image = prepareHmClockImage(data)
      val detectedArch = EpdProtocol.detectHmClockArch(image)
      val isNrf = detectedArch == EpdProtocol.HmClockArch.NRF52811
      val detectedBuild = EpdProtocol.hmClockPackageBuild(data, isNrf52811 = isNrf)
        ?: EpdProtocol.hmClockPackageBuild(image, isNrf52811 = isNrf)
      return OtaPackage(
        target = resolved,
        images = listOf(OtaImage(name = name, firmware = image)),
        version = EpdProtocol.formatHmClockBuild(detectedBuild, isNrf52811 = isNrf),
        sourceName = name,
        buildCode = detectedBuild,
        arch = detectedArch,
      )
    }
    return OtaPackage(
      target = resolved,
      images = listOf(OtaImage(name = name, firmware = data)),
      sourceName = name,
    )
  }

  /**
   * HMCLOCK OTA expects a 64-byte image header followed by the raw firmware.
   * Files that already carry the `70 51 AA` magic (the SDK's `.img`) are used
   * verbatim; a raw `.bin` gets a synthesized header.
   */
  private fun prepareHmClockImage(data: ByteArray): ByteArray =
    if (EpdProtocol.isHmClockImage(data)) data else EpdProtocol.buildHmClockImage(data)

  private fun parseZip(
    data: ByteArray,
    name: String,
    targetHint: OtaTarget?,
    imageType: String,
  ): OtaPackage {
    val entries = readZipEntries(data)
    val manifestEntry = entries.entries
      .firstOrNull { it.key.substringAfterLast('/').equals("manifest.json", true) }
      ?.value

    if (manifestEntry == null) {
      val target = targetHint ?: guessTarget(name)
      if (target == OtaTarget.NRF52_SECURE_DFU) {
        throw OtaException("manifest.json is missing from this update package")
      }
      val firmware = entries.entries
        .filter { it.key.endsWith(".bin", true) || it.key.endsWith(".img", true) }
        .maxByOrNull { it.value.size }
        ?.value
        ?: throw OtaException("The ZIP contains no firmware .bin or .img file")
      return OtaPackage(
        target = target,
        images = listOf(
          OtaImage(
            name = name,
            firmware = if (target == OtaTarget.HMCLOCK_OTA) prepareHmClockImage(firmware) else firmware,
          ),
        ),
        sourceName = name,
      )
    }

    val root = try {
      JSONObject(String(manifestEntry, Charsets.UTF_8))
    } catch (error: Exception) {
      throw OtaException("manifest.json is not valid JSON", error)
    }
    val manifest = root.optJSONObject("manifest") ?: root

    val images = ArrayList<OtaImage>()
    for (type in NORDIC_IMAGE_ORDER) {
      val entry = manifest.optJSONObject(type) ?: continue
      val binName = entry.optString("bin_file")
      val datName = entry.optString("dat_file")
      val firmware = binName.takeIf { it.isNotBlank() }?.let { entries[it] } ?: continue
      val init = datName.takeIf { it.isNotBlank() }?.let { entries[it] }
      images += OtaImage(name = type, firmware = firmware, initPacket = init)
    }

    if (images.isEmpty()) {
      // Unknown manifest shape: fall back to the largest binary in the archive.
      val firmware = entries.entries
        .filter { it.key.endsWith(".bin", true) }
        .maxByOrNull { it.value.size }
        ?.value
        ?: throw OtaException("The package contains no firmware image")
      images += OtaImage(name = imageType, firmware = firmware)
    }

    val version = manifest.optJSONObject(IMAGE_APPLICATION)
      ?.optString("fw_version")
      ?.takeIf { it.isNotBlank() }

    return OtaPackage(
      target = targetHint ?: guessTarget(name),
      images = images,
      version = version,
      sourceName = name,
    )
  }

  private fun readZipEntries(data: ByteArray): Map<String, ByteArray> {
    val result = LinkedHashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(data)).use { zip ->
      var entry = zip.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          val bytes = zip.readBytes()
          result[entry.name] = bytes
          val base = entry.name.substringAfterLast('/')
          if (base != entry.name) result.putIfAbsent(base, bytes)
        }
        zip.closeEntry()
        entry = zip.nextEntry
      }
    }
    return result
  }

  private fun isZip(data: ByteArray): Boolean =
    data.size >= 4 &&
      data[0].toInt() == 0x50 && data[1].toInt() == 0x4B &&
      data[2].toInt() in intArrayOf(0x03, 0x05) && data[3].toInt() in intArrayOf(0x04, 0x06)

  private fun guessTarget(name: String): OtaTarget {
    val lower = name.lowercase()
    return when {
      lower.contains("hmclock") || lower.contains("hm_clock") -> OtaTarget.HMCLOCK_OTA
      lower.contains("da145") || lower.contains("dialog") || lower.contains("suota") ->
        OtaTarget.DA14585_SUOTA
      else -> OtaTarget.NRF52_SECURE_DFU
    }
  }

  // ------------------------------------------------------------- public API

  /**
   * Flashes [pkg] to the clock at [address]. [address] is the normal application
   * address: Nordic firmware is asked to switch into its bootloader through the
   * buttonless characteristic, and the DFU target is discovered by scanning.
   */
  suspend fun flash(address: String, pkg: OtaPackage) {
    operationMutex.withLock {
      requireConnectPermission()
      _lastError.value = null
      report(OtaPhase.CONNECTING, 0, "Connecting to $address…", 0, pkg.firmwareSize)
      try {
        when (pkg.target) {
          OtaTarget.NRF52_SECURE_DFU -> flashNordic(address, pkg)
          OtaTarget.DA14585_SUOTA -> flashDa14585(address, pkg)
          OtaTarget.HMCLOCK_OTA -> flashHmClock(address, pkg)
        }
        report(
          OtaPhase.COMPLETED,
          100,
          "Update sent. The clock restarts automatically.",
          pkg.firmwareSize,
          pkg.firmwareSize,
        )
      } catch (error: CancellationException) {
        report(OtaPhase.ABORTED, 0, "Update cancelled.")
        throw error
      } catch (error: Exception) {
        val message = error.message ?: "Firmware update failed"
        _lastError.value = message
        log("OTA failed: $message")
        report(OtaPhase.FAILED, 0, message)
        throw if (error is OtaException) error else OtaException(message, error)
      } finally {
        closeGatt()
      }
    }
  }

  /** Aborts the running transfer and drops the link. */
  fun cancel() {
    closeGatt()
  }

  fun close() {
    runCatching { scope.cancel() }
    closeGatt()
  }

  // ------------------------------------------------------ Nordic Secure DFU

  private suspend fun flashNordic(address: String, pkg: OtaPackage) {
    var session = openNordicSession(address, allowButtonless = true)
    val total = pkg.firmwareSize
    var done = 0L

    fun progress(phase: OtaPhase, message: String) {
      val percent = if (total <= 0) 0 else ((done * 100) / total).toInt()
      report(phase, percent, message, done, total)
    }

    for ((index, image) in pkg.images.withIndex()) {
      if (index > 0) {
        closeGatt()
        progress(OtaPhase.CONNECTING, "Waiting for the bootloader…")
        val nextAddress = scanForDfuAddress(address)
        session = openNordicSession(nextAddress, allowButtonless = false)
      }

      image.initPacket?.let { init ->
        progress(OtaPhase.TRANSFERRING_INIT, "Sending update metadata…")
        dfuTransfer(session.control, session.packet, init, isInit = true) { sent ->
          report(
            OtaPhase.TRANSFERRING_INIT,
            if (total <= 0) 0 else (((done + sent) * 100) / total).toInt(),
            "Sending update metadata…",
            done + sent,
            total,
          )
        }
        done += init.size
        progress(OtaPhase.TRANSFERRING_FIRMWARE, "Verifying firmware details…")
      }

      progress(OtaPhase.TRANSFERRING_FIRMWARE, "Sending firmware…")
      dfuTransfer(session.control, session.packet, image.firmware, isInit = false) { sent ->
        report(
          OtaPhase.TRANSFERRING_FIRMWARE,
          if (total <= 0) 0 else (((done + sent) * 100) / total).toInt(),
          "Sending firmware…",
          done + sent,
          total,
        )
      }
      done += image.firmware.size
    }

    // The bootloader resets right after the final EXECUTE.
    if (withTimeoutOrNull(RESET_TIMEOUT_MS) { disconnectSignal?.await() } == null) {
      log("The clock has not restarted yet; reconnect to verify the update.")
    }
  }

  private class DfuSession(
    val gatt: BluetoothGatt,
    val control: BluetoothGattCharacteristic,
    val packet: BluetoothGattCharacteristic,
  )

  private suspend fun openNordicSession(address: String, allowButtonless: Boolean): DfuSession {
    var gatt = connect(address)
    var service = gatt.getService(EpdProtocol.NRF52_DFU_SERVICE)
    if (service == null) {
      if (!allowButtonless) {
        throw OtaException("The clock is not in DFU mode")
      }
      enterDfuMode(gatt)
      closeGatt()
      report(OtaPhase.CONNECTING, 0, "Waiting for the clock to restart in DFU mode…")
      val dfuAddress = scanForDfuAddress(address)
      gatt = connect(dfuAddress)
      service = gatt.getService(EpdProtocol.NRF52_DFU_SERVICE)
        ?: throw OtaException("The clock did not expose the Nordic Secure DFU service")
    }
    val control = service.getCharacteristic(DFU_CONTROL_UUID)
      ?: throw OtaException("The DFU control characteristic is missing")
    val packet = service.getCharacteristic(DFU_PACKET_UUID)
      ?: throw OtaException("The DFU packet characteristic is missing")
    enableNotifications(gatt, control)
    return DfuSession(gatt, control, packet)
  }

  /**
   * Sends the buttonless "enter bootloader" command (`0x01`) and waits for the
   * application firmware to drop the link.
   */
  private suspend fun enterDfuMode(gatt: BluetoothGatt) {
    val buttonless = gatt.services
      .asSequence()
      .mapNotNull { it.getCharacteristic(DFU_BUTTONLESS_UUID) }
      .firstOrNull()
      ?: throw OtaException(
        "This clock is not in DFU mode and does not expose a buttonless DFU command",
      )
    enableNotifications(gatt, buttonless)
    writeCharacteristic(buttonless, byteArrayOf(1), withResponse = true)
    if (withTimeoutOrNull(BUTTONLESS_TIMEOUT_MS) { disconnectSignal?.await() } == null) {
      log("The clock did not restart from the buttonless command; trying to reconnect anyway.")
    }
  }

  /**
   * Secure DFU object transfer for a single init/firmware object.
   *
   *  1. `select` returns the maximum object size, the resume offset and the CRC
   *     of everything already stored.
   *  2. Complete objects are skipped; a partially written object is re-created
   *     from its beginning (the official client does the same).
   *  3. Each object is `create`d, streamed, CRC-checked and then `execute`d.
   */
  private suspend fun dfuTransfer(
    control: BluetoothGattCharacteristic,
    packet: BluetoothGattCharacteristic,
    data: ByteArray,
    isInit: Boolean,
    onBytes: (Int) -> Unit,
  ) {
    val type = if (isInit) DFU_TYPE_COMMAND else DFU_TYPE_DATA
    val select = sendControl(control, byteArrayOf(DFU_OP_SELECT, type))
    if (select.size < 12) {
      throw OtaException("The DFU bootloader returned an invalid select response")
    }
    val maxSize = EpdProtocol.readU32le(select, 0)
    val offset = EpdProtocol.readU32le(select, 4)
    val storedCrc = EpdProtocol.readU32le(select, 8)
    if (maxSize !in 1..0x100000L) {
      throw OtaException("The DFU bootloader reported an invalid object size")
    }
    if (offset > data.size) {
      throw OtaException("The clock contains data from a different, larger firmware")
    }
    val max = maxSize.toInt()
    var start = offset.toInt()

    val matches = start > 0 && EpdProtocol.crc32(data, 0, start) == storedCrc
    if (!matches) start = 0

    if (start == data.size && start > 0) {
      // Everything is already there; just commit it.
      if (matches) executeObject(control)
      onBytes(data.size)
      return
    }

    // Commit a complete but unexecuted object before resuming.
    if (start > 0 && start % max == 0) executeObject(control)

    var begin = start - start % max
    val chunkSize = (mtu - 3).coerceIn(20, 244)

    while (begin < data.size) {
      val end = minOf(begin + max, data.size)
      var attempt = 0
      while (true) {
        attempt++
        sendControl(
          control,
          byteArrayOf(DFU_OP_CREATE, type) +
            EpdProtocol.u32le((end - begin).toLong()),
        )
        var at = begin
        while (at < end) {
          val take = minOf(chunkSize, end - at)
          writeCharacteristic(packet, data.copyOfRange(at, at + take), withResponse = false)
          at += take
          onBytes(at)
        }
        val checksum = sendControl(control, byteArrayOf(DFU_OP_CALCULATE_CHECKSUM))
        val ok = checksum.size >= 8 &&
          EpdProtocol.readU32le(checksum, 0) == end.toLong() &&
          EpdProtocol.crc32(data, 0, end) == EpdProtocol.readU32le(checksum, 4)
        if (ok) {
          executeObject(control)
          break
        }
        if (attempt >= 3) {
          throw OtaException("The clock did not confirm the transferred block")
        }
        log("Checksum mismatch, resending block at $begin")
        onBytes(begin)
      }
      begin = end
    }
  }

  private suspend fun executeObject(control: BluetoothGattCharacteristic) {
    try {
      sendControl(control, byteArrayOf(DFU_OP_EXECUTE), timeoutMs = 8_000)
    } catch (error: Exception) {
      val message = error.message.orEmpty()
      // A successfully executed object can answer OPERATION_NOT_PERMITTED, and
      // the final execute may reset the link before the notification arrives.
      val tolerated = deviceDisconnected ||
        message.contains("does not allow", ignoreCase = true) ||
        message.contains("not permitted", ignoreCase = true)
      if (!tolerated) throw error
    }
  }

  private suspend fun sendControl(
    control: BluetoothGattCharacteristic,
    operation: ByteArray,
    timeoutMs: Long = 15_000,
  ): ByteArray {
    require(operation.isNotEmpty()) { "Empty DFU control operation" }
    val op = operation[0].toInt() and 0xFF
    writeCharacteristic(control, operation, withResponse = true)
    val reply = awaitControlResponse(op, timeoutMs)
    if (reply.size < 3) throw OtaException("The DFU bootloader sent a truncated response")
    val result = reply[2].toInt() and 0xFF
    if (result != DFU_RESULT_SUCCESS) {
      val detail = if (result == DFU_RESULT_EXTENDED && reply.size > 3) {
        val extended = reply[3].toInt() and 0xFF
        "extended error $extended (${extendedErrorName(extended)})"
      } else {
        resultName(result)
      }
      throw OtaException("The DFU bootloader rejected the request: $detail")
    }
    return if (reply.size > 3) reply.copyOfRange(3, reply.size) else ByteArray(0)
  }

  private suspend fun awaitControlResponse(expectedOp: Int, timeoutMs: Long): ByteArray {
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    while (SystemClock.elapsedRealtime() < deadline) {
      val remaining = deadline - SystemClock.elapsedRealtime()
      val value = withTimeoutOrNull(remaining.coerceAtLeast(1)) {
        notificationChannel.receive()
      } ?: break
      if (value.size >= 3 &&
        (value[0].toInt() and 0xFF) == DFU_RESPONSE_MARKER &&
        (value[1].toInt() and 0xFF) == expectedOp
      ) {
        return value
      }
    }
    throw OtaException("The DFU bootloader did not answer the control request")
  }

  private fun resultName(result: Int): String = when (result) {
    1 -> "operation successful"
    2 -> "opcode not supported"
    3 -> "missing or invalid parameter"
    4 -> "not enough memory"
    5 -> "object does not match the firmware"
    7 -> "invalid object type"
    8 -> "state does not allow this operation"
    10 -> "operation failed"
    11 -> "extended error"
    else -> "unknown error $result"
  }

  private fun extendedErrorName(code: Int): String = when (code) {
    0 -> "no extended error"
    1 -> "invalid error code"
    2 -> "malformed command"
    3 -> "unsupported command"
    4 -> "invalid init packet"
    5 -> "firmware version is too low"
    6 -> "hardware version mismatch"
    7 -> "softdevice mismatch"
    8 -> "init packet is not signed"
    9 -> "unsupported hash type"
    10 -> "firmware hash could not be computed"
    11 -> "unknown signature type"
    12 -> "firmware hash mismatch"
    13 -> "not enough flash space"
    else -> "unknown extended error $code"
  }

  // ------------------------------------------------------- DA14585 / SUOTA

  private suspend fun flashDa14585(address: String, pkg: OtaPackage) {
    val gatt = connect(address)
    val service = gatt.getService(SUOTA_SERVICE)
      ?: gatt.getService(EpdProtocol.DA14585_DFU_SERVICE)
      ?: throw OtaException(
        "This DA14585 clock does not expose a firmware update service",
      )

    val memDev = service.getCharacteristic(SUOTA_MEM_DEV_UUID)
    val memInfo = service.getCharacteristic(SUOTA_MEM_INFO_UUID)
    val patchLen = service.getCharacteristic(SUOTA_PATCH_LEN_UUID)
    val patchData = service.getCharacteristic(SUOTA_PATCH_DATA_UUID)
    val servStatus = service.getCharacteristic(SUOTA_SERV_STATUS_UUID)

    if (memDev == null || patchLen == null || patchData == null) {
      val found = service.characteristics.joinToString { it.uuid.toString() }
      throw OtaException(
        "The DA14585 update service does not follow the SUOTA layout. " +
          "Characteristics found: $found",
      )
    }

    memInfo?.let { characteristic ->
      val info = runCatching { readCharacteristic(characteristic) }.getOrNull()
      if (info != null) log("SUOTA memory info: ${BleManager.toHex(info)}")
    }
    servStatus?.let { status ->
      if (status.properties and
        (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
          BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
      ) {
        runCatching { enableNotifications(gatt, status) }
      }
    }

    report(OtaPhase.INITIALIZING, 0, "Preparing the external flash…", 0, pkg.firmwareSize)
    // 0x01 selects the SPI flash; the following bytes are the GPIO map, left at
    // zero so the firmware keeps its own defaults.
    writeCharacteristic(memDev, byteArrayOf(0x01, 0x00, 0x00, 0x00), withResponse = true)

    val total = pkg.firmwareSize
    var done = 0L
    // Two bytes of block counter + three bytes of ATT overhead.
    val chunkSize = (mtu - 5).coerceIn(18, 240)

    for (image in pkg.images) {
      val data = image.firmware
      var offset = 0
      var block = 0
      while (offset < data.size) {
        val blockEnd = minOf(offset + SUOTA_BLOCK_MAX, data.size)
        // SUOTA announces the size of the block that follows.
        writeCharacteristic(
          patchLen,
          byteArrayOf(
            ((blockEnd - offset) and 0xFF).toByte(),
            (((blockEnd - offset) shr 8) and 0xFF).toByte(),
          ),
          withResponse = true,
        )
        var at = offset
        while (at < blockEnd) {
          val take = minOf(chunkSize, blockEnd - at)
          val packet = byteArrayOf(
            (block and 0xFF).toByte(),
            ((block shr 8) and 0xFF).toByte(),
          ) + data.copyOfRange(at, at + take)
          writeCharacteristic(patchData, packet, withResponse = false)
          block = (block + 1) and 0xFFFF
          at += take
          done += take
          val pct = if (total <= 0) 0 else ((done * 100) / total).toInt().coerceIn(0, 100)
          report(
            OtaPhase.TRANSFERRING_FIRMWARE,
            pct,
            "Đang nạp SUOTA · $pct% (${"%.1f".format(done / 1024.0)}/${"%.1f".format(total / 1024.0)} KB)",
            done,
            total,
          )
          delay(2)
        }
        waitForSuotaBlockEnd(servStatus, SUOTA_BLOCK_TIMEOUT_MS)
        offset = blockEnd
      }
    }

    servStatus?.let { status ->
      if (status.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
        report(OtaPhase.ACTIVATING, 100, "Restarting with the new firmware…", total, total)
        runCatching { writeCharacteristic(status, byteArrayOf(0x01), withResponse = true) }
      }
    }
  }

  /**
   * Waits for the SUOTA `SERV_STATUS` to report "image end" (bit 0x02) or
   * "reboot" (bit 0x01). Devices without the status characteristic transfer
   * without this acknowledgement.
   */
  private suspend fun waitForSuotaBlockEnd(
    status: BluetoothGattCharacteristic?,
    timeoutMs: Long,
  ) {
    if (status == null) return
    if (status.properties and
      (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
        BluetoothGattCharacteristic.PROPERTY_INDICATE) == 0
    ) {
      return
    }
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    while (SystemClock.elapsedRealtime() < deadline) {
      val remaining = deadline - SystemClock.elapsedRealtime()
      val value = withTimeoutOrNull(remaining.coerceAtLeast(1)) {
        notificationChannel.receive()
      } ?: break
      if (value.isEmpty()) continue
      val bits = value[0].toInt() and 0xFF
      if (bits and SUOTA_STATUS_IMG_END != 0 || bits and SUOTA_STATUS_REBOOT != 0) return
    }
    log("No SUOTA status received for the last block; continuing.")
  }

  // -------------------------------------------------------- HMCLOCK OTA

  /**
   * HMCLOCK OTA runs on the live application link: `0xA0` erases the inactive
   * image, `0xA2`/`0xA3` carry the two halves of each 256-byte page and `0xA4`
   * finishes. The firmware only accepts these packets when the ATT MTU covers
   * the fixed 136-byte frame.
   */
  private suspend fun flashHmClock(address: String, pkg: OtaPackage) {
    val image = pkg.firmware
    if (!EpdProtocol.isHmClockImage(image)) {
      throw OtaException("This is not an HMCLOCK image (missing 70 51 AA header)")
    }
    val firmwareSize = EpdProtocol.readU32le(image, 4).toInt()
    if (firmwareSize <= 0) {
      throw OtaException("The HMCLOCK image reports an empty firmware")
    }
    if (firmwareSize > 0xFFFF) {
      throw OtaException("HMCLOCK firmware is too large ($firmwareSize bytes, limit 65535)")
    }

    val gatt = connect(address)
    if (mtu - 3 < EpdProtocol.HMCLOCK_OTA_PACKET) {
      throw OtaException(
        "The clock negotiated a ${mtu}-byte MTU; HMCLOCK updates need at least " +
          "${EpdProtocol.HMCLOCK_OTA_PACKET + 3}.",
      )
    }
    val service = gatt.getService(EpdProtocol.HMCLOCK_SERVICE)
      ?: throw OtaException("This HMCLOCK clock does not expose the 0xFF00 service")
    val longValue = service.getCharacteristic(EpdProtocol.HMCLOCK_LONG_VALUE)
      ?: throw OtaException("The HMCLOCK control channel (0xFF01) is missing")

    val total = image.size
    val totalKb = "%.1f".format(total / 1024.0)
    report(OtaPhase.INITIALIZING, 0, "Đang xóa vùng nhớ flash cũ ($totalKb KB)…", 0, total.toLong())
    writeCharacteristic(longValue, EpdProtocol.hmClockOtaBegin(firmwareSize), withResponse = true)
    delay(1_100)

    val startMs = SystemClock.elapsedRealtime()
    val totalPages = (total + EpdProtocol.HMCLOCK_OTA_PAGE - 1) / EpdProtocol.HMCLOCK_OTA_PAGE
    var pageIdx = 0
    var offset = 0
    while (offset < total) {
      val page = ByteArray(EpdProtocol.HMCLOCK_OTA_PAGE) { 0xFF.toByte() }
      val take = minOf(EpdProtocol.HMCLOCK_OTA_PAGE, total - offset)
      image.copyInto(page, 0, offset, offset + take)
      writeCharacteristic(longValue, EpdProtocol.hmClockOtaPageHead(page), withResponse = true)
      writeCharacteristic(longValue, EpdProtocol.hmClockOtaPageTail(page), withResponse = true)
      delay(12)
      offset += take
      pageIdx += 1
      val pct = ((offset * 100) / total).coerceIn(0, 100)
      val elapsedSec = ((SystemClock.elapsedRealtime() - startMs) / 1000.0).coerceAtLeast(0.05)
      val kbps = (offset / 1024.0) / elapsedSec
      val etaSec = if (kbps > 0.1 && offset < total) ((total - offset) / 1024.0 / kbps).toInt().coerceAtLeast(1) else 0
      val sentKb = "%.1f".format(offset / 1024.0)
      val speedPart = if (kbps > 0.1) " · %.1f KB/s".format(kbps) else ""
      val etaPart = if (etaSec > 0) " · ~${etaSec}s" else ""
      report(
        OtaPhase.TRANSFERRING_FIRMWARE,
        pct,
        "Gói $pageIdx/$totalPages · $sentKb / $totalKb KB$speedPart$etaPart",
        offset.toLong(),
        total.toLong(),
      )
    }

    report(OtaPhase.ACTIVATING, 100, "Đã nạp 100% — Đang khởi động lại đồng hồ…", total.toLong(), total.toLong())
    runCatching { writeCharacteristic(longValue, EpdProtocol.hmClockOtaEnd(), withResponse = true) }
  }

  // ------------------------------------------------------------- GATT glue

  @Volatile private var gatt: BluetoothGatt? = null
  @Volatile private var connectSignal: CompletableDeferred<Unit>? = null
  @Volatile private var disconnectSignal: CompletableDeferred<Unit>? = null
  @Volatile private var discoverSignal: CompletableDeferred<Unit>? = null
  @Volatile private var mtuSignal: CompletableDeferred<Int>? = null
  @Volatile private var writeSignal: CompletableDeferred<Int>? = null
  @Volatile private var readSignal: CompletableDeferred<ByteArray>? = null
  @Volatile private var descriptorSignal: CompletableDeferred<Int>? = null
  @Volatile private var deviceDisconnected = false
  @Volatile private var mtu = 23

  private var notificationChannel = Channel<ByteArray>(Channel.UNLIMITED)

  @SuppressLint("MissingPermission")
  private suspend fun connect(address: String): BluetoothGatt {
    closeGatt()
    requireConnectPermission()
    val adapter = bluetoothAdapter() ?: throw OtaException("This device has no Bluetooth adapter")
    if (!adapter.isEnabled) throw OtaException("Bluetooth is turned off")
    val device = try {
      adapter.getRemoteDevice(address)
    } catch (error: IllegalArgumentException) {
      throw OtaException("Invalid Bluetooth address $address", error)
    }

    val connected = CompletableDeferred<Unit>()
    connectSignal = connected
    disconnectSignal = CompletableDeferred()
    deviceDisconnected = false
    notificationChannel = Channel(Channel.UNLIMITED)

    val newGatt = device.connectGatt(
      appContext,
      false,
      gattCallback,
      BluetoothDevice.TRANSPORT_LE,
    ) ?: throw OtaException("Could not open the update connection")

    gatt = newGatt

    val ready = try {
      withTimeoutOrNull(CONNECT_TIMEOUT_MS) { connected.await() }
    } catch (error: Exception) {
      closeGatt()
      throw OtaException("The clock refused the update connection", error)
    }
    if (ready == null) {
      closeGatt()
      throw OtaException("Timed out connecting to $address")
    }

    val discovered = CompletableDeferred<Unit>()
    discoverSignal = discovered
    if (!newGatt.discoverServices()) {
      closeGatt()
      throw OtaException("Could not start service discovery")
    }
    val discovery = try {
      withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) { discovered.await() }
    } catch (error: Exception) {
      closeGatt()
      throw OtaException("Service discovery failed", error)
    }
    if (discovery == null) {
      closeGatt()
      throw OtaException("Service discovery timed out")
    }

    val negotiated = CompletableDeferred<Int>()
    mtuSignal = negotiated
    if (runCatching { newGatt.requestMtu(247) }.getOrDefault(false)) {
      withTimeoutOrNull(MTU_TIMEOUT_MS) { negotiated.await() }?.let { mtu = it }
    }
    mtuSignal = null
    runCatching { newGatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
    return newGatt
  }

  @SuppressLint("MissingPermission")
  private fun closeGatt() {
    val current = gatt
    gatt = null
    disconnectSignal?.complete(Unit)
    connectSignal?.completeExceptionally(OtaException("The update connection was closed"))
    discoverSignal?.completeExceptionally(OtaException("The update connection was closed"))
    mtuSignal?.completeExceptionally(OtaException("The update connection was closed"))
    writeSignal?.completeExceptionally(OtaException("The update connection was closed"))
    readSignal?.completeExceptionally(OtaException("The update connection was closed"))
    descriptorSignal?.completeExceptionally(OtaException("The update connection was closed"))
    if (current != null) {
      runCatching { current.disconnect() }
      runCatching { current.close() }
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun readCharacteristic(
    characteristic: BluetoothGattCharacteristic,
  ): ByteArray {
    val activeGatt = gatt ?: throw OtaException("Not connected")
    if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ == 0) {
      throw OtaException("This characteristic is not readable")
    }
    val deferred = CompletableDeferred<ByteArray>()
    readSignal = deferred
    val started = activeGatt.readCharacteristic(characteristic)
    if (!started) {
      readSignal = null
      throw OtaException("The clock rejected the read")
    }
    val value = withTimeoutOrNull(READ_TIMEOUT_MS) { deferred.await() }
    readSignal = null
    return value ?: throw OtaException("The clock did not answer the read")
  }

  @SuppressLint("MissingPermission")
  private suspend fun writeCharacteristic(
    characteristic: BluetoothGattCharacteristic,
    value: ByteArray,
    withResponse: Boolean,
  ) {
    val activeGatt = gatt ?: throw OtaException("Not connected")
    val properties = characteristic.properties
    val canWrite = properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
    val canWriteNoResponse =
      properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
    val writeType = when {
      withResponse && canWrite -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      !withResponse && canWriteNoResponse -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
      canWriteNoResponse -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
      canWrite -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      else -> throw OtaException("The clock does not accept writes on this channel")
    }

    val deferred = CompletableDeferred<Int>()
    writeSignal = deferred
    val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      activeGatt.writeCharacteristic(characteristic, value, writeType)
    } else {
      @Suppress("DEPRECATION")
      characteristic.writeType = writeType
      @Suppress("DEPRECATION")
      characteristic.value = value
      @Suppress("DEPRECATION")
      if (activeGatt.writeCharacteristic(characteristic)) BluetoothStatusCodes.SUCCESS else -1
    }
    if (status != BluetoothStatusCodes.SUCCESS) {
      writeSignal = null
      throw OtaException("The clock rejected the write (status $status)")
    }
    val result = withTimeoutOrNull(WRITE_TIMEOUT_MS) { deferred.await() }
    writeSignal = null
    if (result == null) throw OtaException("The clock did not acknowledge the write")
    if (result != BluetoothGatt.GATT_SUCCESS) {
      throw OtaException("The write failed (status $result)")
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun enableNotifications(
    gatt: BluetoothGatt,
    characteristic: BluetoothGattCharacteristic,
  ) {
    if (!gatt.setCharacteristicNotification(characteristic, true)) {
      throw OtaException("Could not enable update notifications")
    }
    val descriptor = characteristic.getDescriptor(CCCD_UUID) ?: return
    val value = if (characteristic.properties and
      BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
    ) {
      BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
    } else {
      BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
    }

    val deferred = CompletableDeferred<Int>()
    descriptorSignal = deferred
    val started = gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
    if (!started) {
      descriptorSignal = null
      throw OtaException("Could not enable update notifications")
    }
    val result = withTimeoutOrNull(WRITE_TIMEOUT_MS) { deferred.await() }
    descriptorSignal = null
    if (result == null || result != BluetoothGatt.GATT_SUCCESS) {
      throw OtaException("Could not enable update notifications")
    }
  }

  // --------------------------------------------------------------- scanning

  @SuppressLint("MissingPermission")
  private suspend fun scanForDfuAddress(preferredAddress: String): String {
    requireScanPermission()
    val adapter = bluetoothAdapter() ?: throw OtaException("This device has no Bluetooth adapter")
    val scanner = adapter.bluetoothLeScanner
      ?: throw OtaException("Bluetooth LE scanning is unavailable")
    val found = CompletableDeferred<String>()
    val callback = object : ScanCallback() {
      override fun onScanResult(callbackType: Int, result: ScanResult) {
        if (found.isCompleted) return
        val record = result.scanRecord
        val name = record?.deviceName ?: runCatching { result.device.name }.getOrNull()
        val services = record?.serviceUuids?.map { it.uuid } ?: emptyList()
        val looksLikeDfu =
          services.contains(EpdProtocol.NRF52_DFU_SERVICE) ||
            name?.startsWith("DfuTarg", ignoreCase = true) == true ||
            name?.startsWith("DFUTAG", ignoreCase = true) == true ||
            result.device.address.equals(preferredAddress, ignoreCase = true)
        if (looksLikeDfu) found.complete(result.device.address)
      }
    }

    val settings = ScanSettings.Builder()
      .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
      .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
      .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
      .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
      .setReportDelay(0L)
      .build()

    scanner.startScan(null, settings, callback)
    return try {
      withTimeoutOrNull(SCAN_TIMEOUT_MS) { found.await() }
        ?: throw OtaException("Could not find the clock in DFU mode")
    } finally {
      runCatching { scanner.stopScan(callback) }
    }
  }

  // ------------------------------------------------------------- callbacks

  private val gattCallback = object : BluetoothGattCallback() {
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
      when {
        status == BluetoothGatt.GATT_SUCCESS &&
          newState == BluetoothProfile.STATE_CONNECTED -> {
          deviceDisconnected = false
          connectSignal?.complete(Unit)
        }

        newState == BluetoothProfile.STATE_DISCONNECTED -> {
          deviceDisconnected = true
          val error = OtaException("The clock disconnected")
          connectSignal?.completeExceptionally(error)
          discoverSignal?.completeExceptionally(error)
          mtuSignal?.completeExceptionally(error)
          writeSignal?.completeExceptionally(error)
          readSignal?.completeExceptionally(error)
          descriptorSignal?.completeExceptionally(error)
          disconnectSignal?.complete(Unit)
        }

        status != BluetoothGatt.GATT_SUCCESS -> {
          connectSignal?.completeExceptionally(
            OtaException("GATT connection failed (status $status)"),
          )
        }
      }
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
      val deferred = discoverSignal ?: return
      if (status == BluetoothGatt.GATT_SUCCESS) {
        deferred.complete(Unit)
      } else {
        deferred.completeExceptionally(OtaException("Service discovery failed ($status)"))
      }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        this@OtaManager.mtu = mtu
        mtuSignal?.complete(mtu)
      } else {
        mtuSignal?.complete(this@OtaManager.mtu)
      }
    }

    override fun onCharacteristicWrite(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      status: Int,
    ) {
      writeSignal?.complete(status)
    }

    override fun onDescriptorWrite(
      gatt: BluetoothGatt,
      descriptor: BluetoothGattDescriptor,
      status: Int,
    ) {
      descriptorSignal?.complete(status)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCharacteristicRead(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      status: Int,
    ) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        @Suppress("DEPRECATION")
        readSignal?.complete(characteristic.value ?: ByteArray(0))
      } else {
        readSignal?.completeExceptionally(OtaException("The read failed (status $status)"))
      }
    }

    override fun onCharacteristicRead(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
      status: Int,
    ) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        readSignal?.complete(value)
      } else {
        readSignal?.completeExceptionally(OtaException("The read failed (status $status)"))
      }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
    ) {
      @Suppress("DEPRECATION")
      val value = characteristic.value ?: return
      notificationChannel.trySend(value)
    }

    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
    ) {
      notificationChannel.trySend(value)
    }
  }

  // ------------------------------------------------------------ permissions

  private fun requireScanPermission() {
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      Manifest.permission.BLUETOOTH_SCAN
    } else {
      Manifest.permission.ACCESS_FINE_LOCATION
    }
    requirePermission(permission)
  }

  private fun requireConnectPermission() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      requirePermission(Manifest.permission.BLUETOOTH_CONNECT)
    }
  }

  private fun requirePermission(permission: String) {
    if (ContextCompat.checkSelfPermission(appContext, permission) !=
      PackageManager.PERMISSION_GRANTED
    ) {
      throw OtaException("Missing Bluetooth permission: $permission")
    }
  }

  private fun bluetoothAdapter(): BluetoothAdapter? = bluetoothManager?.adapter

  private fun report(
    phase: OtaPhase,
    percent: Int,
    message: String,
    bytesSent: Long = 0,
    totalBytes: Long = 0,
  ) {
    _progress.value = OtaProgress(
      phase = phase,
      percent = percent.coerceIn(0, 100),
      message = message,
      bytesSent = bytesSent,
      totalBytes = totalBytes,
    )
    log("[$phase ${percent.coerceIn(0, 100)}%] $message")
  }

  private fun log(message: String) {
    Log.d(TAG, message)
  }

  companion object {
    private const val TAG = "OtaManager"

    private const val IMAGE_APPLICATION = "application"
    private val NORDIC_IMAGE_ORDER =
      listOf("softdevice_bootloader", "softdevice", "bootloader", "application")

    private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Nordic Secure DFU
    private val DFU_CONTROL_UUID: UUID = UUID.fromString("8ec90001-f315-4f60-9fb8-838830daea50")
    private val DFU_PACKET_UUID: UUID = UUID.fromString("8ec90002-f315-4f60-9fb8-838830daea50")
    private val DFU_BUTTONLESS_UUID: UUID = UUID.fromString("8ec90003-f315-4f60-9fb8-838830daea50")

    private val DFU_OP_CREATE: Byte = 0x01
    private val DFU_OP_SELECT: Byte = 0x06
    private val DFU_OP_CALCULATE_CHECKSUM: Byte = 0x03
    private val DFU_OP_EXECUTE: Byte = 0x04
    private val DFU_TYPE_COMMAND: Byte = 0x01
    private val DFU_TYPE_DATA: Byte = 0x02
    private const val DFU_RESPONSE_MARKER = 0x60
    private const val DFU_RESULT_SUCCESS = 0x01
    private const val DFU_RESULT_EXTENDED = 0x0B

    // Dialog SUOTA
    private val SUOTA_SERVICE: UUID = UUID.fromString("0000fef5-0000-1000-8000-00805f9b34fb")
    private val SUOTA_MEM_DEV_UUID: UUID = UUID.fromString("0000fef6-0000-1000-8000-00805f9b34fb")
    private val SUOTA_MEM_INFO_UUID: UUID = UUID.fromString("0000fef8-0000-1000-8000-00805f9b34fb")
    private val SUOTA_PATCH_LEN_UUID: UUID = UUID.fromString("0000fef9-0000-1000-8000-00805f9b34fb")
    private val SUOTA_PATCH_DATA_UUID: UUID = UUID.fromString("0000fefa-0000-1000-8000-00805f9b34fb")
    private val SUOTA_SERV_STATUS_UUID: UUID =
      UUID.fromString("0000fefb-0000-1000-8000-00805f9b34fb")

    private const val SUOTA_BLOCK_MAX = 0xFFFF
    private const val SUOTA_STATUS_REBOOT = 0x01
    private const val SUOTA_STATUS_IMG_END = 0x02

    private const val CONNECT_TIMEOUT_MS = 20_000L
    private const val DISCOVERY_TIMEOUT_MS = 15_000L
    private const val MTU_TIMEOUT_MS = 2_000L
    private const val WRITE_TIMEOUT_MS = 6_000L
    private const val READ_TIMEOUT_MS = 5_000L
    private const val BUTTONLESS_TIMEOUT_MS = 15_000L
    private const val SCAN_TIMEOUT_MS = 25_000L
    private const val RESET_TIMEOUT_MS = 20_000L
    private const val SUOTA_BLOCK_TIMEOUT_MS = 15_000L
  }
}

package com.epdclock.m3.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.epdclock.m3.protocol.EpdProtocol
import com.epdclock.m3.protocol.ImageProcessor
import com.epdclock.m3.protocol.LunarCalendar
import java.time.ZonedDateTime
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns the Android BLE connection to an EPD clock.
 *
 * All GATT writes are serialized through [writeMutex]; replies are matched by
 * a predicate registered before the write, so a fast notification can never
 * race ahead of the caller. nRF52 firmware answers with notifications while
 * DA14585 firmware exposes a readable RXTX characteristic, which is polled.
 */
class BleManager(context: Context) {

  private val appContext = context.applicationContext
  private val bluetoothManager =
    appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
  val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

  private val _deviceInfo = MutableStateFlow<DeviceInfo?>(null)
  val deviceInfo: StateFlow<DeviceInfo?> = _deviceInfo.asStateFlow()

  private val _battery = MutableStateFlow<BatteryStatus?>(null)
  val battery: StateFlow<BatteryStatus?> = _battery.asStateFlow()

  private val _scanResults = MutableStateFlow<List<BleDeviceInfo>>(emptyList())
  val scanResults: StateFlow<List<BleDeviceInfo>> = _scanResults.asStateFlow()

  private val _lastError = MutableStateFlow<String?>(null)
  val lastError: StateFlow<String?> = _lastError.asStateFlow()

  private val _logEvents = MutableSharedFlow<BleLogEvent>(extraBufferCapacity = 256)
  val logEvents: SharedFlow<BleLogEvent> = _logEvents.asSharedFlow()

  private val _notifications = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
  val notifications: SharedFlow<ByteArray> = _notifications.asSharedFlow()

  @Volatile private var gatt: BluetoothGatt? = null

  @Volatile private var mainCharacteristic: BluetoothGattCharacteristic? = null

  @Volatile private var rxtxCharacteristic: BluetoothGattCharacteristic? = null

  @Volatile private var versionCharacteristic: BluetoothGattCharacteristic? = null

  @Volatile private var hmClockLongValue: BluetoothGattCharacteristic? = null

  @Volatile private var hmClockAdc: BluetoothGattCharacteristic? = null

  /**
   * HMCLOCK has no sleep read-back opcode, so the last written schedule (or the
   * disabled default) is what the UI sees. Minute fields are always zero.
   */
  @Volatile private var hmClockSleepCache: SleepSchedule = SleepSchedule.DISABLED

  @Volatile private var connectionSignal: CompletableDeferred<Int>? = null

  @Volatile private var discoverySignal: CompletableDeferred<Unit>? = null

  @Volatile private var mtuSignal: CompletableDeferred<Int>? = null

  @Volatile private var writeSignal: CompletableDeferred<Int>? = null

  @Volatile private var descriptorSignal: CompletableDeferred<Int>? = null

  @Volatile private var readSignal: CompletableDeferred<ByteArray>? = null

  @Volatile private var protocolType: ProtocolType = ProtocolType.UNKNOWN

  @Volatile private var activeScanStop: CompletableDeferred<Unit>? = null

  private val gattMutex = Mutex()
  private val vnSequence = AtomicInteger(0)
  private val scannedHmClockBuilds = ConcurrentHashMap<String, Int>()

  private class ReplyWaiter(
    val matcher: (ByteArray) -> Boolean,
    val deferred: CompletableDeferred<ByteArray>,
  )

  private val waiters = Collections.synchronizedList(mutableListOf<ReplyWaiter>())

  // ------------------------------------------------------------------ state

  val isConnected: Boolean get() = _connectionState.value == ConnectionState.READY

  val isReady: Boolean get() = gatt != null && _connectionState.value == ConnectionState.READY

  private fun log(direction: LogDirection, message: String) {
    Log.d(TAG, "${direction.name}: $message")
    _logEvents.tryEmit(BleLogEvent(direction, message))
  }

  private fun fail(message: String, cause: Throwable? = null) {
    _lastError.value = message
    log(LogDirection.ERROR, message)
    if (cause != null) Log.w(TAG, message, cause)
  }

  // ------------------------------------------------------------------ scan

  /** Stops an active scan early, returning true if a scan was running. */
  fun stopScan(): Boolean {
    val signal = activeScanStop ?: return false
    return signal.complete(Unit)
  }

  /**
   * Scans for up to [durationMs] and returns devices sorted by signal strength.
   * When [earlyMatchGraceMs] is set, returns shortly after the first clock is
   * discovered so quick-connect doesn't wait the entire scan window.
   */
  @SuppressLint("MissingPermission")
  suspend fun scan(
    durationMs: Long = 12_000,
    clocksOnly: Boolean = false,
    earlyMatchGraceMs: Long? = null,
  ): List<BleDeviceInfo> {
    requireScanPermission()
    stopScan()
    val adapter = bluetoothAdapter() ?: throw BleException("This device has no Bluetooth adapter")
    if (!adapter.isEnabled) throw BleException("Bluetooth is turned off")
    val scanner = adapter.bluetoothLeScanner ?: throw BleException("Bluetooth LE scanner unavailable")

    val found = Collections.synchronizedMap(LinkedHashMap<String, BleDeviceInfo>())
    val stopSignal = CompletableDeferred<Unit>()
    val firstClockMatch = CompletableDeferred<Unit>()
    activeScanStop = stopSignal
    _lastError.value = null
    _scanResults.value = emptyList()
    _connectionState.value = ConnectionState.SCANNING

    val callback = object : ScanCallback() {
      override fun onScanResult(callbackType: Int, result: ScanResult) {
        val device = result.device ?: return
        val prev = found[device.address]
        val record = result.scanRecord
        val advertisedName = record?.deviceName?.takeIf { it.isNotBlank() }
          ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
          ?: prev?.name
        val serviceUuids = record?.serviceUuids?.map { it.uuid }.orEmpty()
        var hint = EpdProtocol.identifyAdvertisedClock(advertisedName, serviceUuids)
        if (hint == ProtocolType.UNKNOWN && prev != null && prev.protocolHint != ProtocolType.UNKNOWN) {
          hint = prev.protocolHint
        }
        val mfgData = record?.manufacturerSpecificData
        val mfgKeys = if (mfgData != null && mfgData.size() > 0) {
          List(mfgData.size()) { i -> mfgData.keyAt(i) }
        } else {
          emptyList()
        }
        val scannedBuild = if (hint == ProtocolType.HMCLOCK) {
          EpdProtocol.extractHmClockScanBuild(mfgKeys) ?: prev?.firmwareBuild
        } else {
          prev?.firmwareBuild
        }
        if (scannedBuild != null) {
          scannedHmClockBuilds[device.address] = scannedBuild
        }
        if (clocksOnly && hint == ProtocolType.UNKNOWN) return
        found[device.address] = BleDeviceInfo(device.address, advertisedName, result.rssi, hint, scannedBuild)
        _scanResults.value = found.values.sortedByDescending { it.rssi }
        if (earlyMatchGraceMs != null && hint != ProtocolType.UNKNOWN) {
          firstClockMatch.complete(Unit)
        }
      }

      override fun onScanFailed(errorCode: Int) {
        fail("Bluetooth scan failed (code $errorCode)")
        _connectionState.value = ConnectionState.DISCONNECTED
        stopSignal.complete(Unit)
      }
    }

    val settings = ScanSettings.Builder()
      .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
      .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
      .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
      .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
      .setReportDelay(0L)
      .build()

    log(LogDirection.INFO, "Scanning for ${durationMs / 1000}s")
    try {
      scanner.startScan(null, settings, callback)
      coroutineScope {
        val timeoutJob = launch { delay(durationMs) }
        val stopJob = launch { stopSignal.await() }
        val earlyJob = if (earlyMatchGraceMs != null) {
          launch {
            firstClockMatch.await()
            delay(earlyMatchGraceMs)
          }
        } else {
          null
        }
        select<Unit> {
          timeoutJob.onJoin { }
          stopJob.onJoin { }
          earlyJob?.onJoin { }
        }
        timeoutJob.cancel()
        stopJob.cancel()
        earlyJob?.cancel()
      }
    } catch (error: SecurityException) {
      throw BleException("Bluetooth scan permission denied", error)
    } finally {
      if (activeScanStop === stopSignal) activeScanStop = null
      runCatching { scanner.stopScan(callback) }
      if (_connectionState.value == ConnectionState.SCANNING) {
        _connectionState.value = ConnectionState.DISCONNECTED
      }
    }
    val results = found.values.sortedByDescending { it.rssi }
    log(LogDirection.INFO, "Scan finished: ${results.size} device(s)")
    return results
  }

  // --------------------------------------------------------------- connect

  @SuppressLint("MissingPermission")
  suspend fun connect(address: String, timeoutMs: Long = CONNECT_TIMEOUT_MS) {
    requireConnectPermission()
    if (stopScan()) delay(120)
    closeGatt()
    val adapter = bluetoothAdapter() ?: throw BleException("This device has no Bluetooth adapter")
    if (!adapter.isEnabled) throw BleException("Bluetooth is turned off")
    val device = try {
      adapter.getRemoteDevice(address)
    } catch (error: IllegalArgumentException) {
      throw BleException("Invalid Bluetooth address $address", error)
    }

    _connectionState.value = ConnectionState.CONNECTING
    _lastError.value = null
    _deviceInfo.value = DeviceInfo(address = address, name = device.nameOrNull())

    val signal = CompletableDeferred<Int>()
    connectionSignal = signal
    val newGatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
      ?: throw BleException("Could not open a GATT connection to $address")
    gatt = newGatt

    val connected = withTimeoutOrNull(timeoutMs) { signal.await() }
    if (connected == null) {
      closeGatt()
      _connectionState.value = ConnectionState.FAILED
      throw BleException("Timed out connecting to $address")
    }

    _connectionState.value = ConnectionState.DISCOVERING
    val discovery = CompletableDeferred<Unit>()
    discoverySignal = discovery
    if (!newGatt.discoverServices()) {
      closeGatt()
      _connectionState.value = ConnectionState.FAILED
      throw BleException("Could not start service discovery")
    }
    val discovered = withTimeoutOrNull(DISCOVERY_TIMEOUT_MS) { discovery.await() }
    if (discovered == null) {
      closeGatt()
      _connectionState.value = ConnectionState.FAILED
      throw BleException("Service discovery timed out")
    }

    requestMtu(newGatt)
    try {
      configure(newGatt, address)
    } catch (error: Exception) {
      closeGatt()
      _connectionState.value = ConnectionState.FAILED
      _lastError.value = error.message
      throw error
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun configure(gatt: BluetoothGatt, address: String) {
    val name = gatt.device?.nameOrNull()
    val nrfService = gatt.getService(EpdProtocol.NRF52_SERVICE)
    val daService = gatt.getService(EpdProtocol.DA14585_RXTX_SERVICE)
    val hmService = gatt.getService(EpdProtocol.HMCLOCK_SERVICE)
    // Both HMCLOCK and the legacy DA14585 advertise as DLG-CLOCK, so the service
    // layout decides: HMCLOCK exposes 0xFF00 with the 0xFF01 long value.
    val hmClockService = hmService?.takeIf {
      it.getCharacteristic(EpdProtocol.HMCLOCK_LONG_VALUE) != null
    }

    val protocol = when {
      nrfService != null -> ProtocolType.NRF52
      hmClockService != null -> ProtocolType.HMCLOCK
      daService != null -> ProtocolType.DA14585
      name?.startsWith(EpdProtocol.NRF52_NAME_PREFIX, true) == true ->
        throw BleException("$name does not expose the nRF52 EPD service")
      name?.startsWith(EpdProtocol.HMCLOCK_NAME_PREFIX, true) == true ->
        throw BleException("$name does not expose the HMCLOCK 0xFF00 service")
      else -> ProtocolType.UNKNOWN
    }
    if (protocol == ProtocolType.UNKNOWN) {
      throw BleException("This device is not a supported EPD clock")
    }
    protocolType = protocol
    _deviceInfo.value = (_deviceInfo.value ?: DeviceInfo(address)).copy(
      address = address,
      name = name,
      protocol = protocol,
      firmwareVersion = if (protocol == ProtocolType.HMCLOCK) {
        scannedHmClockBuilds[address] ?: _deviceInfo.value?.firmwareVersion
      } else {
        _deviceInfo.value?.firmwareVersion
      },
      mtu = _deviceInfo.value?.mtu ?: 23,
      panel = if (protocol == ProtocolType.HMCLOCK) PanelSize.P250x128 else _deviceInfo.value?.panel,
    )

    when (protocol) {
      ProtocolType.NRF52 -> configureNrf52(gatt, nrfService!!)
      ProtocolType.HMCLOCK -> configureHmClock(gatt, hmClockService!!)
      ProtocolType.DA14585 -> configureDa14585(gatt, daService!!)
      ProtocolType.UNKNOWN -> Unit
    }

    _connectionState.value = ConnectionState.READY
    log(LogDirection.INFO, "Connected to ${name ?: address} (${protocol.displayName})")
  }

  @SuppressLint("MissingPermission")
  private suspend fun configureHmClock(
    gatt: BluetoothGatt,
    service: android.bluetooth.BluetoothGattService,
  ) {
    val longValue = service.getCharacteristic(EpdProtocol.HMCLOCK_LONG_VALUE)
      ?: throw BleException("HMCLOCK control channel (0xFF01) is missing")
    hmClockLongValue = longValue
    hmClockAdc = service.getCharacteristic(EpdProtocol.HMCLOCK_ADC1)
    mainCharacteristic = longValue
    val mtu = _deviceInfo.value?.mtu ?: 23
    log(LogDirection.INFO, "HMCLOCK channel ready (MTU $mtu)")
  }

  @SuppressLint("MissingPermission")
  private suspend fun configureNrf52(gatt: BluetoothGatt, service: android.bluetooth.BluetoothGattService) {
    val characteristic = service.getCharacteristic(EpdProtocol.NRF52_CHARACTERISTIC)
      ?: throw BleException("nRF52 main characteristic is missing")
    mainCharacteristic = characteristic
    versionCharacteristic = service.getCharacteristic(EpdProtocol.NRF52_APP_VERSION)

    // The web client reads the version before enabling the CCCD, then registers
    // notifications, sends INIT and only then syncs the week start.
    versionCharacteristic?.let { version ->
      val raw = runCatching { readCharacteristic(version) }.getOrNull()
      if (raw != null && raw.isNotEmpty()) {
        val versionValue = when (raw.size) {
          1 -> raw[0].toInt() and 0xFF
          4 -> EpdProtocol.readU32le(raw, 0).toInt()
          else -> null
        }
        if (versionValue != null) {
          _deviceInfo.update { it?.copy(firmwareVersion = versionValue) }
          log(LogDirection.INFO, "nRF52 firmware version: $versionValue")
        }
      }
    }

    enableNotifications(gatt, characteristic)

    write(EpdProtocol.nrf52Init())
    delay(80)

    val weekStart = _deviceInfo.value?.weekStart
    if (weekStart != null) {
      runCatching { write(EpdProtocol.nrf52SetWeekStart(weekStart)) }
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun configureDa14585(gatt: BluetoothGatt, service: android.bluetooth.BluetoothGattService) {
    val rxtx = service.characteristics.firstOrNull()
      ?: throw BleException("DA14585 RXTX characteristic is missing")
    rxtxCharacteristic = rxtx
    val legacy = gatt.getService(EpdProtocol.DA14585_LEGACY_EPD_SERVICE)
      ?.getCharacteristic(EpdProtocol.DA14585_LEGACY_EPD_CHARACTERISTIC)
    mainCharacteristic = legacy ?: rxtx
    // DA14585 replies are read from RXTX; enable notifications when the
    // firmware exposes them as an optimisation, but never require it.
    if (rxtx.properties and
      (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
    ) {
      runCatching { enableNotifications(gatt, rxtx) }
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun requestMtu(gatt: BluetoothGatt) {
    val signal = CompletableDeferred<Int>()
    mtuSignal = signal
    val requested = runCatching { gatt.requestMtu(517) }.getOrDefault(false)
    val negotiated = if (requested) {
      withTimeoutOrNull(MTU_TIMEOUT_MS) { signal.await() }
    } else {
      null
    }
    mtuSignal = null
    if (negotiated != null) {
      _deviceInfo.update { it?.copy(mtu = negotiated) }
      log(LogDirection.INFO, "MTU negotiated: $negotiated")
    }
  }

  suspend fun disconnect() {
    closeGatt()
    _battery.value = null
    _connectionState.value = ConnectionState.DISCONNECTED
    _deviceInfo.update { it?.copy(protocol = ProtocolType.UNKNOWN) }
  }

  fun close() {
    runCatching { scope.cancel() }
    closeGatt()
    _battery.value = null
    _connectionState.value = ConnectionState.DISCONNECTED
  }

  @SuppressLint("MissingPermission")
  private fun closeGatt() {
    val current = gatt
    gatt = null
    mainCharacteristic = null
    rxtxCharacteristic = null
    versionCharacteristic = null
    hmClockLongValue = null
    hmClockAdc = null
    hmClockSleepCache = SleepSchedule.DISABLED
    protocolType = ProtocolType.UNKNOWN
    val closedError = BleException("Connection closed")
    connectionSignal?.completeExceptionally(closedError)
    discoverySignal?.completeExceptionally(closedError)
    mtuSignal?.completeExceptionally(closedError)
    writeSignal?.completeExceptionally(closedError)
    descriptorSignal?.completeExceptionally(closedError)
    readSignal?.completeExceptionally(closedError)
    connectionSignal = null
    discoverySignal = null
    mtuSignal = null
    writeSignal = null
    descriptorSignal = null
    readSignal = null
    failAllWaiters(closedError)
    if (current != null) {
      runCatching { current.disconnect() }
      runCatching { current.close() }
    }
  }

  // ---------------------------------------------------------------- writing

  suspend fun write(packet: ByteArray, withResponse: Boolean = true) {
    val characteristic = mainCharacteristic ?: throw BleException("Not connected")
    writeTo(characteristic, packet, withResponse)
  }

  /** Writes to an explicit characteristic, serialized with every other GATT operation. */
  private suspend fun writeTo(
    characteristic: BluetoothGattCharacteristic,
    packet: ByteArray,
    withResponse: Boolean = true,
    quiet: Boolean = false,
  ) {
    gattMutex.withLock {
      val activeGatt = gatt ?: throw BleException("Not connected")
      writeCharacteristic(activeGatt, characteristic, packet, withResponse)
      if (!quiet) log(LogDirection.OUT, toHex(packet))
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun writeCharacteristic(
    gatt: BluetoothGatt,
    characteristic: BluetoothGattCharacteristic,
    packet: ByteArray,
    withResponse: Boolean,
  ) {
    val canWrite = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
    val canWriteNoResponse =
      characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
    val writeType = when {
      withResponse -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      canWriteNoResponse -> BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
      canWrite -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
      else -> BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    }

    val signal = CompletableDeferred<Int>()
    writeSignal = signal
    val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      gatt.writeCharacteristic(characteristic, packet, writeType)
    } else {
      @Suppress("DEPRECATION")
      characteristic.writeType = writeType
      @Suppress("DEPRECATION")
      characteristic.value = packet
      @Suppress("DEPRECATION")
      if (gatt.writeCharacteristic(characteristic)) BluetoothStatusCodes.SUCCESS else -1
    }
    if (status != BluetoothStatusCodes.SUCCESS) {
      writeSignal = null
      throw BleException("GATT rejected the write (status $status)")
    }
    val result = withTimeoutOrNull(WRITE_TIMEOUT_MS) { signal.await() }
    writeSignal = null
    if (result == null) throw BleException("GATT write timed out")
    if (result != BluetoothGatt.GATT_SUCCESS) {
      throw BleException("GATT write failed with status $result")
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun writeDescriptor(descriptor: BluetoothGattDescriptor, value: ByteArray) {
    gattMutex.withLock {
      val activeGatt = gatt ?: throw BleException("Not connected")
      val signal = CompletableDeferred<Int>()
      descriptorSignal = signal
      val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        activeGatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
      } else {
        @Suppress("DEPRECATION")
        descriptor.value = value
        @Suppress("DEPRECATION")
        activeGatt.writeDescriptor(descriptor)
      }
      if (!ok) {
        descriptorSignal = null
        throw BleException("Could not write the notification descriptor")
      }
      val result = withTimeoutOrNull(WRITE_TIMEOUT_MS) { signal.await() }
      descriptorSignal = null
      if (result == null || result != BluetoothGatt.GATT_SUCCESS) {
        throw BleException("Enabling notifications failed")
      }
    }
  }

  @SuppressLint("MissingPermission")
  private suspend fun enableNotifications(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
    if (!gatt.setCharacteristicNotification(characteristic, true)) {
      throw BleException("Could not enable notifications")
    }
    val descriptor = characteristic.getDescriptor(EpdProtocol.CCCD) ?: return
    writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
  }

  @SuppressLint("MissingPermission")
  private suspend fun readCharacteristic(characteristic: BluetoothGattCharacteristic): ByteArray {
    return gattMutex.withLock {
      val activeGatt = gatt ?: throw BleException("Not connected")
      val signal = CompletableDeferred<ByteArray>()
      readSignal = signal
      val started = activeGatt.readCharacteristic(characteristic)
      if (!started) {
        readSignal = null
        throw BleException("GATT rejected the read")
      }
      val result = withTimeoutOrNull(READ_TIMEOUT_MS) { signal.await() }
      readSignal = null
      result ?: throw BleException("GATT read timed out")
    }
  }

  // --------------------------------------------------------------- replies

  /**
   * Registers a reply matcher, writes [packet] and waits for a matching
   * notification. The matcher is installed *before* the write.
   */
  suspend fun request(
    packet: ByteArray,
    timeoutMs: Long = 3_500,
    matcher: (ByteArray) -> Boolean,
  ): ByteArray {
    val waiter = ReplyWaiter(matcher, CompletableDeferred())
    waiters.add(waiter)
    try {
      write(packet)
      return withTimeout(timeoutMs) { waiter.deferred.await() }
    } catch (error: TimeoutCancellationException) {
      throw BleException("The clock did not reply in time", error)
    } finally {
      waiters.remove(waiter)
    }
  }

  /**
   * DA14585 write-and-poll exchange. Old firmware has no notification channel,
   * so the RXTX characteristic is read back until [matcher] accepts it.
   */
  suspend fun da14585Request(
    packet: ByteArray,
    timeoutMs: Long = 3_000,
    matcher: (ByteArray) -> Boolean,
  ): ByteArray {
    val characteristic = rxtxCharacteristic ?: throw BleException("DA14585 channel is not ready")
    writeTo(characteristic, packet)
    val deadline = SystemClock.elapsedRealtime() + timeoutMs
    while (SystemClock.elapsedRealtime() < deadline) {
      delay(120)
      val value = runCatching { readCharacteristic(characteristic) }.getOrNull() ?: continue
      if (matcher(value)) return value
      if (value.size >= 2 &&
        (value[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN &&
        (value[1].toInt() and 0xFF) in intArrayOf(3, 4)
      ) {
        throw BleReplyException(value, "The clock rejected the countdown (status ${value[1]})")
      }
    }
    throw BleException("The clock did not confirm the command")
  }

  // ----------------------------------------------------------- high level

  suspend fun syncTime(mode: Int = DisplayModes.PRESERVE_FACE) {
    val now = ZonedDateTime.now()
    when (protocolType) {
      ProtocolType.NRF52 -> {
        val targetMode = if (mode == DisplayModes.PRESERVE_FACE) {
          val current = _deviceInfo.value?.displayMode ?: DisplayModes.CALENDAR
          if (_deviceInfo.value?.modelId == 2 && current in intArrayOf(1, 2, 5, 7, 9, 18)) {
            current or DisplayModes.KEEP_FACE_FLAG
          } else {
            current
          }
        } else {
          if (_deviceInfo.value?.modelId == 2 && (mode and DisplayModes.KEEP_FACE_FLAG) == 0 && mode in intArrayOf(1, 2, 5, 7, 9, 18)) {
            mode or DisplayModes.KEEP_FACE_FLAG
          } else {
            mode
          }
        }
        sendNrf52Mode(targetMode)
      }

      ProtocolType.DA14585 -> {
        val characteristic = rxtxCharacteristic ?: throw BleException("DA14585 channel is not ready")
        if (mode == DisplayModes.PRESERVE_FACE) {
          writeTo(characteristic, EpdProtocol.da14585SetTime(now))
          delay(150)
          writeTo(characteristic, EpdProtocol.da14585Commit())
        } else if (mode in 0..2) {
          writeTo(characteristic, EpdProtocol.da14585Mode(mode))
          if (mode != 0) {
            delay(300)
            writeTo(characteristic, EpdProtocol.da14585Commit())
          }
          delay(600)
          _deviceInfo.update { it?.copy(displayMode = mode) }
        }
      }

      ProtocolType.HMCLOCK -> syncHmClock(now)

      ProtocolType.UNKNOWN -> throw BleException("Not connected")
    }
  }

  /**
   * Re-sends the clock face exactly like the web client's `sendNrf52Mode`:
   * persist the calendar layout first (SET_TIME triggers the redraw), then
   * SET_TIME with the requested mode.
   */
  private suspend fun sendNrf52Mode(mode: Int) {
    val weekStart = _deviceInfo.value?.weekStart
    if (weekStart != null) {
      write(EpdProtocol.nrf52SetWeekStart(weekStart))
      delay(120)
    }
    val now = ZonedDateTime.now()
    write(
      EpdProtocol.nrf52SetTime(
        epochSeconds = now.toEpochSecond(),
        timezoneHours = EpdProtocol.timezoneHours(now.zone, now),
        mode = mode,
      ),
    )
    // Track the face the firmware actually selected: 0xFF preserves the old
    // one and the 0x40 flag marks an explicit choice of the low six bits.
    if (mode != DisplayModes.PRESERVE_FACE) {
      val tracked = if (mode and DisplayModes.KEEP_FACE_FLAG != 0) mode and 0x3F else mode
      _deviceInfo.update { it?.copy(displayMode = tracked) }
    }
  }

  // --------------------------------------------------------------- HMCLOCK

  /**
   * Writes one packet to the `0xFF01` long value.
   *
   * HMCLOCK has no notification channel, and its command packets are larger than
   * the default ATT MTU, so the negotiated MTU must cover the write. Android does
   * not fragment GATT writes, hence the explicit check instead of a silent
   * truncation.
   */
  suspend fun hmClockWrite(packet: ByteArray) {
    val characteristic = hmClockLongValue ?: throw BleException("HMCLOCK channel is not ready")
    val mtu = _deviceInfo.value?.mtu ?: 23
    val maximum = mtu - 3
    if (maximum < packet.size) {
      throw BleException(
        "Bluetooth MTU is too small for this HMCLOCK command " +
          "(${packet.size} bytes need ${packet.size + 3}). Reconnect to the clock.",
      )
    }
    writeTo(characteristic, packet, withResponse = true)
  }

  /** Reads the 13-byte status block the firmware exposes on `0xFF01`. */
  suspend fun readHmClockStatus(): HmClockStatus {
    val characteristic = hmClockLongValue ?: throw BleException("HMCLOCK channel is not ready")
    var lastSize = 0
    repeat(3) {
      val value = runCatching { readCharacteristic(characteristic) }.getOrNull()
      if (value != null) {
        lastSize = value.size
        EpdProtocol.parseHmClockStatus(value)?.let { status ->
          val detectedPanel = PanelSize.fromDimensions(status.uiWidth, status.uiHeight)
          val faceIndex = status.clockFace?.takeIf { HmClockFace.from(it) != null }
          val gattBuild = status.firmwareBuild?.takeIf { it > 0 }
          if (gattBuild != null) {
            gatt?.device?.address?.let { scannedHmClockBuilds[it] = gattBuild }
          }
          val panelChanged = detectedPanel != null && _deviceInfo.value?.panel != detectedPanel
          val faceChanged = faceIndex != null && _deviceInfo.value?.displayMode != faceIndex
          val versionChanged = gattBuild != null && _deviceInfo.value?.firmwareVersion != gattBuild
          if (panelChanged || faceChanged || versionChanged) {
            _deviceInfo.update {
              it?.copy(
                panel = detectedPanel ?: it.panel,
                displayMode = faceIndex ?: it.displayMode,
                firmwareVersion = gattBuild ?: it.firmwareVersion,
              )
            }
          }
          if (panelChanged) {
            log(
              LogDirection.INFO,
              "HMCLOCK panel ${status.uiWidth}x${status.uiHeight} " +
                "(${if (status.supportsRedPlane) "BWR" else "BW"})",
            )
          }
          return status
        }
      }
      delay(60)
    }
    throw BleException("The clock did not return a valid status block ($lastSize bytes)")
  }

  /** Reads the `0xFF02` ADC and converts millivolts to a battery percentage. */
  suspend fun readHmClockBattery(): BatteryStatus? {
    val characteristic = hmClockAdc ?: return _battery.value
    val value = runCatching { readCharacteristic(characteristic) }.getOrNull() ?: return null
    val millivolts = EpdProtocol.parseHmClockAdc(value) ?: return null
    val status = BatteryStatus(millivolts, isCoinCell = millivolts <= 3450)
    _battery.value = status
    return status
  }

  /**
   * `0x91` sync, verified against the clock's own read-back. Calibration seconds
   * are reset to zero by the firmware, so a successful sync also arms the
   * two-day calibration counter.
   */
  private suspend fun syncHmClock(now: ZonedDateTime) {
    // Align to the start of the next second so firmware's 1s RTC ticks stay sub-second accurate.
    val waitMs = 1000L - (System.currentTimeMillis() % 1000L)
    if (waitMs in 20L..980L) delay(waitMs)
    val preciseNow = ZonedDateTime.now(now.zone)
    val lunar = LunarCalendar.fromGregorian(preciseNow.toLocalDate())
    hmClockWrite(EpdProtocol.hmClockSetTime(preciseNow, lunar))
    log(LogDirection.INFO, "HMCLOCK time set to ${preciseNow.toLocalDate()} ${preciseNow.toLocalTime()} (lunar ${lunar.day}/${lunar.month}${if (lunar.leap) " leap" else ""})")
    delay(200)
    val status = readHmClockStatus()
    val sameDate = status.year == preciseNow.year &&
      status.month == preciseNow.monthValue &&
      status.day == preciseNow.dayOfMonth
    val expectedMinute = preciseNow.hour * 60 + preciseNow.minute
    val actualMinute = status.hour * 60 + status.minute
    var delta = actualMinute - expectedMinute
    if (delta > 720) delta -= 1440
    if (delta < -720) delta += 1440
    if (!sameDate || delta < -2 || delta > 2) {
      throw BleException(
        "The clock read back a different time (${status.timeText})",
      )
    }
  }

  /** `0x90` — flips the firmware between 24-hour and 12-hour display. */
  suspend fun toggleHmClockFormat() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockToggleFormat())
    delay(250)
  }

  /** `0x93` — selects an HMCLOCK face (0..9) and reads back active face when supported. */
  suspend fun setHmClockFace(face: HmClockFace) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockSetFace(face.index))
    delay(250)
    val status = runCatching { readHmClockStatus() }.getOrNull()
    val confirmed = status?.clockFace?.takeIf { HmClockFace.from(it) != null } ?: face.index
    _deviceInfo.update { it?.copy(displayMode = confirmed) }
  }

  /** `0x94` — advances to the next face and reads back active face when supported. */
  suspend fun nextHmClockFace() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockNextFace())
    delay(250)
    val status = runCatching { readHmClockStatus() }.getOrNull()
    val confirmed = status?.clockFace?.takeIf { HmClockFace.from(it) != null }
    _deviceInfo.update { info ->
      val current = info?.displayMode ?: 0
      info?.copy(displayMode = confirmed ?: ((current + 1) % HmClockFace.entries.size))
    }
  }

  /** `0x95` — quick partial refresh. */
  suspend fun refreshHmClock() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockQuickRefresh())
    delay(400)
  }

  /** `0x8F` — factory reset: erases NV flash + custom image and full-refreshes Setup screen. */
  suspend fun factoryResetHmClock(): HmClockStatus? {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockFactoryReset())
    delay(500)
    hmClockSleepCache = SleepSchedule.DISABLED
    _deviceInfo.update { it?.copy(displayMode = HmClockFace.CLOCK.index) }
    return runCatching { readHmClockStatus() }.getOrNull()
  }

  /**
   * `0x92` drift calibration, mirroring the reference web client: read the clock
   * until its minute ticks, then compare minute/second against the phone. The
   * firmware rejects the value until two days have passed since the last sync.
   */
  suspend fun calibrateHmClock(): Int {
    ensureProtocol(ProtocolType.HMCLOCK)
    var status = readHmClockStatus()
    if (status.calMinute < 0) {
      throw BleException("Sync the clock before calibrating it")
    }
    if (status.calMinute < HmClockStatus.CALIBRATION_MINUTES) {
      throw BleException(
        "Wait at least two days after a time sync before calibrating " +
          "(${status.calMinute}/${HmClockStatus.CALIBRATION_MINUTES} minutes)",
      )
    }
    val startMinute = status.minute
    val deadline = SystemClock.elapsedRealtime() + 75_000
    while (SystemClock.elapsedRealtime() < deadline) {
      delay(500)
      status = runCatching { readHmClockStatus() }.getOrNull() ?: continue
      if (status.minute != startMinute) break
    }
    if (status.minute == startMinute) {
      throw BleException("The clock minute did not advance; try again")
    }

    var deviceMinute = status.minute
    var deviceSecond = status.second
    var systemMinute = ZonedDateTime.now().minute
    val systemSecond = ZonedDateTime.now().second
    // The reference client's 50-minute wrap rule keeps the delta inside ±30 min.
    if (deviceMinute > systemMinute) {
      if (deviceMinute - systemMinute > 50) systemMinute += 60
    } else if (systemMinute - deviceMinute > 50) {
      deviceMinute += 60
    }
    val diff = (deviceMinute * 60 + deviceSecond) - (systemMinute * 60 + systemSecond)
    hmClockWrite(EpdProtocol.hmClockCalibration(diff))
    log(LogDirection.INFO, "HMCLOCK calibration delta ${diff}s")
    readHmClockStatus()
    return diff
  }

  /** `0x96` — quiet hours, whole hours only. There is no read-back opcode. */
  suspend fun writeHmClockSleep(enabled: Boolean, startHour: Int, endHour: Int) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockSleep(enabled, startHour, endHour))
    delay(250)
  }

  /** `0x97` — dated event with an optional UTF-8 title (face 3). */
  suspend fun sendHmClockEvent(date: java.time.LocalDate, title: String) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockEvent(date, title))
    delay(300)
    _deviceInfo.update { it?.copy(displayMode = HmClockFace.EVENT.index) }
  }

  /** `0x98` — appends text to the free-form note. */
  suspend fun appendHmClockNote(text: String) {
    ensureProtocol(ProtocolType.HMCLOCK)
    val bytes = text.toByteArray(Charsets.UTF_8)
    require(bytes.size <= EpdProtocol.HMCLOCK_NOTE_TEXT_MAX) {
      "Notes are limited to ${EpdProtocol.HMCLOCK_NOTE_TEXT_MAX} UTF-8 bytes per packet"
    }
    if (bytes.isEmpty()) return
    hmClockWrite(EpdProtocol.hmClockNoteAppend(text))
    delay(250)
  }

  /** `0x99` — clears the note. */
  suspend fun clearHmClockNote() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockNoteClear())
    delay(250)
  }

  /** `0x9C` — starts countdown timer and switches to face 7. */
  suspend fun startHmClockTimer(minutes: Int) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockTimerStart(minutes))
    delay(250)
    _deviceInfo.update { it?.copy(displayMode = HmClockFace.TIMER.index) }
  }

  /** `0x9C` — pauses or resumes active timer. */
  suspend fun pauseHmClockTimer() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockTimerPause())
    delay(200)
  }

  /** `0x9C` — stops/clears timer. */
  suspend fun stopHmClockTimer() {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockTimerStop())
    delay(200)
  }

  /** `0x9D` — sets 2nd world clock offset + label and switches to face 9. */
  suspend fun setHmClockWorldTimezone(offsetMinutes: Int, label: String) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockWorldTimezone(offsetMinutes, label))
    delay(250)
    _deviceInfo.update { it?.copy(displayMode = HmClockFace.WORLD.index) }
  }

  /** `0xA8` — controls RGB LED on nRF52811 tags (off/solid/blink/police/SOS). */
  suspend fun setHmClockLed(
    mask: Int,
    mode: Int,
    onTenths: Int = 3,
    offTenths: Int = 3,
    durationSec: Int = 0,
  ) {
    ensureProtocol(ProtocolType.HMCLOCK)
    hmClockWrite(EpdProtocol.hmClockLed(mask, mode, onTenths, offTenths, durationSec))
    delay(80)
  }

  suspend fun setWeekStart(weekStart: WeekStart) {
    ensureProtocol(ProtocolType.NRF52)
    val reply = request(
      EpdProtocol.nrf52SetWeekStart(weekStart),
      timeoutMs = 3_000,
    ) { EpdProtocol.parseWeekStartNotification(it) != null || EpdProtocol.parseConfigNotification(it) != null }
    val confirmed = EpdProtocol.parseWeekStartNotification(reply)
      ?: EpdProtocol.parseConfigNotification(reply)?.weekStart
    if (confirmed != null) {
      _deviceInfo.update { it?.copy(weekStart = confirmed) }
    }
  }

  suspend fun readSleepSchedule(): SleepSchedule {
    return when (protocolType) {
      ProtocolType.NRF52 -> {
        val deadline = SystemClock.elapsedRealtime() + 30_000
        var schedule: SleepSchedule? = null
        while (schedule == null) {
          val reply = request(
            EpdProtocol.nrf52SleepQuery(),
            timeoutMs = 3_500,
          ) { EpdProtocol.parseSleepScheduleReply(it) != null }
          // State 1 means the firmware is still persisting the schedule.
          if (EpdProtocol.isSleepScheduleBusy(reply)) {
            if (SystemClock.elapsedRealtime() >= deadline) {
              throw BleException("The clock is still saving its sleep schedule")
            }
            delay(500)
          } else {
            schedule = EpdProtocol.parseSleepScheduleReply(reply)
              ?: throw BleException("Malformed sleep-schedule reply")
          }
        }
        schedule
      }

      ProtocolType.DA14585 -> {
        val reply = da14585Request(
          EpdProtocol.da14585SleepQuery(),
          timeoutMs = 3_000,
        ) { EpdProtocol.da14585SleepReply(it) != null }
        EpdProtocol.da14585SleepReply(reply)
          ?: throw BleException("Malformed sleep-schedule reply")
      }

      // HMCLOCK exposes no sleep query; the cached value is all we can report.
      ProtocolType.HMCLOCK -> hmClockSleepCache

      ProtocolType.UNKNOWN -> throw BleException("Not connected")
    }
  }

  /**
   * Writes the sleep schedule and verifies the read-back. nRF52 firmware may
   * answer "still writing" (state 1), so the query is retried for up to 30 s.
   */
  suspend fun writeSleepSchedule(schedule: SleepSchedule): SleepSchedule {
    require(schedule.hasValidTimes()) { "Sleep schedule times are out of range" }
    return when (protocolType) {
      ProtocolType.NRF52 -> {
        request(
          EpdProtocol.nrf52SleepWrite(schedule),
          timeoutMs = 30_000,
        ) { EpdProtocol.parseSleepScheduleReply(it) != null }
        val deadline = SystemClock.elapsedRealtime() + 30_000
        var confirmed: SleepSchedule?
        do {
          val reply = request(
            EpdProtocol.nrf52SleepQuery(),
            timeoutMs = 30_000,
          ) { EpdProtocol.parseSleepScheduleReply(it) != null }
          confirmed = EpdProtocol.parseSleepScheduleReply(reply)
          if (confirmed != null && confirmed.enabled == schedule.enabled) {
            val matches = confirmed.startHour == schedule.startHour &&
              confirmed.startMinute == schedule.startMinute &&
              confirmed.endHour == schedule.endHour &&
              confirmed.endMinute == schedule.endMinute
            if (matches) return confirmed
          }
          delay(400)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw BleException("The clock did not confirm the sleep schedule")
      }

      ProtocolType.DA14585 -> {
        val reply = da14585Request(
          EpdProtocol.da14585SleepWrite(schedule.enabled, schedule.startHour, schedule.endHour),
          timeoutMs = 3_000,
        ) { EpdProtocol.da14585SleepReply(it) != null }
        val confirmed = EpdProtocol.da14585SleepReply(reply)
          ?: throw BleException("Malformed sleep-schedule reply")
        if (confirmed.enabled != schedule.enabled ||
          confirmed.startHour != schedule.startHour ||
          confirmed.endHour != schedule.endHour
        ) {
          throw BleException("The clock confirmed different sleep times")
        }
        confirmed
      }

      // HMCLOCK stores whole hours only and echoes nothing back.
      ProtocolType.HMCLOCK -> {
        writeHmClockSleep(schedule.enabled, schedule.startHour, schedule.endHour)
        val cached = schedule.copy(startMinute = 0, endMinute = 0, active = null)
        hmClockSleepCache = cached
        cached
      }

      ProtocolType.UNKNOWN -> throw BleException("Not connected")
    }
  }

  // ------------------------------------------------------------------- LED

  suspend fun led(effect: LedEffect, seconds: Int = 0, pattern: LedPattern? = null): LedStatus {
    ensureProtocol(ProtocolType.NRF52)
    val reply = request(
      EpdProtocol.nrf52Led(effect, seconds, pattern),
      timeoutMs = 3_500,
    ) { data -> data.size == 4 && (data[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_LED }
    val status = EpdProtocol.parseLedStatus(reply)
      ?: throw BleException("Malformed LED reply")
    // A probe reply packs the identity nibble plus the feature bits in byte 3.
    val normalized = if (effect == LedEffect.PROBE) {
      status.copy(features = status.value and 0x0F)
    } else {
      status
    }
    if (!normalized.isOk) {
      throw BleReplyException(
        reply,
        when (normalized.state) {
          1 -> "Invalid LED effect parameters"
          2 -> "This clock cannot drive the LED"
          3 -> "The LED timer is not ready"
          4 -> "The clock is inside its sleep schedule"
          6 -> "The colour could not be stored"
          7 -> "The clock is still saving the previous setting"
          8 -> "Stop the countdown on the clock and try again"
          else -> "The clock rejected the LED command"
        },
      )
    }
    return normalized
  }

  suspend fun readLedAlarm(): LedAlarmSchedule? {
    ensureProtocol(ProtocolType.NRF52)
    val reply = request(
      EpdProtocol.nrf52Led(LedEffect.READ_ALARM),
      timeoutMs = 3_500,
    ) { isLedAlarmReply(it) }
    if (reply.size == 4) return null
    return EpdProtocol.parseLedAlarm(reply)
  }

  private fun isLedAlarmReply(data: ByteArray): Boolean =
    data.size >= 3 && (data[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_LED &&
      ((data.size == 15 && (data[2].toInt() and 0xFF) == 0xFC) || data.size == 4)

  /** Saves or clears the LED alarm; refreshes the RTC first (mode 0xFF). */
  suspend fun writeLedAlarm(alarm: LedAlarmSchedule): LedAlarmSchedule? {
    ensureProtocol(ProtocolType.NRF52)
    val now = ZonedDateTime.now()
    write(
      EpdProtocol.nrf52SetTime(
        now.toEpochSecond(),
        EpdProtocol.timezoneHours(now.zone, now),
        DisplayModes.PRESERVE_FACE,
      ),
    )
    var reply = request(
      EpdProtocol.nrf52LedAlarm(alarm),
      timeoutMs = 3_500,
    ) { isLedAlarmReply(it) }
    // State 5 means "still writing"; the web client polls until the saved
    // alarm reads back with state 0.
    if (reply.size == 15) {
      var attempts = 0
      while ((reply[1].toInt() and 0xFF) == 5 && attempts++ < 20) {
        delay(300)
        reply = request(EpdProtocol.nrf52Led(LedEffect.READ_ALARM), 3_500) { isLedAlarmReply(it) }
        if (reply.size == 4) return null
      }
    }
    val saved = if (reply.size == 15) EpdProtocol.parseLedAlarm(reply) else readLedAlarm()
    // The firmware echoes what it actually stored, so compare it with the
    // request instead of trusting the acknowledgement alone.
    if (saved != null && alarm.mode != 0 && !sameAlarm(saved, alarm)) {
      throw BleException("The clock did not confirm the requested LED alarm")
    }
    return saved
  }

  private fun sameAlarm(saved: LedAlarmSchedule, requested: LedAlarmSchedule): Boolean =
    saved.minuteOfDay == requested.minuteOfDay &&
      (saved.onceDateDays != 0) == (requested.onceDateDays != 0) &&
      saved.mode == requested.mode &&
      saved.seconds == requested.seconds &&
      saved.colorA == requested.colorA &&
      saved.colorB == requested.colorB &&
      saved.colorC == requested.colorC &&
      saved.onTenths == requested.onTenths &&
      saved.offTenths == requested.offTenths

  // -------------------------------------------------------------- countdown

  suspend fun startCountdown(request: CountdownRequest) {
    when (protocolType) {
      ProtocolType.NRF52 -> startNrf52Countdown(request)
      ProtocolType.DA14585 -> startDa14585Countdown(request)
      ProtocolType.HMCLOCK -> throw BleException("HMCLOCK firmware does not support countdowns")
      ProtocolType.UNKNOWN -> throw BleException("Not connected")
    }
  }

  private suspend fun startNrf52Countdown(request: CountdownRequest) {
    // Probe the command itself: firmware versions are shared across products.
    request(EpdProtocol.nrf52CountdownProbe(), 3_500) {
      EpdProtocol.parseCountdownStatus(it) != null
    }
    if (request.label.length > 8) {
      val capsReply = request(EpdProtocol.nrf52CountdownCaps(), 1_800) {
        EpdProtocol.parseCountdownCaps(it) != null
      }
      val caps = EpdProtocol.parseCountdownCaps(capsReply)
        ?: throw BleException("The clock did not report countdown capabilities")
      if (request.label.length > caps.maxLabelLength) {
        throw BleException("This clock supports ${caps.maxLabelLength} label characters")
      }
    }
    val now = ZonedDateTime.now()
    val reply = request(
      EpdProtocol.nrf52Countdown(
        request,
        now.toEpochSecond(),
        EpdProtocol.timezoneHours(now.zone, now),
      ),
      timeoutMs = 3_500,
    ) { EpdProtocol.parseCountdownStatus(it) != null }

    var status = EpdProtocol.parseCountdownStatus(reply)
      ?: throw BleException("Malformed countdown reply")
    val deadline = SystemClock.elapsedRealtime() + 20_000
    while (status.state == 1 && SystemClock.elapsedRealtime() < deadline) {
      delay(600)
      val poll = request(EpdProtocol.nrf52CountdownProbe(), 3_500) {
        EpdProtocol.parseCountdownStatus(it) != null
      }
      status = EpdProtocol.parseCountdownStatus(poll)
        ?: throw BleException("Malformed countdown reply")
    }
    if (status.state != 0) {
      throw BleException(
        when (status.state) {
          2 -> "The clock could not store the countdown"
          3 -> "The countdown date or label is invalid"
          4 -> "The clock is busy writing data"
          else -> "The clock did not confirm the countdown"
        },
      )
    }
    val requestBytes = request.toBytes()
    val confirmed = reply.size == requestBytes.size + 1 &&
      (1 until requestBytes.size).all { reply[it + 1] == requestBytes[it] }
    if (!confirmed) {
      throw BleException("The clock read back a different countdown")
    }
    _deviceInfo.update { it?.copy(displayMode = DisplayModes.COUNTDOWN) }
  }

  private suspend fun startDa14585Countdown(request: CountdownRequest) {
    da14585Request(EpdProtocol.da14585CountdownProbe(), 3_000) { data ->
      data.size == 4 &&
        (data[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN_CAPS &&
        (data[1].toInt() and 0xFF) == 0 &&
        (data[2].toInt() and 0xFF) == 16 &&
        (data[3].toInt() and 0xFF) == 1
    }
    val packet = EpdProtocol.da14585Countdown(request, EpdProtocol.localEpochSeconds())
    var offset = 0
    while (offset < packet.size) {
      val chunk = packet.copyOfRange(offset, minOf(offset + 16, packet.size))
      val received = offset + chunk.size
      da14585Request(
        EpdProtocol.da14585CountdownChunk(packet.size, offset, chunk),
        3_000,
      ) { data ->
        data.size == 4 &&
          (data[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN &&
          (data[1].toInt() and 0xFF) == 0xF0 &&
          (data[2].toInt() and 0xFF) == 0 &&
          (data[3].toInt() and 0xFF) == received
      }
      offset += chunk.size
    }
    da14585Request(EpdProtocol.da14585CountdownCommit(), 3_000) {
      val status = EpdProtocol.parseDa14585CountdownStatus(it)
      if (status != null && status.state in 3..4) {
        throw BleException("The clock rejected the countdown (state ${status.state})")
      }
      status != null && status.state in 0..1
    }
    val reply = da14585Request(EpdProtocol.da14585CountdownQuery(), 3_000) {
      EpdProtocol.parseDa14585CountdownStatus(it) != null
    }
    val status = EpdProtocol.parseDa14585CountdownStatus(reply)
      ?: throw BleException("Malformed countdown reply")
    if (status.state != 0) {
      throw BleException("The clock did not confirm the countdown (state ${status.state})")
    }
    val expected = request.toBytes()
    for (index in 1..6) {
      if (reply.getOrNull(index + 1) != expected[index]) {
        throw BleException("The clock read back a different countdown")
      }
    }
    if (request.label.isNotEmpty()) {
      val labelLength = request.label.length
      val labelReply = da14585Request(EpdProtocol.da14585CountdownLabel(labelLength), 3_000) {
        it.size == 4 + labelLength &&
          (it[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN &&
          (it[1].toInt() and 0xFF) == 0xFE &&
          (it[2].toInt() and 0xFF) == 0 &&
          (it[3].toInt() and 0xFF) == labelLength
      }
      val expectedLabel = request.label.map { (it.code and 0x7F).toByte() }
      for (index in expectedLabel.indices) {
        if (labelReply[4 + index] != expectedLabel[index]) {
          throw BleException("The clock read back a different countdown label")
        }
      }
    }
    if (status.running != true || status.started != true) {
      throw BleException("The clock did not start the countdown")
    }
    _deviceInfo.update { it?.copy(displayMode = DisplayModes.COUNTDOWN) }
  }

  suspend fun stopCountdown() {
    fun requireStopOk(reply: ByteArray) {
      val state = reply.getOrNull(1)?.toInt()?.and(0xFF) ?: 0
      if (state != 0) {
        throw BleException(
          if (state == 4) "The clock is busy refreshing the screen" else "The clock rejected the countdown stop (state $state)",
        )
      }
    }
    when (protocolType) {
      ProtocolType.NRF52 -> {
        request(EpdProtocol.nrf52CountdownProbe(), 3_500) {
          EpdProtocol.parseCountdownStatus(it) != null
        }
        val reply = request(EpdProtocol.nrf52CountdownStop(), 3_500) {
          it.size == 2 && (it[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN_STOP
        }
        requireStopOk(reply)
      }

      ProtocolType.DA14585 -> {
        da14585Request(EpdProtocol.da14585CountdownProbe(), 3_000) {
          it.size == 4 && (it[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN_CAPS
        }
        val reply = da14585Request(EpdProtocol.da14585CountdownStop(), 3_000) {
          it.size == 2 && (it[0].toInt() and 0xFF) == EpdProtocol.NRF52_CMD_COUNTDOWN_STOP
        }
        requireStopOk(reply)
      }

      ProtocolType.HMCLOCK -> throw BleException("HMCLOCK firmware does not support countdowns")

      ProtocolType.UNKNOWN -> throw BleException("Not connected")
    }
    _deviceInfo.update { it?.copy(displayMode = DisplayModes.CLOCK_FACE) }
  }

  // --------------------------------------------------------------- images

  /**
   * Requests low-latency BLE connection interval for bulk image or animation bursts
   * and restores balanced power-saving cadence afterward.
   */
  @SuppressLint("MissingPermission")
  private suspend fun <T> withHighSpeedLink(block: suspend () -> T): T {
    runCatching { gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
    return try {
      block()
    } finally {
      withContext(NonCancellable) {
        runCatching { gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED) }
      }
    }
  }

  /**
   * Uploads packed planes. nRF52 streams the black plane, then the optional
   * red plane and finishes with REFRESH; DA14585 sends 16-byte RXTX blocks.
   */
  suspend fun uploadImage(
    planes: ImageProcessor.EpdPlanes,
    panel: PanelSize,
    stopClock: Boolean = panel.nrf52ColumnMajor,
    onProgress: ((Int) -> Unit)? = null,
  ) {
    withHighSpeedLink {
      when (protocolType) {
        ProtocolType.NRF52 -> uploadNrf52Image(planes, panel, stopClock, onProgress)
        ProtocolType.DA14585 -> uploadDa14585Image(planes, panel, onProgress)
        ProtocolType.HMCLOCK -> uploadHmClockImage(planes, panel, onProgress)
        ProtocolType.UNKNOWN -> throw BleException("Not connected")
      }
    }
  }

  /**
   * HMCLOCK streams the raw framebuffer with `0x9A` chunks and commits with
   * `0x9B`. The red plane is always sent, even when empty, so stale red bits
   * from a previous picture are cleared.
   */
  private suspend fun uploadHmClockImage(
    planes: ImageProcessor.EpdPlanes,
    panel: PanelSize,
    onProgress: ((Int) -> Unit)?,
  ) {
    val fbBytes = planes.black.size
    if (fbBytes <= 0 || fbBytes > 4736) {
      throw BleException("Invalid HMCLOCK framebuffer size: $fbBytes bytes")
    }
    val red = planes.red
    if (red != null && red.size != fbBytes) {
      throw BleException("HMCLOCK red plane size (${red.size}) does not match black ($fbBytes)")
    }
    val strides = listOf(planes.black, red ?: ByteArray(fbBytes))
    val total = strides.size * fbBytes
    var done = 0
    strides.forEachIndexed { index, data ->
      var offset = 0
      while (offset < data.size) {
        val end = minOf(offset + EpdProtocol.HMCLOCK_IMAGE_CHUNK, data.size)
        hmClockWrite(
          EpdProtocol.hmClockImageChunk(
            red = index == 1,
            offset = offset,
            data = data.copyOfRange(offset, end),
          ),
        )
        delay(6)
        done += end - offset
        offset = end
        onProgress?.invoke((done * 98) / total)
      }
    }
    onProgress?.invoke(99)
    hmClockWrite(EpdProtocol.hmClockImageCommit())
    delay(2_500)
    _deviceInfo.update {
      it?.copy(displayMode = HmClockFace.PICTURE.index, panel = panel)
    }
    onProgress?.invoke(100)
  }

  /** Streams 1bpp BW animation frames to HMCLOCK via `0x9E`/`0x9F` using PackBits RLE + XOR delta. */
  suspend fun streamHmClockAnimation(
    planes: List<ByteArray>,
    fps: Int = 6,
    cleanEvery: Int = 0,
    loop: Boolean = true,
    onFrame: (index: Int, total: Int, rleBytes: Int) -> Unit = { _, _, _ -> },
  ) {
    if (planes.isEmpty()) throw BleException("No animation frames to stream")
    val channel = Channel<ByteArray>(Channel.UNLIMITED)
    for (p in planes) channel.trySend(p)
    channel.close()
    streamHmClockAnimationLive(
      frames = channel,
      totalHint = planes.size,
      fps = fps,
      cleanEvery = cleanEvery,
      loop = loop,
      onFrame = onFrame,
    )
  }

  /**
   * Live producer-consumer HMCLOCK animation streamer: starts playback as soon as
   * the first frame arrives on [frames], caching up to [MAX_ANIM_CACHE_FRAMES]
   * planes (~10 MB) so long videos/GIFs (e.g. 3m39s Bad Apple) play immediately
   * without waiting for upfront full decoding and still loop seamlessly afterward.
   */
  suspend fun streamHmClockAnimationLive(
    frames: ReceiveChannel<ByteArray>,
    totalHint: Int? = null,
    fps: Int = 4,
    cleanEvery: Int = 25,
    loop: Boolean = true,
    onFrame: (index: Int, total: Int, rleBytes: Int) -> Unit = { _, _, _ -> },
  ) {
    ensureProtocol(ProtocolType.HMCLOCK)
    val characteristic = hmClockLongValue ?: throw BleException("HMCLOCK channel is not ready")

    val firstFrame = frames.receiveCatching().getOrNull()
      ?: throw BleException("No animation frames to stream")

    val mtu = _deviceInfo.value?.mtu ?: 23
    val maxPkt = minOf(160, maxOf(20, mtu - 3))
    val chunkMax = maxOf(16, maxPkt - 2)
    val intervalMs = (1000L / fps.coerceIn(1, 12)).coerceAtLeast(80L)

    hmClockWrite(EpdProtocol.hmClockAnimControl(true))
    delay(750)

    try {
      withHighSpeedLink {
      val cached = ArrayList<ByteArray>()
      var cacheOverflow = false
      var frameCounter = 0
      var prevPlane: ByteArray? = null
      var loopRound = 0
      var indexInRound = 0

      // Round 0: consume live from channel (starting with pre-fetched firstFrame)
      var pending: ByteArray? = firstFrame
      while (pending != null) {
        val plane = pending
        if (!cacheOverflow) {
          if (cached.size < MAX_ANIM_CACHE_FRAMES) {
            cached += plane
          } else {
            cached.clear()
            cacheOverflow = true
          }
        }
        val expectedTotal = maxOf(indexInRound + 1, totalHint ?: (indexInRound + 1))
        prevPlane = streamOneHmClockFrame(
          characteristic = characteristic,
          chunkMax = chunkMax,
          intervalMs = intervalMs,
          plane = plane,
          prevPlane = prevPlane,
          indexInRound = indexInRound,
          total = expectedTotal,
          frameCounter = frameCounter,
          loopRound = loopRound,
          cleanEvery = cleanEvery,
          onFrame = onFrame,
        )
        frameCounter++
        indexInRound++
        pending = frames.receiveCatching().getOrNull()
      }

      if (!loop || cacheOverflow || cached.isEmpty()) return@withHighSpeedLink

      val finalTotal = cached.size
      while (true) {
        loopRound++
        for ((index, plane) in cached.withIndex()) {
          prevPlane = streamOneHmClockFrame(
            characteristic = characteristic,
            chunkMax = chunkMax,
            intervalMs = intervalMs,
            plane = plane,
            prevPlane = prevPlane,
            indexInRound = index,
            total = finalTotal,
            frameCounter = frameCounter,
            loopRound = loopRound,
            cleanEvery = cleanEvery,
            onFrame = onFrame,
          )
          frameCounter++
        }
      }
      }
    } finally {
      withContext(NonCancellable) {
        repeat(3) { attempt ->
          delay(if (attempt == 0) 120L else 180L)
          if (runCatching { hmClockWrite(EpdProtocol.hmClockAnimControl(false)) }.isSuccess) {
            return@withContext
          }
        }
      }
    }
  }

  private suspend fun streamOneHmClockFrame(
    characteristic: BluetoothGattCharacteristic,
    chunkMax: Int,
    intervalMs: Long,
    plane: ByteArray,
    prevPlane: ByteArray?,
    indexInRound: Int,
    total: Int,
    frameCounter: Int,
    loopRound: Int,
    cleanEvery: Int,
    onFrame: (index: Int, total: Int, rleBytes: Int) -> Unit,
  ): ByteArray {
    val startedAt = SystemClock.elapsedRealtime()
    val doClean =
      (loopRound > 0 && indexInRound == 0) ||
        (cleanEvery > 0 && frameCounter > 0 && (frameCounter % cleanEvery) == 0)
    val rle: ByteArray
    val baseFlags: Int
    if (prevPlane == null || indexInRound == 0 || prevPlane.size != plane.size || doClean) {
      rle = EpdProtocol.packBitsEncode(plane)
      baseFlags = EpdProtocol.HMCLOCK_ANIM_KEYFRAME or if (doClean) EpdProtocol.HMCLOCK_ANIM_CLEAN else 0
    } else {
      val delta = ByteArray(plane.size) { i -> (plane[i].toInt() xor prevPlane[i].toInt()).toByte() }
      val deltaRle = EpdProtocol.packBitsEncode(delta)
      val keyRle = EpdProtocol.packBitsEncode(plane)
      if (keyRle.size < deltaRle.size) {
        rle = keyRle
        baseFlags = EpdProtocol.HMCLOCK_ANIM_KEYFRAME
      } else {
        rle = deltaRle
        baseFlags = 0
      }
    }
    val payload = if (rle.isEmpty()) byteArrayOf(0, 0) else rle
    var off = 0
    while (off < payload.size) {
      val end = minOf(payload.size, off + chunkMax)
      var fl = baseFlags
      if (off == 0) fl = fl or EpdProtocol.HMCLOCK_ANIM_START
      if (end == payload.size) fl = fl or EpdProtocol.HMCLOCK_ANIM_COMMIT
      val pkt = EpdProtocol.hmClockAnimFrameChunk(fl, payload.copyOfRange(off, end))
      writeTo(characteristic, pkt, withResponse = true, quiet = true)
      off = end
    }
    onFrame(indexInRound, total, payload.size)
    val postCommitMinMs = if (doClean) 800L else 230L
    val targetRemainMs = intervalMs - (SystemClock.elapsedRealtime() - startedAt)
    delay(maxOf(postCommitMinMs, targetRemainMs))
    return plane
  }

  private suspend fun uploadNrf52Image(
    planes: ImageProcessor.EpdPlanes,
    panel: PanelSize,
    stopClock: Boolean,
    onProgress: ((Int) -> Unit)?,
  ) {
    val chunkSize = _deviceInfo.value?.imageChunkSize ?: EpdProtocol.NRF52_DEFAULT_CHUNK
    val is290 = panel == PanelSize.P296x128
    if (stopClock) {
      // Mode 0 stops the clock/album tick before INIT resets the transfer guard.
      sendNrf52Mode(DisplayModes.PICTURE)
      delay(150)
    }
    if (is290) {
      initializeNrf52ClockImageTransfer()
    } else {
      write(EpdProtocol.nrf52Init())
      delay(100)
    }

    val redEnabled = planes.red != null
    sendNrf52Plane(planes.black, blackPlane = true, chunkSize, 0, if (redEnabled) 48 else 95, onProgress)
    planes.red?.let {
      sendNrf52Plane(it, blackPlane = false, chunkSize, 48, 95, onProgress)
    }
    onProgress?.invoke(97)
    if (is290) {
      // Unflagged mode 3 clears the clock-image layer without drawing; REFRESH
      // then selects and persists the picture itself.
      sendNrf52Mode(3)
    }
    write(EpdProtocol.nrf52Refresh())
    if (stopClock) delay(32_000)
    _deviceInfo.update { it?.copy(displayMode = DisplayModes.PICTURE) }
    onProgress?.invoke(100)
  }

  /**
   * 2.9" firmware acknowledges INIT with an ASCII `t=<bytes>` notification and
   * only then accepts the image planes.
   */
  private suspend fun initializeNrf52ClockImageTransfer() {
    val ready = CompletableDeferred<Unit>()
    val watcher = scope.launch {
      notifications.first { isClockImageInitNotification(it) }
      ready.complete(Unit)
    }
    try {
      write(EpdProtocol.nrf52Init())
      val acknowledged = withTimeoutOrNull(45_000) { ready.await() } != null
      if (!acknowledged) {
        throw BleException("The clock did not acknowledge the image transfer")
      }
    } finally {
      watcher.cancel()
    }
  }

  private fun isClockImageInitNotification(data: ByteArray): Boolean {
    if (data.isEmpty() || data.size > 64) return false
    val text = String(data, Charsets.US_ASCII).trim()
    return text.startsWith("t=") && text.length > 2 && text.substring(2).all { it.isDigit() }
  }

  private suspend fun sendNrf52Plane(
    data: ByteArray,
    blackPlane: Boolean,
    chunkSize: Int,
    startPercent: Int,
    endPercent: Int,
    onProgress: ((Int) -> Unit)?,
  ) {
    var offset = 0
    var chunkIndex = 0
    val total = (data.size + chunkSize - 1) / chunkSize
    while (offset < data.size) {
      val end = minOf(offset + chunkSize, data.size)
      val chunk = data.copyOfRange(offset, end)
      write(EpdProtocol.nrf52WriteImageChunk(offset, blackPlane, chunk))
      chunkIndex++
      val percent = startPercent + (chunkIndex * (endPercent - startPercent)) / total
      onProgress?.invoke(percent)
      offset = end
      delay(8)
    }
  }

  private suspend fun uploadDa14585Image(
    planes: ImageProcessor.EpdPlanes,
    panel: PanelSize,
    onProgress: ((Int) -> Unit)?,
  ) {
    val characteristic = mainCharacteristic ?: throw BleException("DA14585 image channel is not ready")
    val activeGatt = gatt ?: throw BleException("Not connected")
    if (panel != PanelSize.P400x300) {
      write(
        byteArrayOf(
          0x8F.toByte(),
          ((panel.width shr 8) and 0xFF).toByte(),
          (panel.width and 0xFF).toByte(),
          ((panel.height shr 8) and 0xFF).toByte(),
          (panel.height and 0xFF).toByte(),
        ),
      )
      delay(50)
    }
    val alternate = planes.black.size == 3_500 || planes.black.size == 9_000
    val planesToSend = listOfNotNull(
      planes.black to true,
      // DA14585 BWR expects 1 = red, 0 = non-red (inverted vs nRF52).
      planes.red?.let { red -> ByteArray(red.size) { i -> (red[i].toInt() xor 0xFF).toByte() } to false },
    )
    var done = 0
    val totalBytes = planesToSend.sumOf { it.first.size }
    for ((data, black) in planesToSend) {
      var offset = 0
      while (offset < data.size) {
        val end = minOf(offset + DA14585_IMAGE_CHUNK, data.size)
        val chunk = data.copyOfRange(offset, end)
        gattMutex.withLock {
          writeCharacteristic(
            activeGatt,
            characteristic,
            EpdProtocol.da14585ImagePacket(black, offset, chunk, alternate),
            withResponse = true,
          )
        }
        delay(4)
        offset = end
        done += chunk.size
        onProgress?.invoke((done * 95) / totalBytes)
      }
    }
    // The legacy 4.2" firmware needs a short pause after the last block before
    // the refresh command, as in the reference client.
    delay(300)
    write(EpdProtocol.da14585Refresh())
    _deviceInfo.update { it?.copy(displayMode = DisplayModes.PICTURE, panel = panel) }
    onProgress?.invoke(100)
  }

  // ---------------------------------------------------------- VN transport

  /** Read-only capability probe (opcode 0). */
  suspend fun vnProbe(): VnStatus {
    ensureProtocol(ProtocolType.NRF52)
    val reply = vnRequest(EpdProtocol.VN_OP_PROBE)
    return EpdProtocol.parseVnStatus(reply)
      ?: throw BleException("The clock did not report VNTransport capabilities")
  }

  /**
   * Sends one VNTransport frame and waits for the reply with the same opcode
   * and sequence number. Device status byte 0 means success.
   */
  suspend fun vnRequest(
    op: Int,
    body: ByteArray = ByteArray(0),
    timeoutMs: Long = 15_000,
  ): ByteArray {
    val sequence = vnSequence.incrementAndGet() and 0xFF
    val frame = EpdProtocol.vnFrame(op, sequence, body)
    val reply = request(frame, timeoutMs) { data ->
      EpdProtocol.isVnFrame(data) &&
        (data[3].toInt() and 0xFF) == op &&
        (data[4].toInt() and 0xFF) == sequence
    }
    val status = EpdProtocol.vnStatus(reply)
      ?: throw BleException("Malformed VNTransport reply")
    if (status != EpdProtocol.VN_STATUS_OK) throw BleReplyException.forStatus(status)
    return reply
  }

  /** Reads [length] bytes from the clock's flash using the fast read opcode. */
  suspend fun vnRead(address: Long, length: Int): ByteArray {
    if (length <= 0) return ByteArray(0)
    val result = ByteArray(length)
    var position = 0
    while (position < length) {
      val take = minOf(4_096, length - position)
      val reply = vnRequest(
        EpdProtocol.VN_OP_READ_FAST,
        EpdProtocol.u32le(address + position) + byteArrayOf(take.toByte(), (take shr 8).toByte()),
      )
      val chunk = unpackVnRead(reply, take)
      if (chunk.isEmpty()) throw BleException("The clock returned an empty flash read")
      chunk.copyInto(result, position)
      position += chunk.size
      if (position < length && chunk.size == 0) break
    }
    return result
  }

  private fun unpackVnRead(reply: ByteArray, limit: Int): ByteArray {
    if (reply.size < 8) throw BleException("Not enough data in the flash read reply")
    val wireLength = EpdProtocol.readU16le(reply, 6)
    val length = wireLength and 0x7FFF
    if (length == 0 || length > limit) throw BleException("Invalid flash read length")
    if (wireLength and 0x8000 != 0) {
      if (reply.size != 8 + length) throw BleException("Truncated flash read reply")
      return reply.copyOfRange(8, 8 + length)
    }
    val result = ByteArray(length)
    var at = 8
    var position = 0
    while (at < reply.size) {
      val run = reply[at++].toInt() and 0xFF
      if (run == 0 || run > length - position) throw BleException("Invalid RLE data")
      if (at >= reply.size) throw BleException("Truncated RLE data")
      result.fill(reply[at++], position, position + run)
      position += run
    }
    if (position != length) throw BleException("Incomplete RLE data")
    return result
  }

  /** Writes a data blob using the generic begin/chunk/commit sequence. */
  suspend fun vnWriteBlob(
    bytes: ByteArray,
    beginOp: Int,
    beginBody: ByteArray,
    verify: Boolean = false,
    deferRedraw: Boolean = false,
  ) {
    vnRequest(beginOp, beginBody)
    val chunkSize = (vnProbe().chunkSize - 1).coerceIn(8, 244)
    var offset = 0
    while (offset < bytes.size) {
      val end = minOf(offset + chunkSize, bytes.size)
      vnRequest(EpdProtocol.VN_OP_WRITE_CHUNK, EpdProtocol.vnWriteChunkBody(offset, bytes.copyOfRange(offset, end)))
      offset = end
    }
    vnRequest(EpdProtocol.VN_OP_WRITE_COMMIT, EpdProtocol.vnCommitBody(deferRedraw))
    if (verify) vnProbe()
  }

  suspend fun saveDateMarks(marks: List<DateMark>) {
    ensureProtocol(ProtocolType.NRF52)
    val block = EpdProtocol.encodeDateMarks(marks)
    val crc = EpdProtocol.crc32(block)
    // Defer the redraw so the read-back happens with the old screen up; the
    // mode command below repaints the clock face with the new markers.
    vnWriteBlob(
      block,
      EpdProtocol.VN_OP_DATE_MARKS_WRITE,
      EpdProtocol.vnDateMarksWriteBody(crc),
      deferRedraw = true,
    )
    val saved = readDateMarks()
    if (saved == null || !saved.contentEquals(block)) {
      throw BleException("The clock did not store the date marks correctly")
    }
    // The 2.9" profile is identified by 0x29 even when the panel enum could
    // not be resolved; fall back to the panel size otherwise.
    val info = _deviceInfo.value
    val mode = if (info?.panelProfile == 0x29) {
      DisplayModes.DATE_MARKS_29
    } else {
      DisplayModes.dateMarksMode(info?.panel)
    }
    sendNrf52Mode(mode)
  }

  suspend fun readDateMarks(): ByteArray? {
    ensureProtocol(ProtocolType.NRF52)
    val reply = vnRequest(EpdProtocol.VN_OP_DATE_MARKS_READ)
    if (reply.size != 10) throw BleException("Malformed date-mark reply")
    val address = EpdProtocol.readU32le(reply, 6)
    if (address == 0L) return null
    if (address < 0x60010L || address + EpdProtocol.DATE_MARKS_SIZE > 0x80000L) {
      throw BleException("The clock reported an invalid date-mark address")
    }
    val block = vnRead(address, EpdProtocol.DATE_MARKS_SIZE)
    if (!EpdProtocol.isDateMarkBlock(block)) throw BleException("Date-mark data is not valid")
    return block
  }

  /**
   * Stores the 512-byte task/schedule block. Firmware >= 131 accepts the
   * defer-redraw commit flag, so the clock keeps its current face until the
   * caller re-sends a mode; older firmware ignores the byte.
   */
  suspend fun saveTodoConfig(config: TodoConfig, deferRedraw: Boolean = true) {
    ensureProtocol(ProtocolType.NRF52)
    val block = EpdProtocol.encodeTodoConfig(config)
    val firmware = _deviceInfo.value?.firmwareVersion ?: 0
    vnWriteBlob(
      block,
      EpdProtocol.VN_OP_WRITE_CONFIG,
      EpdProtocol.vnWriteConfigBody(EpdProtocol.crc32(block)),
      verify = true,
      deferRedraw = deferRedraw && firmware >= 131,
    )
    val probe = vnProbe()
    val stored = vnRead(probe.baseAddress + 16, block.size)
    if (!stored.contentEquals(block)) {
      throw BleException("The clock did not store the task list correctly")
    }
  }

  // ---------------------------------------------------------------- battery

  /** Reads the main characteristic if it is readable; otherwise keeps the last value. */
  suspend fun refreshBattery(): BatteryStatus? {
    if (protocolType == ProtocolType.HMCLOCK) {
      return readHmClockBattery() ?: _battery.value
    }
    val characteristic = mainCharacteristic ?: return _battery.value
    if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_READ == 0) {
      return _battery.value
    }
    val value = runCatching { readCharacteristic(characteristic) }.getOrNull() ?: return _battery.value
    val millivolts = EpdProtocol.parseBatteryNotification(value) ?: return _battery.value
    val status = BatteryStatus(millivolts)
    _battery.value = status
    return status
  }

  // ----------------------------------------------------------- permissions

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
    if (ContextCompat.checkSelfPermission(appContext, permission) != PackageManager.PERMISSION_GRANTED) {
      throw BleException("Missing Bluetooth permission: $permission")
    }
  }

  private fun bluetoothAdapter(): BluetoothAdapter? = bluetoothManager?.adapter

  @SuppressLint("MissingPermission")
  private fun BluetoothDevice.nameOrNull(): String? = runCatching { name }.getOrNull()

  private fun ensureProtocol(expected: ProtocolType) {
    if (protocolType != expected) {
      throw BleException("This command needs a ${expected.displayName} clock")
    }
  }

  private fun failAllWaiters(error: Throwable) {
    synchronized(waiters) {
      for (waiter in waiters) {
        if (!waiter.deferred.isCompleted) waiter.deferred.completeExceptionally(error)
      }
      waiters.clear()
    }
  }

  private fun updateDeviceFromConfig(data: ByteArray) {
    val config = EpdProtocol.parseConfigNotification(data) ?: return
    _deviceInfo.update { info ->
      val current = info ?: return@update null
      val panel = PanelSize.fromModelId(
        modelId = config.modelId,
        panelProfile = config.panelProfile ?: current.panelProfile,
      ) ?: current.panel
      current.copy(
        modelId = config.modelId,
        displayMode = config.displayMode ?: current.displayMode,
        weekStart = config.weekStart ?: current.weekStart,
        panelProfile = config.panelProfile ?: current.panelProfile,
        panel = panel,
      )
    }
    log(LogDirection.INFO, "nRF52 model ${config.modelId}${config.displayMode?.let { ", mode $it" } ?: ""}")
  }

  fun setPanel(panel: PanelSize) {
    _deviceInfo.update { it?.copy(panel = panel) }
  }

  // ------------------------------------------------------------- callbacks

  private fun handleNotification(value: ByteArray) {
    _notifications.tryEmit(value)
    synchronized(waiters) {
      val waiter = waiters.firstOrNull { !it.deferred.isCompleted && it.matcher(value) }
      if (waiter != null) {
        waiters.remove(waiter)
        waiter.deferred.complete(value)
      }
    }
    EpdProtocol.parseBatteryNotification(value)?.let {
      _battery.value = BatteryStatus(it)
      log(LogDirection.IN, "battery $it mV")
    }
    EpdProtocol.parseMtuNotification(value)?.let {
      _deviceInfo.update { info -> info?.copy(mtu = it, reportedMtu = it) }
    }
    updateDeviceFromConfig(value)
    if (isPrintableText(value)) {
      log(LogDirection.IN, String(value, Charsets.US_ASCII).trim())
    } else {
      log(LogDirection.IN, toHex(value))
    }
  }

  private fun isPrintableText(value: ByteArray): Boolean =
    value.size >= 3 && value.all { it.toInt() in 0x20..0x7E || it.toInt() == 0x0A }

  private val gattCallback = object : BluetoothGattCallback() {
    @SuppressLint("MissingPermission")
    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
        connectionSignal?.complete(status)
        log(LogDirection.INFO, "GATT connected")
      } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
        val disconnectErr = BleException("The clock disconnected (status $status)")
        connectionSignal?.completeExceptionally(disconnectErr)
        discoverySignal?.completeExceptionally(disconnectErr)
        mtuSignal?.completeExceptionally(disconnectErr)
        writeSignal?.completeExceptionally(disconnectErr)
        descriptorSignal?.completeExceptionally(disconnectErr)
        readSignal?.completeExceptionally(disconnectErr)
        failAllWaiters(disconnectErr)
        if (this@BleManager.gatt === gatt) {
          this@BleManager.gatt = null
          mainCharacteristic = null
          rxtxCharacteristic = null
          versionCharacteristic = null
          hmClockLongValue = null
          hmClockAdc = null
          hmClockSleepCache = SleepSchedule.DISABLED
          protocolType = ProtocolType.UNKNOWN
          _battery.value = null
          _connectionState.value = ConnectionState.DISCONNECTED
          _deviceInfo.update { it?.copy(protocol = ProtocolType.UNKNOWN) }
        }
        runCatching { gatt.close() }
        log(LogDirection.INFO, "GATT disconnected (status $status)")
      } else if (status != BluetoothGatt.GATT_SUCCESS) {
        connectionSignal?.completeExceptionally(BleException("GATT connection failed ($status)"))
      }
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        discoverySignal?.complete(Unit)
      } else {
        log(LogDirection.ERROR, "Service discovery failed ($status)")
        discoverySignal?.completeExceptionally(BleException("Service discovery failed ($status)"))
      }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
      if (status == BluetoothGatt.GATT_SUCCESS) {
        _deviceInfo.update { it?.copy(mtu = mtu) }
        mtuSignal?.complete(mtu)
      } else {
        log(LogDirection.ERROR, "MTU request failed (status $status)")
        mtuSignal?.complete(_deviceInfo.value?.mtu ?: 23)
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
        readSignal?.completeExceptionally(BleException("GATT read failed (status $status)"))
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
        readSignal?.completeExceptionally(BleException("GATT read failed (status $status)"))
      }
    }

    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
      value: ByteArray,
    ) {
      handleNotification(value)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCharacteristicChanged(
      gatt: BluetoothGatt,
      characteristic: BluetoothGattCharacteristic,
    ) {
      @Suppress("DEPRECATION")
      val value = characteristic.value ?: return
      handleNotification(value)
    }
  }

  companion object {
    private const val TAG = "BleManager"
    private const val CONNECT_TIMEOUT_MS = 12_000L
    private const val DISCOVERY_TIMEOUT_MS = 10_000L
    private const val MTU_TIMEOUT_MS = 2_000L
    private const val WRITE_TIMEOUT_MS = 5_000L
    private const val READ_TIMEOUT_MS = 4_000L
    private const val DA14585_IMAGE_CHUNK = 16
    private const val MAX_ANIM_CACHE_FRAMES = 2500

    private const val HEX = "0123456789ABCDEF"

    fun toHex(data: ByteArray): String {
      val builder = StringBuilder(data.size * 3)
      for (byte in data) {
        val value = byte.toInt() and 0xFF
        builder.append(HEX[value ushr 4]).append(HEX[value and 0x0F]).append(' ')
      }
      return builder.toString().trim()
    }
  }
}

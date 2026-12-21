package com.epdclock.m3.ble

import java.time.LocalDate

/**
 * Which firmware family the connected clock speaks.
 *
 * nRF52, legacy DA14585 and HMCLOCK DA14585 share the e-paper panels but use
 * different GATT services and packet layouts, so every command builder is
 * protocol specific.
 */
enum class ProtocolType {
  NRF52,
  DA14585,
  HMCLOCK,
  UNKNOWN,
  ;

  val displayName: String
    get() = when (this) {
      NRF52 -> "nRF52"
      DA14585 -> "DA14585"
      HMCLOCK -> "HMCLOCK"
      UNKNOWN -> "Unknown"
    }
}

/** Faces of the HMCLOCK DA14585 firmware (`0x93` / `0x94`). */
enum class HmClockFace(val index: Int, val label: String) {
  CLOCK(0, "0 · Đồng hồ"),
  CALENDAR(1, "1 · Lịch tháng"),
  PICTURE(2, "2 · Ảnh"),
  EVENT(3, "3 · Sự kiện"),
  DASHBOARD(4, "4 · Dashboard"),
  MINIMAL(5, "5 · Tối giản"),
  NOTES(6, "6 · Ghi chú"),
  TIMER(7, "7 · Đếm ngược"),
  PROGRESS(8, "8 · Tiến độ"),
  WORLD(9, "9 · Giờ kép"),
  ANALOG(10, "10 · Đồng hồ kim"),
  HORSE(11, "11 · Lịch Ngựa"),
  WEEK_VERT(12, "12 · Lịch giờ dọc"),
  PET(13, "13 · Thú cưng"),
  SETUP(14, "14 · Can Chi & Setup"),
  ;

  companion object {
    fun from(index: Int?): HmClockFace? = entries.firstOrNull { it.index == index }
  }
}

/**
 * The `0xFF01` read-back: the firmware's current civil time plus the
 * counters used by the drift-calibration flow, optional panel geometry
 * bytes `[13..17]` (`ui_w`, `ui_h`, `scr_mode`), and active face `[18]`.
 *
 * `calMinute` counts minutes since the last clock sync and `fixup` is the stored
 * correction in seconds. Calibration is only accepted once the clock has run for
 * two days after a sync, matching the reference web client.
 */
data class HmClockStatus(
  val year: Int,
  val month: Int,
  val day: Int,
  val hour: Int,
  val minute: Int,
  val second: Int,
  val calMinute: Int,
  val fixup: Int,
  val uiWidth: Int? = null,
  val uiHeight: Int? = null,
  val scrMode: Int? = null,
  val clockFace: Int? = null,
  val temperatureC: Int? = null,
  val timerRemainingMin: Int? = null,
  val timerState: Int? = null,
  val tz2OffsetMin: Int? = null,
  val firmwareBuild: Int? = null,
) {
  val timeText: String
    get() = "%04d-%02d-%02d %02d:%02d:%02d".format(year, month, day, hour, minute, second)

  val isSynced: Boolean get() = calMinute >= 0
  val canCalibrate: Boolean get() = calMinute >= CALIBRATION_MINUTES
  val supportsRedPlane: Boolean get() = scrMode?.let { (it and 0x20) != 0 } ?: true

  companion object {
    /** The web client requires at least two days between sync and calibration. */
    const val CALIBRATION_MINUTES = 2_880
  }
}

/** Panel geometries reported by the reference web client. */
enum class PanelSize(val width: Int, val height: Int, val label: String) {
  P212x104(212, 104, "2.13\" BW 212x104"),
  P250x128(250, 128, "2.13\" BWR 250x128"),
  P296x128(296, 128, "2.9\" BWR 296x128"),
  P400x300(400, 300, "4.2\" BWR 400x300"),
  P800x480(800, 480, "7.5\" BWR 800x480"),
  ;

  val sizeLabel: String get() = "$width x $height"

  /** Bytes needed for one packed 1bpp plane. */
  val planeBytes: Int get() = (width * height + 7) / 8

  /** 2.13"/2.9" firmware stores bytes column-first. */
  val nrf52ColumnMajor: Boolean get() = this == P212x104 || this == P250x128 || this == P296x128

  companion object {
    /** nRF52 model 2 exposes its panel through this profile byte. */
    fun fromPanelProfile(profile: Int?): PanelSize? = when (profile) {
      0x21 -> P250x128
      0x29 -> P296x128
      else -> null
    }

    /** nRF52 model id reported in the configuration notification. */
    fun fromModelId(modelId: Int?, panelProfile: Int? = null): PanelSize? = when (modelId) {
      2 -> fromPanelProfile(panelProfile) ?: P250x128
      3, 4 -> P400x300
      7 -> P800x480
      else -> null
    }

    /** Matches reported logical canvas width/height (e.g. HMCLOCK 0xFF01) to a panel preset. */
    fun fromDimensions(width: Int?, height: Int?): PanelSize? = when (width) {
      212 -> if (height == 104) P212x104 else null
      250 -> if (height == 128 || height == 122) P250x128 else null
      296 -> if (height == 128) P296x128 else null
      400 -> if (height == 300) P400x300 else null
      800 -> if (height == 480) P800x480 else null
      else -> null
    }
  }
}

/** nRF52 display mode byte used by SET_TIME (0x20). */
object DisplayModes {
  const val PICTURE = 0
  const val CALENDAR = 1
  const val CLOCK_FACE = 2
  const val CLOCK_IMAGE = 7
  const val COUNTDOWN = 8
  const val DATE_MARKS_213 = 11
  const val DATE_MARKS_29 = 12

  /** Keep the face the firmware already had selected. */
  const val PRESERVE_FACE = 0xFF

  /** OR into a mode byte to keep the explicit face (web: `mode | 0x40`). */
  const val KEEP_FACE_FLAG = 0x40

  fun dateMarksMode(panel: PanelSize?): Int =
    if (panel == PanelSize.P296x128) DATE_MARKS_29 else DATE_MARKS_213
}

enum class WeekStart(val value: Int, val label: String) {
  SUNDAY(0, "Sunday"),
  MONDAY(1, "Monday"),
  ;

  companion object {
    fun from(value: Int?): WeekStart = if (value == 1) MONDAY else SUNDAY
  }
}

/** A device returned by a BLE scan. */
data class BleDeviceInfo(
  val address: String,
  val name: String?,
  val rssi: Int,
  val protocolHint: ProtocolType = ProtocolType.UNKNOWN,
  val firmwareBuild: Int? = null,
) {
  val displayName: String get() = name?.takeIf { it.isNotBlank() } ?: address
}

/** Everything the app learned about the connected clock. */
data class DeviceInfo(
  val address: String,
  val name: String? = null,
  val protocol: ProtocolType = ProtocolType.UNKNOWN,
  val firmwareVersion: Int? = null,
  val modelId: Int? = null,
  val panelProfile: Int? = null,
  val displayMode: Int? = null,
  val weekStart: WeekStart? = null,
  val panel: PanelSize? = null,
  val mtu: Int = 23,
  val reportedMtu: Int? = null,
) {
  val imageChunkSize: Int
    get() = reportedMtu?.let { (it - 2).coerceIn(18, 244) } ?: 128

  /** True when this HMCLOCK device is running on the 2.9" nRF52811 port rather than DA14585. */
  val isNrf52811: Boolean
    get() = protocol == ProtocolType.HMCLOCK &&
      (panel == PanelSize.P296x128 || name?.startsWith("NRF_", ignoreCase = true) == true)

  /** True when the firmware can drive the red e-paper plane. */
  val supportsRedPlane: Boolean
    get() = when {
      protocol == ProtocolType.HMCLOCK -> true
      protocol == ProtocolType.DA14585 -> panel == PanelSize.P400x300
      modelId == 2 -> panelProfile != null
      modelId == 3 || modelId == 7 -> true
      else -> false
    }
}

enum class ConnectionState {
  DISCONNECTED,
  SCANNING,
  CONNECTING,
  DISCOVERING,
  READY,
  FAILED,
  ;

  val isConnected: Boolean get() = this == READY
}

/** Battery telemetry: supports both 3.0 V CR2450 coin cells (HMCLOCK) and 3.7 V Li-ion cells. */
data class BatteryStatus(
  val millivolts: Int,
  val isCoinCell: Boolean = false,
) {
  val volts: Float get() = millivolts / 1000f

  /** Rough voltage-to-percent curve matching CR2450 (2.2–3.0 V) or single-cell Li-ion (3.3–4.2 V). */
  val percent: Int
    get() = if (isCoinCell) {
      (((millivolts - 2200) * 100) / (3000 - 2200)).coerceIn(0, 100)
    } else {
      (((millivolts - 3300) * 100) / (4200 - 3300)).coerceIn(0, 100)
    }
}

data class SleepSchedule(
  val enabled: Boolean,
  val startHour: Int,
  val startMinute: Int,
  val endHour: Int,
  val endMinute: Int,
  /** null when firmware reported no live `active` flag. */
  val active: Boolean? = null,
) {
  val startMinutes: Int get() = startHour * 60 + startMinute
  val endMinutes: Int get() = endHour * 60 + endMinute

  fun hasValidTimes(): Boolean =
    startHour in 0..23 && endHour in 0..23 &&
      startMinute in 0..59 && endMinute in 0..59

  companion object {
    val DISABLED = SleepSchedule(false, 22, 0, 6, 0)
  }
}

/** LED effects understood by nRF52 `0xE8` firmware. */
enum class LedEffect(val code: Int) {
  STOP(0x00),
  GREEN(0x01),
  RED(0x02),
  SOS(0x03),
  POLICE(0x04),
  CUSTOM(0x05),
  SAVE_BOOT_COLOR(0x06),
  HOURLY_CHIME(0x07),
  ALARM_SCHEDULE(0x08),
  READ_ALARM(0xFC),
  READ_HOURLY_CHIME(0xFD),
  READ_BOOT_COLOR(0xFE),
  PROBE(0xFF),
  ;

  companion object {
    fun from(code: Int): LedEffect? = entries.firstOrNull { it.code == code }
  }
}

/**
 * One custom blink sequence. Colours are bit masks: red = 1, green = 2,
 * blue = 4. `onTenths`/`offTenths` are tenths of a second (web UI values 1..20).
 */
data class LedPattern(
  val groups: List<Int>,
  val onTenths: Int,
  val offTenths: Int,
) {
  init {
    require(groups.isNotEmpty()) { "At least one colour group is required" }
    require(groups.size <= 3) { "At most three colour groups are supported" }
    require(groups.all { it in 1..7 }) { "Colour mask must be 1..7" }
    require(onTenths in 1..20) { "onTenths must be 1..20" }
    require(offTenths in 0..20) { "offTenths must be 0..20" }
  }

  /** Payload after the `seconds` byte: a, b, on, off[, c]. */
  fun parameters(): ByteArray {
    val bytes = ArrayList<Byte>(5)
    bytes += groups[0].toByte()
    bytes += (groups.getOrNull(1) ?: 0).toByte()
    bytes += onTenths.toByte()
    bytes += offTenths.toByte()
    if (groups.size == 3) bytes += groups[2].toByte()
    return bytes.toByteArray()
  }
}

/** Result of a `0xE8` exchange. */
data class LedStatus(
  val state: Int,
  val effect: Int,
  val value: Int,
  val features: Int = 0,
) {
  val isOk: Boolean get() = state == 0 || state == 5

  companion object {
    const val FEATURE_CUSTOM = 0x01
    const val FEATURE_TRIPLE_GROUP = 0x02
    const val FEATURE_BOOT_COLOR = 0x04
    const val FEATURE_HOURLY_CHIME = 0x08
  }
}

/** Saved alarm-schedule entry read back with `0xFC`. */
data class LedAlarmSchedule(
  val minuteOfDay: Int,
  /** Days since epoch for a one-shot alarm, 0 for a daily alarm. */
  val onceDateDays: Int,
  val mode: Int,
  val seconds: Int,
  val colorA: Int,
  val colorB: Int,
  val colorC: Int,
  val onTenths: Int,
  val offTenths: Int,
) {
  val hour: Int get() = minuteOfDay / 60
  val minute: Int get() = minuteOfDay % 60
  val isEnabled: Boolean get() = mode != 0
  val isDaily: Boolean get() = onceDateDays == 0

  /** Payload of the alarm write packet (after the leading `8`/`0` byte). */
  fun toPayload(): ByteArray = byteArrayOf(
    (minuteOfDay and 0xFF).toByte(),
    ((minuteOfDay shr 8) and 0xFF).toByte(),
    (if (isDaily) 0 else 1).toByte(),
    0,
    mode.toByte(),
    seconds.toByte(),
    colorA.toByte(),
    colorB.toByte(),
    colorC.toByte(),
    onTenths.toByte(),
    offTenths.toByte(),
    0,
  )

  companion object {
    val DISABLED = LedAlarmSchedule(0, 0, 0, 0, 0, 0, 0, 0, 0)
  }
}

/** Countdown request packet, layout `D6 style yearLo yearHi month day len label`. */
data class CountdownRequest(
  val year: Int,
  val month: Int,
  val day: Int,
  val label: String = "",
  /** 0 = first countdown layout, 1 = alternate layout. */
  val style: Int = 0,
) {
  init {
    require(year in 2000..2099) { "Countdown year must be 2000..2099" }
    require(month in 1..12) { "Countdown month must be 1..12" }
    require(day in 1..31) { "Countdown day must be 1..31" }
    require(label.length <= 16) { "Countdown labels are limited to 16 characters" }
    require(label.all { it.code in 0..127 }) { "Countdown labels must be ASCII" }
  }

  fun toBytes(): ByteArray = byteArrayOf(
    0xD6.toByte(),
    style.toByte(),
    (year and 0xFF).toByte(),
    ((year shr 8) and 0xFF).toByte(),
    month.toByte(),
    day.toByte(),
    label.length.toByte(),
  ) + label.map { (it.code and 0x7F).toByte() }.toByteArray()
}

/** Parsed countdown reply. State 0 = stored, 1 = still writing, 2..4 = errors. */
data class CountdownStatus(
  val state: Int,
  val year: Int,
  val month: Int,
  val day: Int,
  val label: String,
  val running: Boolean? = null,
  val started: Boolean? = null,
)

data class CountdownCapabilities(val maxLabelLength: Int)

/** One task row of the 512-byte todo/schedule configuration. */
data class TodoRow(
  val text: String,
  val done: Boolean = false,
  val red: Boolean = false,
  val alwaysVisible: Boolean = true,
  val start: LocalDate? = null,
  val due: LocalDate? = null,
)

data class TodoConfig(
  val enabled: Boolean = true,
  val title: String = "",
  val rows: List<TodoRow> = emptyList(),
  /** Only used by "full" mode (8 rows / 64-byte texts). */
  val showCount: Int = 4,
  val leadMinutes: Int = 0,
  val keepDoneMinutes: Int = 0,
) {
  val isFullMode: Boolean get() = rows.size > 4 || rows.any { !it.alwaysVisible }
}

/** Personal date marker, encoded in the 256-byte `DMK1` block. */
data class DateMark(
  val year: Int,
  val month: Int,
  val day: Int,
  val text: String,
) {
  init {
    require(year in 2000..2099) { "Date mark year must be 2000..2099" }
    require(month in 1..12) { "Date mark month must be 1..12" }
    require(day in 1..31) { "Date mark day must be 1..31" }
    require(text.toByteArray(Charsets.UTF_8).size <= 71) { "Date mark text is limited to 71 UTF-8 bytes" }
  }

  val date: LocalDate get() = LocalDate.of(year, month, day)

  companion object {
    val MAX_ROWS = 3
  }
}

data class DailyQuote(val text: String)

/** Result of the read-only VNTransport probe (opcode 0). */
data class VnStatus(
  val protocolVersion: Int,
  val installed: Boolean,
  val pendingWrite: Boolean,
  val chunkSize: Int,
  val baseAddress: Long,
)

enum class OtaTarget { NRF52_SECURE_DFU, DA14585_SUOTA, HMCLOCK_OTA }

enum class OtaPhase {
  IDLE,
  CONNECTING,
  INITIALIZING,
  TRANSFERRING_INIT,
  TRANSFERRING_FIRMWARE,
  VERIFYING,
  ACTIVATING,
  COMPLETED,
  ABORTED,
  FAILED,
}

data class OtaProgress(
  val phase: OtaPhase,
  val percent: Int,
  val message: String,
  val bytesSent: Long = 0,
  val totalBytes: Long = 0,
)

/** One image of an OTA package: an init packet plus the firmware blob. */
class OtaImage(
  val name: String,
  val firmware: ByteArray,
  val initPacket: ByteArray? = null,
) {
  val totalBytes: Long get() = firmware.size.toLong() + (initPacket?.size ?: 0)
}

/** Firmware package extracted from a ZIP (or a raw BIN). */
class OtaPackage(
  val target: OtaTarget,
  val images: List<OtaImage>,
  val version: String? = null,
  val sourceName: String? = null,
  val buildCode: Int? = null,
  val arch: com.epdclock.m3.protocol.EpdProtocol.HmClockArch =
    com.epdclock.m3.protocol.EpdProtocol.HmClockArch.UNKNOWN,
) {
  init {
    require(images.isNotEmpty()) { "An OTA package needs at least one image" }
  }

  /** Primary image (the first one), kept for single-image callers. */
  val firmware: ByteArray get() = images.first().firmware
  val initPacket: ByteArray? get() = images.first().initPacket
  val firmwareSize: Long get() = images.sumOf { it.totalBytes }

  val isMultiImage: Boolean get() = images.size > 1
}

class BleException(message: String, cause: Throwable? = null) : Exception(message, cause)

enum class LogDirection { IN, OUT, INFO, ERROR }

/** One line of the live BLE log shown in the UI. */
data class BleLogEvent(
  val direction: LogDirection,
  val message: String,
  val timestamp: Long = System.currentTimeMillis(),
)

class BleReplyException(
  val packet: ByteArray,
  message: String,
  /** Device-side status byte, when the reply carries one. */
  val status: Int? = packet.getOrNull(5)?.toInt()?.and(0xFF),
) : Exception(message) {
  companion object {
    fun forStatus(status: Int): BleReplyException = BleReplyException(
      packet = byteArrayOf(status.toByte()),
      message = when (status) {
        1 -> "The clock could not detect its flash memory."
        2 -> "The clock memory is busy or the write failed."
        3 -> "The clock rejected the payload."
        4 -> "The clock failed to verify the data."
        5 -> "The clock is busy refreshing the display."
        else -> "The clock rejected the operation (status $status)."
      },
      status = status,
    )
  }
}

class OtaException(message: String, cause: Throwable? = null) : Exception(message, cause)

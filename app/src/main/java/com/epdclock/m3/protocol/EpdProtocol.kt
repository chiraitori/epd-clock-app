package com.epdclock.m3.protocol

import com.epdclock.m3.ble.CountdownCapabilities
import com.epdclock.m3.ble.CountdownRequest
import com.epdclock.m3.ble.CountdownStatus
import com.epdclock.m3.ble.DateMark
import com.epdclock.m3.ble.HmClockFace
import com.epdclock.m3.ble.HmClockStatus
import com.epdclock.m3.ble.LedAlarmSchedule
import com.epdclock.m3.ble.LedEffect
import com.epdclock.m3.ble.LedPattern
import com.epdclock.m3.ble.LedStatus
import com.epdclock.m3.ble.PanelSize
import com.epdclock.m3.ble.ProtocolType
import com.epdclock.m3.ble.SleepSchedule
import com.epdclock.m3.ble.TodoConfig
import com.epdclock.m3.ble.TodoRow
import com.epdclock.m3.ble.VnStatus
import com.epdclock.m3.ble.WeekStart
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * Packet builders and reply parsers for both clock firmware families.
 *
 * Everything here is pure byte manipulation so it can be unit tested without an
 * Android device. Transport, queueing and GATT details live in `BleManager`.
 */
object EpdProtocol {

  // ---------------------------------------------------------------- services

  val NRF52_SERVICE: UUID = UUID.fromString("62750001-d828-918d-fb46-b6c11c675aec")
  val NRF52_CHARACTERISTIC: UUID = UUID.fromString("62750002-d828-918d-fb46-b6c11c675aec")
  val NRF52_APP_VERSION: UUID = UUID.fromString("62750003-d828-918d-fb46-b6c11c675aec")
  val NRF52_DFU_SERVICE: UUID = UUID.fromString("0000fe59-0000-1000-8000-00805f9b34fb")

  val DA14585_RXTX_SERVICE: UUID = UUID.fromString("00001f10-0000-1000-8000-00805f9b34fb")
  val DA14585_LEGACY_EPD_SERVICE: UUID = UUID.fromString("13187b10-eba9-a3ba-044e-83d3217d9a38")
  val DA14585_LEGACY_EPD_CHARACTERISTIC: UUID =
    UUID.fromString("4b646063-6264-f3a7-8941-e65356ea82fe")
  val DA14585_DFU_SERVICE: UUID = UUID.fromString("0000221f-0000-1000-8000-00805f9b34fb")

  /** HMCLOCK DA14585 firmware (custom profile service `0xFF00`). */
  val HMCLOCK_SERVICE: UUID = UUID.fromString("0000ff00-0000-1000-8000-00805f9b34fb")
  val HMCLOCK_LONG_VALUE: UUID = UUID.fromString("0000ff01-0000-1000-8000-00805f9b34fb")
  val HMCLOCK_ADC1: UUID = UUID.fromString("0000ff02-0000-1000-8000-00805f9b34fb")
  val HMCLOCK_CONTROL_POINT: UUID = UUID.fromString("0000ff03-0000-1000-8000-00805f9b34fb")

  val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

  const val NRF52_NAME_PREFIX = "NRF_EPD"
  const val DA14585_NAME_PREFIX = "DLG-CLOCK"
  const val HMCLOCK_NAME_PREFIX = "DLG-CLOCK"

  // ------------------------------------------------------------ nRF52 opcodes

  const val NRF52_CMD_INIT = 0x01
  const val NRF52_CMD_SEND_COMMAND = 0x03
  const val NRF52_CMD_SEND_DATA = 0x04
  const val NRF52_CMD_REFRESH = 0x05
  const val NRF52_CMD_SET_TIME = 0x20
  const val NRF52_CMD_SET_WEEK_START = 0x21
  const val NRF52_CMD_WRITE_IMAGE = 0x30
  const val NRF52_CMD_WRITE_CLOCK_IMAGE = 0x34
  const val NRF52_CMD_COMMIT_CLOCK_IMAGE = 0x35
  const val NRF52_CMD_ACTIVATE = 0xA0
  const val NRF52_CMD_SET_SLEEP_SCHEDULE = 0xFB
  const val NRF52_CMD_LED = 0xE8
  const val NRF52_CMD_COUNTDOWN = 0xD6
  const val NRF52_CMD_COUNTDOWN_STOP = 0xD7
  const val NRF52_CMD_COUNTDOWN_CAPS = 0xD8

  const val NRF52_IMAGE_FLAG_FIRST = 0x00
  const val NRF52_IMAGE_FLAG_CONTINUE = 0xF0
  const val NRF52_IMAGE_PLANE_BLACK = 0x0F
  const val NRF52_IMAGE_PLANE_RED = 0x00
  const val NRF52_DEFAULT_CHUNK = 128

  // --------------------------------------------------------- DA14585 opcodes

  const val DA14585_CMD_SET_TIME = 0xDD
  const val DA14585_CMD_COMMIT = 0xE2
  const val DA14585_CMD_MODE = 0xE1
  const val DA14585_CMD_IMAGE = 0x03
  const val DA14585_CMD_IMAGE_ALT = 0x04
  const val DA14585_CMD_REFRESH = 0x01
  const val DA14585_IMAGE_PLANE_BLACK = 0xFF
  const val DA14585_IMAGE_PLANE_RED = 0x00

  const val DA14585_MODE_IMAGE = 0x00
  const val DA14585_MODE_CALENDAR = 0x01
  const val DA14585_MODE_CLOCK = 0x02

  // ---------------------------------------------------------- HMCLOCK opcodes

  const val HMCLOCK_CMD_FACTORY_RESET = 0x8F
  const val HMCLOCK_CMD_TOGGLE_FORMAT = 0x90
  const val HMCLOCK_CMD_SET_TIME = 0x91
  const val HMCLOCK_CMD_CALIBRATE = 0x92
  const val HMCLOCK_CMD_SET_FACE = 0x93
  const val HMCLOCK_CMD_NEXT_FACE = 0x94
  const val HMCLOCK_CMD_REFRESH = 0x95
  const val HMCLOCK_CMD_SLEEP = 0x96
  const val HMCLOCK_CMD_EVENT = 0x97
  const val HMCLOCK_CMD_NOTE_APPEND = 0x98
  const val HMCLOCK_CMD_NOTE_CLEAR = 0x99
  const val HMCLOCK_CMD_IMAGE = 0x9A
  const val HMCLOCK_CMD_IMAGE_COMMIT = 0x9B
  const val HMCLOCK_CMD_TIMER = 0x9C
  const val HMCLOCK_CMD_WORLD_TZ = 0x9D
  const val HMCLOCK_CMD_ANIM_CTRL = 0x9E
  const val HMCLOCK_CMD_ANIM_FRAME = 0x9F

  const val HMCLOCK_ANIM_START = 0x01
  const val HMCLOCK_ANIM_COMMIT = 0x02
  const val HMCLOCK_ANIM_KEYFRAME = 0x04
  const val HMCLOCK_ANIM_CLEAN = 0x08

  const val HMCLOCK_CMD_OTA_BEGIN = 0xA0
  const val HMCLOCK_CMD_OTA_PAGE_HEAD = 0xA2
  const val HMCLOCK_CMD_OTA_PAGE_TAIL = 0xA3
  const val HMCLOCK_CMD_OTA_END = 0xA4
  const val HMCLOCK_CMD_LED = 0xA8

  const val HMCLOCK_IMAGE_BLACK = 0x00
  const val HMCLOCK_IMAGE_RED = 0x01

  /** Physical framebuffer: 250 rows of 16 bytes for the 2.13" 250x122 panel; up to 4736 bytes for 2.9" 296x128. */
  const val HMCLOCK_FB_BYTES = 4_000
  const val HMCLOCK_FB_MAX_BYTES = 4_736
  const val HMCLOCK_FB_STRIDE = 16
  const val HMCLOCK_FB_ROWS = 250

  /** Data bytes per `0x9A` packet; keeps the whole write under the 160-byte cap. */
  const val HMCLOCK_IMAGE_CHUNK = 120
  const val HMCLOCK_EVENT_TEXT_MAX = 39
  const val HMCLOCK_NOTE_TEXT_MAX = 95

  /** OTA pages are 256 physical bytes: one `0xA2` head plus one `0xA3` tail. */
  const val HMCLOCK_OTA_PAGE = 256
  const val HMCLOCK_OTA_HEADER = 64
  const val HMCLOCK_OTA_PACKET = 136

  // ---------------------------------------------------------- VN transport

  private const val VN_MAGIC_0 = 0xEA
  private const val VN_MAGIC_1 = 0x56
  private const val VN_MAGIC_2 = 0x4E

  const val VN_OP_PROBE = 0
  const val VN_OP_READ = 1
  const val VN_OP_WRITE_BEGIN = 2
  const val VN_OP_WRITE_CHUNK = 3
  const val VN_OP_WRITE_COMMIT = 4
  const val VN_OP_RECOVER = 5
  const val VN_OP_WRITE_CONFIG = 6
  const val VN_OP_READ_FAST = 7
  const val VN_OP_VERIFY_RANGE = 8
  const val VN_OP_FONT_CRC = 9
  const val VN_OP_ACTIVATE = 10
  const val VN_OP_BLANK_CHECK = 11
  const val VN_OP_DATE_MARKS_WRITE = 12
  const val VN_OP_DATE_MARKS_READ = 13
  const val VN_OP_QUOTE_READ = 14
  const val VN_OP_QUOTE_COMMIT = 15
  const val VN_OP_ALBUM_INFO = 23

  const val VN_WRITE_MAGIC: Long = 0xC0DECAFEL

  const val DATE_MARKS_SIZE = 256
  const val TODO_CONFIG_SIZE = 512

  const val VN_STATUS_OK = 0
  private const val VN_REPLY_HEADER = 6

  // -------------------------------------------------------------- primitives

  private fun u16le(value: Int): ByteArray =
    byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())

  fun u32le(value: Long): ByteArray = byteArrayOf(
    (value and 0xFF).toByte(),
    ((value shr 8) and 0xFF).toByte(),
    ((value shr 16) and 0xFF).toByte(),
    ((value shr 24) and 0xFF).toByte(),
  )

  fun u32be(value: Long): ByteArray = byteArrayOf(
    ((value shr 24) and 0xFF).toByte(),
    ((value shr 16) and 0xFF).toByte(),
    ((value shr 8) and 0xFF).toByte(),
    (value and 0xFF).toByte(),
  )

  fun readU16le(data: ByteArray, offset: Int): Int =
    (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

  fun readU32le(data: ByteArray, offset: Int): Long =
    (data[offset].toLong() and 0xFF) or
      ((data[offset + 1].toLong() and 0xFF) shl 8) or
      ((data[offset + 2].toLong() and 0xFF) shl 16) or
      ((data[offset + 3].toLong() and 0xFF) shl 24)

  fun readI16le(data: ByteArray, offset: Int): Int {
    val raw = readU16le(data, offset)
    return if (raw >= 0x8000) raw - 0x10000 else raw
  }

  fun readI32le(data: ByteArray, offset: Int): Int {
    val raw = readU32le(data, offset)
    return raw.toInt()
  }

  private fun longToIntLe(value: Long): Int =
    ((value and 0xFF).toInt()) or
      (((value shr 8) and 0xFF).toInt() shl 8) or
      (((value shr 16) and 0xFF).toInt() shl 16) or
      (((value shr 24) and 0xFF).toInt() shl 24)

  /** Standard IEEE CRC-32, as used by VNTransport and Nordic Secure DFU. */
  fun crc32(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Long {
    var crc = 0xFFFFFFFFL
    val end = offset + length
    for (i in offset until end) {
      crc = crc xor (data[i].toLong() and 0xFF)
      for (bit in 0 until 8) {
        crc = if (crc and 1L != 0L) (crc shr 1) xor 0xEDB88320L else crc shr 1
      }
    }
    return (crc xor 0xFFFFFFFFL) and 0xFFFFFFFFL
  }

  // ------------------------------------------------------------------ nRF52

  fun nrf52Init(): ByteArray = byteArrayOf(NRF52_CMD_INIT.toByte())

  fun nrf52Refresh(): ByteArray = byteArrayOf(NRF52_CMD_REFRESH.toByte())

  fun nrf52EpdCommand(command: Int): ByteArray =
    byteArrayOf(NRF52_CMD_SEND_COMMAND.toByte(), (command and 0xFF).toByte())

  fun nrf52EpdCommand(commands: ByteArray): ByteArray =
    byteArrayOf(NRF52_CMD_SEND_COMMAND.toByte()) + commands

  fun nrf52EpdData(data: ByteArray): ByteArray =
    byteArrayOf(NRF52_CMD_SEND_DATA.toByte()) + data

  /**
   * `SET_TIME`: `[0x20, ts 4 bytes big endian, tzHours, mode]`.
   *
   * `mode` may be a real display mode, `mode | 0x40` to keep the explicit face,
   * or 0xFF (`DisplayModes.PRESERVE_FACE`) to leave the current face untouched.
   */
  fun nrf52SetTime(
    epochSeconds: Long,
    timezoneHours: Int,
    mode: Int,
  ): ByteArray = byteArrayOf(NRF52_CMD_SET_TIME.toByte()) +
    u32be(epochSeconds) +
    byteArrayOf((timezoneHours and 0xFF).toByte(), (mode and 0xFF).toByte())

  fun nrf52SetWeekStart(weekStart: WeekStart): ByteArray =
    byteArrayOf(NRF52_CMD_SET_WEEK_START.toByte(), weekStart.value.toByte())

  /** Firmware answers this with a config notification carrying the stored value. */
  fun nrf52QueryWeekStart(): ByteArray = byteArrayOf(NRF52_CMD_SET_WEEK_START.toByte())

  /**
   * One `WRITE_IMAGE` chunk. First chunk of a plane uses begin `0x00`, all
   * following chunks `0xF0`; the plane bit selects black (`0x0F`) or red.
   */
  fun nrf52WriteImageChunk(
    byteOffset: Int,
    blackPlane: Boolean,
    chunk: ByteArray,
  ): ByteArray {
    require(chunk.isNotEmpty()) { "Image chunk must not be empty" }
    require(chunk.size <= NRF52_DEFAULT_CHUNK + 116) { "Image chunk too large" }
    val begin = if (byteOffset == 0) NRF52_IMAGE_FLAG_FIRST else NRF52_IMAGE_FLAG_CONTINUE
    val plane = if (blackPlane) NRF52_IMAGE_PLANE_BLACK else NRF52_IMAGE_PLANE_RED
    return byteArrayOf(NRF52_CMD_WRITE_IMAGE.toByte(), (begin or plane).toByte()) + chunk
  }

  /** Same framing as [nrf52WriteImageChunk] but for the clock-image album. */
  fun nrf52WriteClockImageChunk(
    byteOffset: Int,
    blackPlane: Boolean,
    chunk: ByteArray,
  ): ByteArray {
    val begin = if (byteOffset == 0) NRF52_IMAGE_FLAG_FIRST else NRF52_IMAGE_FLAG_CONTINUE
    val plane = if (blackPlane) NRF52_IMAGE_PLANE_BLACK else NRF52_IMAGE_PLANE_RED
    return byteArrayOf(NRF52_CMD_WRITE_CLOCK_IMAGE.toByte(), (begin or plane).toByte()) + chunk
  }

  fun nrf52CommitClockImage(): ByteArray =
    byteArrayOf(NRF52_CMD_COMMIT_CLOCK_IMAGE.toByte())

  // --------------------------------------------------------- sleep schedule

  fun nrf52SleepQuery(): ByteArray =
    byteArrayOf(NRF52_CMD_SET_SLEEP_SCHEDULE.toByte(), 0xFF.toByte())

  fun nrf52SleepWrite(schedule: SleepSchedule): ByteArray {
    require(schedule.hasValidTimes()) { "Sleep schedule times are out of range" }
    return byteArrayOf(
      NRF52_CMD_SET_SLEEP_SCHEDULE.toByte(),
      if (schedule.enabled) 1 else 0,
      schedule.startHour.toByte(),
      schedule.startMinute.toByte(),
      schedule.endHour.toByte(),
      schedule.endMinute.toByte(),
    )
  }

  /**
   * Reply: `[0xFB, state, enabled, startHour, startMinute, endHour, endMinute]`
   * with an optional eighth `active` byte. State 0 = saved, 1 = still writing.
   */
  fun parseSleepScheduleReply(data: ByteArray): SleepSchedule? {
    if (data.size != 7 && data.size != 8) return null
    if ((data[0].toInt() and 0xFF) != NRF52_CMD_SET_SLEEP_SCHEDULE) return null
    val state = data[1].toInt() and 0xFF
    if (state > 2) return null
    if (data[2].toInt() and 0xFF > 1) return null
    if (data[3].toInt() and 0xFF >= 24 || data[4].toInt() and 0xFF >= 60) return null
    if (data[5].toInt() and 0xFF >= 24 || data[6].toInt() and 0xFF >= 60) return null
    return SleepSchedule(
      enabled = data[2].toInt() != 0,
      startHour = data[3].toInt(),
      startMinute = data[4].toInt(),
      endHour = data[5].toInt(),
      endMinute = data[6].toInt(),
      active = if (data.size == 8) data[7].toInt() != 0 else null,
    )
  }

  /** True when the reply is a *state* (not data) packet still being written. */
  fun isSleepScheduleBusy(data: ByteArray): Boolean =
    data.size >= 2 && (data[0].toInt() and 0xFF) == NRF52_CMD_SET_SLEEP_SCHEDULE &&
      (data[1].toInt() and 0xFF) == 1

  // -------------------------------------------------------------------- LED

  /**
   * `[0xE8, 0x4C, effect, ...]`. Non-custom effects append `seconds`, custom
   * effects append `seconds` followed by `[a, b, on, off(, c)]`.
   */
  fun nrf52Led(effect: LedEffect, seconds: Int = 0, pattern: LedPattern? = null): ByteArray {
    val payload = ArrayList<Byte>(8)
    payload += NRF52_CMD_LED.toByte()
    payload += 0x4C.toByte()
    payload += effect.code.toByte()
    if (effect != LedEffect.ALARM_SCHEDULE) {
      payload += (seconds and 0xFF).toByte()
    }
    pattern?.parameters()?.forEach { payload += it }
    return payload.toByteArray()
  }

  /** Alarm schedule write: `[0xE8, 0x4C, 8, minuteLo, minuteHi, once, 0, ...]`. */
  fun nrf52LedAlarm(alarm: LedAlarmSchedule): ByteArray =
    byteArrayOf(NRF52_CMD_LED.toByte(), 0x4C, LedEffect.ALARM_SCHEDULE.code.toByte()) +
      alarm.toPayload()

  fun parseLedStatus(data: ByteArray): LedStatus? {
    if (data.size < 3 || (data[0].toInt() and 0xFF) != NRF52_CMD_LED) return null
    if (data.size != 4) return null
    val state = data[1].toInt() and 0xFF
    val effect = data[2].toInt() and 0xFF
    val value = data[3].toInt() and 0xFF
    return LedStatus(state = state, effect = effect, value = value, features = if (effect == 0xFF) value else 0)
  }

  fun parseLedAlarm(data: ByteArray): LedAlarmSchedule? {
    if (data.size != 15 || (data[0].toInt() and 0xFF) != NRF52_CMD_LED) return null
    if ((data[2].toInt() and 0xFF) != 0xFC) return null
    val state = data[1].toInt() and 0xFF
    if (state != 0 && state != 5) return null
    return LedAlarmSchedule(
      minuteOfDay = readU16le(data, 3),
      onceDateDays = readU16le(data, 5),
      mode = data[7].toInt() and 0xFF,
      seconds = data[8].toInt() and 0xFF,
      colorA = data[9].toInt() and 0xFF,
      colorB = data[10].toInt() and 0xFF,
      colorC = data[11].toInt() and 0xFF,
      onTenths = data[12].toInt() and 0xFF,
      offTenths = data[13].toInt() and 0xFF,
    )
  }

  // -------------------------------------------------------------- countdown

  fun nrf52CountdownProbe(): ByteArray =
    byteArrayOf(NRF52_CMD_COUNTDOWN.toByte(), 0xFF.toByte())

  fun nrf52CountdownCaps(): ByteArray =
    byteArrayOf(NRF52_CMD_COUNTDOWN_CAPS.toByte(), 0xFF.toByte())

  fun nrf52CountdownStop(): ByteArray = byteArrayOf(NRF52_CMD_COUNTDOWN_STOP.toByte())

  /** Request + 4-byte big-endian unix time + one timezone byte. */
  fun nrf52Countdown(request: CountdownRequest, nowSeconds: Long, timezoneHours: Int): ByteArray =
    request.toBytes() + u32be(nowSeconds) + byteArrayOf((timezoneHours and 0xFF).toByte())

  /**
   * nRF52 config reply: `[0xD6, state, style, yearLo, yearHi, month, day, labelLen, label...]`.
   *
   * The length is always `8 + labelLen`; the label itself is echoed back.
   */
  fun parseCountdownStatus(data: ByteArray): CountdownStatus? {
    if (data.size < 8 || data.size > 24) return null
    if ((data[0].toInt() and 0xFF) != NRF52_CMD_COUNTDOWN) return null
    if ((data[1].toInt() and 0xFF) > 5) return null
    val labelLength = data[7].toInt() and 0xFF
    if (labelLength > 16) return null
    if ((data[2].toInt() and 0xFF) != 0) return null
    if (data.size != 8 + labelLength) return null
    val label = if (labelLength > 0) {
      String(data, 8, labelLength, Charsets.US_ASCII)
    } else {
      ""
    }
    return CountdownStatus(
      state = data[1].toInt() and 0xFF,
      year = readU16le(data, 3),
      month = data[5].toInt() and 0xFF,
      day = data[6].toInt() and 0xFF,
      label = label.trimEnd('\u0000'),
    )
  }

  /**
   * DA14585 config read-back. Unlike nRF52, this frame is always exactly ten
   * bytes: `[0xD6, state, 0, yearLo, yearHi, month, day, labelLen, running, started]`.
   * The label text is fetched separately with [da14585CountdownLabel] because
   * the metadata frame only carries its length.
   */
  fun parseDa14585CountdownStatus(data: ByteArray): CountdownStatus? {
    if (data.size != 10) return null
    if ((data[0].toInt() and 0xFF) != NRF52_CMD_COUNTDOWN) return null
    if ((data[1].toInt() and 0xFF) > 5) return null
    if ((data[2].toInt() and 0xFF) != 0) return null
    if ((data[7].toInt() and 0xFF) > 16) return null
    if ((data[8].toInt() and 0xFF) > 1 || (data[9].toInt() and 0xFF) > 1) return null
    return CountdownStatus(
      state = data[1].toInt() and 0xFF,
      year = readU16le(data, 3),
      month = data[5].toInt() and 0xFF,
      day = data[6].toInt() and 0xFF,
      label = "",
      running = data[8].toInt() != 0,
      started = data[9].toInt() != 0,
    )
  }

  fun parseCountdownCaps(data: ByteArray): CountdownCapabilities? {
    if (data.size != 3) return null
    if ((data[0].toInt() and 0xFF) != NRF52_CMD_COUNTDOWN_CAPS) return null
    if ((data[1].toInt() and 0xFF) != 0) return null
    val maxLabel = data[2].toInt() and 0xFF
    if (maxLabel !in 8..16) return null
    return CountdownCapabilities(maxLabelLength = maxLabel)
  }

  // --------------------------------------------------------------- DA14585

  /**
   * `0xDD` + unix (4B BE) + year (2B BE) + month + day + weekday (1..7).
   *
   * DA14585 keeps *local civil* seconds (unlike nRF52, which takes a UTC epoch
   * plus a separate zone byte), matching the reference client's countdown and
   * time-sync packets.
   */
  fun da14585SetTime(now: ZonedDateTime): ByteArray {
    // Firmware assumes UTC+8 and subtracts 1h; add 3600s like web client `unixNow += 3600`.
    val local = localEpochSeconds(now) + 3600L
    return byteArrayOf(DA14585_CMD_SET_TIME.toByte()) +
      u32be(local) +
      byteArrayOf(
        ((now.year shr 8) and 0xFF).toByte(),
        (now.year and 0xFF).toByte(),
        now.monthValue.toByte(),
        now.dayOfMonth.toByte(),
        now.dayOfWeek.value.toByte(),
      )
  }

  fun da14585Mode(mode: Int): ByteArray =
    byteArrayOf(DA14585_CMD_MODE.toByte(), (mode and 0xFF).toByte())

  fun da14585Commit(): ByteArray = byteArrayOf(DA14585_CMD_COMMIT.toByte())

  fun da14585SleepQuery(): ByteArray =
    byteArrayOf(NRF52_CMD_SET_SLEEP_SCHEDULE.toByte(), 0xFF.toByte())

  /** DA14585 only stores whole hours: `FB`, enabled, startHour, endHour. */
  fun da14585SleepWrite(enabled: Boolean, startHour: Int, endHour: Int): ByteArray {
    require(startHour in 0..23 && endHour in 0..23) { "Sleep hours must be 0..23" }
    return byteArrayOf(
      NRF52_CMD_SET_SLEEP_SCHEDULE.toByte(),
      if (enabled) 1 else 0,
      startHour.toByte(),
      endHour.toByte(),
    )
  }

  fun da14585SleepReply(data: ByteArray): SleepSchedule? =
    parseSleepScheduleReply(data)?.let {
      SleepSchedule(
        enabled = it.enabled,
        startHour = it.startHour,
        startMinute = 0,
        endHour = it.endHour,
        endMinute = 0,
        active = it.active,
      )
    }

  /**
   * DA14585 image block: `[cmd, plane, offsetHi, offsetLo, ...payload]`.
   * `offset` is the byte offset inside the selected plane.
   */
  fun da14585ImagePacket(
    blackPlane: Boolean,
    byteOffset: Int,
    chunk: ByteArray,
    alternateCommand: Boolean = false,
  ): ByteArray {
    require(byteOffset in 0..0xFFFF) { "Image offset out of range" }
    val command = if (alternateCommand) DA14585_CMD_IMAGE_ALT else DA14585_CMD_IMAGE
    val plane = if (blackPlane) DA14585_IMAGE_PLANE_BLACK else DA14585_IMAGE_PLANE_RED
    return byteArrayOf(
      command.toByte(),
      plane.toByte(),
      ((byteOffset shr 8) and 0xFF).toByte(),
      (byteOffset and 0xFF).toByte(),
    ) + chunk
  }

  fun da14585Refresh(): ByteArray = byteArrayOf(DA14585_CMD_REFRESH.toByte())

  fun da14585CountdownProbe(): ByteArray = nrf52CountdownCaps()

  fun da14585CountdownChunk(totalLength: Int, offset: Int, chunk: ByteArray): ByteArray {
    require(totalLength in 0..255 && offset in 0..255) { "DA14585 chunk index out of range" }
    return byteArrayOf(
      NRF52_CMD_COUNTDOWN.toByte(),
      0xF0.toByte(),
      totalLength.toByte(),
      offset.toByte(),
    ) + chunk
  }

  fun da14585CountdownCommit(): ByteArray =
    byteArrayOf(NRF52_CMD_COUNTDOWN.toByte(), 0xF1.toByte())

  fun da14585CountdownQuery(): ByteArray =
    byteArrayOf(NRF52_CMD_COUNTDOWN.toByte(), 0xFF.toByte())

  /**
   * Reads the stored label. The third byte is a cursor (always 0 in the
   * reference client); the reply is
   * `[0xD6, 0xFE, status, length, label...]`.
   */
  fun da14585CountdownLabel(offset: Int = 0): ByteArray =
    byteArrayOf(NRF52_CMD_COUNTDOWN.toByte(), 0xFE.toByte(), (offset and 0xFF).toByte())

  fun da14585CountdownStop(): ByteArray = byteArrayOf(NRF52_CMD_COUNTDOWN_STOP.toByte())

  /** Same config layout, but using *local civil* seconds and a zero zone byte. */
  fun da14585Countdown(
    request: CountdownRequest,
    localEpochSeconds: Long,
  ): ByteArray = request.toBytes() + u32be(localEpochSeconds) + byteArrayOf(0)

  // --------------------------------------------------------------- HMCLOCK

  /**
   * `0x91` — full clock sync in one 12-byte packet:
   * `[0x91, yearLo, yearHi, month(0-11), day(1-31), hour, minute, second,
   *   weekday(0=Sunday), lunarYear-2020, lunarMonth-1(|0x80), lunarDay]`.
   *
   * The firmware stores the month 0-based and the days 1-based on the wire, so
   * the packet converts only the month and keeps the civil day as-is.
   */
  fun hmClockSetTime(
    now: ZonedDateTime,
    lunar: LunarDate = LunarCalendar.fromGregorian(now.toLocalDate()),
  ): ByteArray {
    val lunarMonthIndex = lunar.month - 1
    val lunarMonth = if (lunar.leap) lunarMonthIndex or 0x80 else lunarMonthIndex
    // The firmware table covers 2020..2051; clamp instead of refusing to sync.
    val lunarYear = (lunar.year - 2020).coerceIn(0, 31)
    return byteArrayOf(
      HMCLOCK_CMD_SET_TIME.toByte(),
      (now.year and 0xFF).toByte(),
      ((now.year shr 8) and 0xFF).toByte(),
      (now.monthValue - 1).toByte(),
      now.dayOfMonth.toByte(),
      now.hour.toByte(),
      now.minute.toByte(),
      now.second.toByte(),
      (now.dayOfWeek.value % 7).toByte(),
      lunarYear.toByte(),
      lunarMonth.toByte(),
      lunar.day.coerceIn(1, 30).toByte(),
    )
  }

  /** `0x8F` — factory reset with `'R','T'` guard: erases flash NV/image & redraws Setup. */
  fun hmClockFactoryReset(): ByteArray =
    byteArrayOf(HMCLOCK_CMD_FACTORY_RESET.toByte(), 0x52, 0x54)

  /** `0x90` — flips the clock face between 24-hour and 12-hour display. */
  fun hmClockToggleFormat(): ByteArray = byteArrayOf(HMCLOCK_CMD_TOGGLE_FORMAT.toByte())

  /** `0x92` — clock drift correction, signed seconds little-endian plus a zero. */
  fun hmClockCalibration(diffSeconds: Int): ByteArray {
    require(diffSeconds in Short.MIN_VALUE..Short.MAX_VALUE) { "Calibration delta out of range" }
    return byteArrayOf(
      HMCLOCK_CMD_CALIBRATE.toByte(),
      (diffSeconds and 0xFF).toByte(),
      ((diffSeconds shr 8) and 0xFF).toByte(),
      0,
    )
  }

  /** `0x93` — select face 0..9 (matching firmware FACE_COUNT = 10). */
  fun hmClockSetFace(face: Int): ByteArray {
    require(face in 0 until HmClockFace.entries.size) {
      "HMCLOCK faces are 0..${HmClockFace.entries.lastIndex}"
    }
    return byteArrayOf(HMCLOCK_CMD_SET_FACE.toByte(), face.toByte())
  }

  /** `0x94` — advance to the next face. */
  fun hmClockNextFace(): ByteArray = byteArrayOf(HMCLOCK_CMD_NEXT_FACE.toByte())

  /** `0x95` — quick partial refresh of the current face. */
  fun hmClockQuickRefresh(): ByteArray = byteArrayOf(HMCLOCK_CMD_REFRESH.toByte())

  /**
   * `0x96` — quiet hours. The firmware disables the schedule when either byte is
   * `0xFF` or above 23, so "disabled" is sent as `[0x96, 0xFF, 0xFF]`.
   */
  fun hmClockSleep(enabled: Boolean, startHour: Int, endHour: Int): ByteArray {
    if (!enabled) return byteArrayOf(HMCLOCK_CMD_SLEEP.toByte(), 0xFF.toByte(), 0xFF.toByte())
    require(startHour in 0..23 && endHour in 0..23) { "Sleep hours must be 0..23" }
    return byteArrayOf(
      HMCLOCK_CMD_SLEEP.toByte(),
      startHour.toByte(),
      endHour.toByte(),
    )
  }

  /**
   * `0x97` — dated event shown by face 3:
   * `[0x97, yearLo, yearHi, month, day, utf8 title]`. The firmware caps the
   * title at `sizeof(ev_text)-1` (39 bytes) and forces face 3.
   */
  fun hmClockEvent(date: LocalDate, title: String): ByteArray {
    val text = title.trim().toByteArray(Charsets.UTF_8)
    require(text.size <= HMCLOCK_EVENT_TEXT_MAX) {
      "Event titles are limited to $HMCLOCK_EVENT_TEXT_MAX UTF-8 bytes"
    }
    return byteArrayOf(
      HMCLOCK_CMD_EVENT.toByte(),
      (date.year and 0xFF).toByte(),
      ((date.year shr 8) and 0xFF).toByte(),
      date.monthValue.toByte(),
      date.dayOfMonth.toByte(),
    ) + text
  }

  /** `0x98` — append UTF-8 text to the 96-byte note (face 3 only). */
  fun hmClockNoteAppend(text: String): ByteArray = byteArrayOf(HMCLOCK_CMD_NOTE_APPEND.toByte()) +
    text.toByteArray(Charsets.UTF_8)

  /** `0x99` — clear the stored note. */
  fun hmClockNoteClear(): ByteArray = byteArrayOf(HMCLOCK_CMD_NOTE_CLEAR.toByte())

  /**
   * `0x9A` — one framebuffer chunk:
   * `[0x9A, plane(0=BW,1=RED), offsetLo, offsetHi, data]`.
   */
  fun hmClockImageChunk(red: Boolean, offset: Int, data: ByteArray): ByteArray {
    require(data.isNotEmpty()) { "Image chunk must not be empty" }
    require(offset in 0..0xFFFF) { "Image offset out of range" }
    require(offset + data.size <= HMCLOCK_FB_MAX_BYTES) { "Image chunk exceeds the framebuffer" }
    val plane = if (red) HMCLOCK_IMAGE_RED else HMCLOCK_IMAGE_BLACK
    return byteArrayOf(
      HMCLOCK_CMD_IMAGE.toByte(),
      plane.toByte(),
      (offset and 0xFF).toByte(),
      ((offset shr 8) and 0xFF).toByte(),
    ) + data
  }

  /** `0x9B` — persist the framebuffer and switch to face 2. */
  fun hmClockImageCommit(): ByteArray = byteArrayOf(HMCLOCK_CMD_IMAGE_COMMIT.toByte())

  /** `0x9C` — timer control: 0=stop, 1=start(minutes LE), 2=pause/resume. */
  fun hmClockTimerStart(minutes: Int): ByteArray {
    val clamped = minutes.coerceIn(1, 999)
    return byteArrayOf(
      HMCLOCK_CMD_TIMER.toByte(),
      1,
      (clamped and 0xFF).toByte(),
      ((clamped shr 8) and 0xFF).toByte(),
    )
  }

  fun hmClockTimerPause(): ByteArray = byteArrayOf(HMCLOCK_CMD_TIMER.toByte(), 2)

  fun hmClockTimerStop(): ByteArray = byteArrayOf(HMCLOCK_CMD_TIMER.toByte(), 0)

  /** Truncates [text] cleanly on Unicode character boundaries so UTF-8 size <= [maxBytes]. */
  fun truncateUtf8(text: String, maxBytes: Int): String {
    if (maxBytes <= 0 || text.isEmpty()) return ""
    val sb = StringBuilder()
    var used = 0
    var i = 0
    while (i < text.length) {
      val cp = text.codePointAt(i)
      val charCount = Character.charCount(cp)
      val chunk = text.substring(i, i + charCount)
      val byteLen = chunk.toByteArray(Charsets.UTF_8).size
      if (used + byteLen > maxBytes) break
      sb.append(chunk)
      used += byteLen
      i += charCount
    }
    return sb.toString()
  }

  /** `0x9D` — set 2nd timezone offset in minutes (i16 LE) and optional label. */
  fun hmClockWorldTimezone(offsetMinutes: Int, label: String): ByteArray {
    val clamped = offsetMinutes.coerceIn(-840, 840)
    val safeLabel = truncateUtf8(label.trim(), 11)
    val labelBytes = safeLabel.toByteArray(Charsets.UTF_8)
    return byteArrayOf(
      HMCLOCK_CMD_WORLD_TZ.toByte(),
      (clamped and 0xFF).toByte(),
      ((clamped shr 8) and 0xFF).toByte(),
    ) + labelBytes
  }

  /** `0x9E` — start (1) or stop (0) live E-Ink animation streaming mode. */
  fun hmClockAnimControl(start: Boolean): ByteArray =
    byteArrayOf(HMCLOCK_CMD_ANIM_CTRL.toByte(), if (start) 1 else 0)

  /** `0x9F` — one chunk of a PackBits-RLE encoded animation frame. */
  fun hmClockAnimFrameChunk(flags: Int, data: ByteArray): ByteArray =
    byteArrayOf(HMCLOCK_CMD_ANIM_FRAME.toByte(), (flags and 0xFF).toByte()) + data

  /** PackBits RLE encoder matching firmware `anim_decode_rle`. */
  fun packBitsEncode(data: ByteArray): ByteArray {
    if (data.isEmpty()) return ByteArray(0)
    val out = ArrayList<Byte>(data.size)
    val n = data.size
    var i = 0
    while (i < n) {
      val b = data[i]
      var run = 1
      while (i + run < n && run < 129 && data[i + run] == b) {
        run++
      }
      if (run >= 2) {
        out.add((0x80 or (run - 2)).toByte())
        out.add(b)
        i += run
      } else {
        val litStart = i
        var litLen = 0
        while (i + litLen < n && litLen < 128) {
          if (i + litLen + 2 < n &&
            data[i + litLen] == data[i + litLen + 1] &&
            data[i + litLen] == data[i + litLen + 2]
          ) {
            break
          }
          litLen++
        }
        if (litLen == 0) litLen = 1
        out.add((litLen - 1).toByte())
        for (k in 0 until litLen) out.add(data[litStart + k])
        i += litLen
      }
    }
    return out.toByteArray()
  }

  // ----------------------------------------------------------- HMCLOCK OTA

  /**
   * Parses the 13-byte (or 18-byte with panel geometry) `0xFF01` read-back:
   * year LE16, month 0-based, day, hour, minute, second, calMinute int32,
   * fixup int16, and optional `[13..17]` ui_w LE16, ui_h LE16, scr_mode u8.
   */
  fun parseHmClockStatus(data: ByteArray): HmClockStatus? {
    if (data.size < 13) return null
    val year = readU16le(data, 0)
    if (year !in 2000..2099) return null
    val month = data[2].toInt() and 0xFF
    val day = data[3].toInt() and 0xFF
    val hour = data[4].toInt() and 0xFF
    val minute = data[5].toInt() and 0xFF
    val second = data[6].toInt() and 0xFF
    if (month > 11 || day !in 1..31 || hour > 23 || minute > 59 || second > 59) return null
    val hasPanel = data.size >= 18
    return HmClockStatus(
      year = year,
      month = month + 1,
      day = day,
      hour = hour,
      minute = minute,
      second = second,
      calMinute = readI32le(data, 7),
      fixup = readI16le(data, 11),
      uiWidth = if (hasPanel) readU16le(data, 13) else null,
      uiHeight = if (hasPanel) readU16le(data, 15) else null,
      scrMode = if (hasPanel) (data[17].toInt() and 0xFF) else null,
      clockFace = if (data.size >= 19) (data[18].toInt() and 0xFF) else null,
      temperatureC = if (data.size >= 20) data[19].toInt() else null,
      timerRemainingMin = if (data.size >= 22) readU16le(data, 20) else null,
      timerState = if (data.size >= 23) (data[22].toInt() and 0xFF) else null,
      tz2OffsetMin = if (data.size >= 25) readI16le(data, 23) else null,
      firmwareBuild = if (data.size >= 27) readU16le(data, 25).takeIf { it > 0 } else null,
    )
  }

  /** `0xFF02` carries the battery voltage as little-endian millivolts. */
  fun parseHmClockAdc(data: ByteArray): Int? {
    if (data.size < 2) return null
    val millivolts = readU16le(data, 0)
    return millivolts.takeIf { it in 500..10_000 }
  }

  /** True when the blob already starts with the DA14585 image magic. */
  fun isHmClockImage(data: ByteArray): Boolean =
    data.size >= HMCLOCK_OTA_HEADER &&
      (data[0].toInt() and 0xFF) == 0x70 &&
      (data[1].toInt() and 0xFF) == 0x51 &&
      (data[2].toInt() and 0xFF) == 0xAA

  private val HMCLOCK_VERSION_MARKER = byteArrayOf(
    0x79, 0x13, 0xA5.toByte(), 0xF9.toByte(), 0x86.toByte(), 0xEC.toByte(), 0x5A, 0x06,
  )

  /** Finds the `EPD_VERSION` marker used by the reference web client. */
  fun hmClockVersionOffset(data: ByteArray): Int {
    val limit = data.size - HMCLOCK_VERSION_MARKER.size
    for (offset in 0..limit) {
      var match = true
      for (i in HMCLOCK_VERSION_MARKER.indices) {
        if (data[offset + i] != HMCLOCK_VERSION_MARKER[i]) {
          match = false
          break
        }
      }
      if (match) return offset
    }
    return -1
  }

  /** Firmware version stored right after the marker, or null when absent. */
  fun hmClockFirmwareVersion(data: ByteArray): Int? {
    val at = hmClockVersionOffset(data)
    if (at < 0 || at + 10 > data.size) return null
    return readU16le(data, at + 8)
  }

  /** Chip architecture detected for an HMCLOCK firmware binary/image. */
  enum class HmClockArch(val label: String) {
    DA14585("DA14585"),
    NRF52811("nRF52811"),
    UNKNOWN("Không rõ"),
  }

  private val DA14585_BUILD_TO_TAG = mapOf(
    8 to "v1.0.0",
    9 to "v1.1.0",
    10 to "v1.2.0",
    11 to "v1.2.1",
    12 to "v1.2.2",
    14 to "v1.2.3",
    15 to "v1.2.4",
    16 to "v1.2.5",
    17 to "v1.2.6",
    18 to "v1.2.7",
    19 to "v1.2.8",
    20 to "v1.2.9",
    21 to "v1.2.10",
  )

  private val NRF52811_BUILD_TO_TAG = mapOf(
    18 to "v1.0.0",
    19 to "v1.0.1",
    20 to "v1.0.2",
    21 to "v1.0.3",
    22 to "v1.0.4",
    23 to "v1.0.5",
    24 to "v1.0.6",
    25 to "v1.0.7",
    26 to "v1.0.8",
    27 to "v1.0.9",
    28 to "v1.0.10",
    29 to "v1.0.11",
  )

  /** Maps a numeric low-16-bit `EPD_VERSION` build code to a known release tag, if any. */
  fun hmClockTagForBuild(build: Int?, isNrf52811: Boolean = false): String? =
    build?.let { if (isNrf52811) NRF52811_BUILD_TO_TAG[it] else DA14585_BUILD_TO_TAG[it] }

  /** Maps a GitHub release tag (e.g. `v1.2.10` or `v1.0.11`) back to its numeric build code, if known. */
  fun hmClockBuildForTag(tag: String?, isNrf52811: Boolean = false): Int? {
    val normalized = tag?.trim()?.lowercase()?.removePrefix("v")?.takeIf { it.isNotBlank() } ?: return null
    val map = if (isNrf52811) NRF52811_BUILD_TO_TAG else DA14585_BUILD_TO_TAG
    return map.entries.firstOrNull { (_, knownTag) ->
      knownTag.removePrefix("v") == normalized
    }?.key
  }

  /** Human-readable HMCLOCK firmware version label, e.g. `v1.2.10 (build #21)` or `v1.0.11 (build #29)`. */
  fun formatHmClockBuild(build: Int?, isNrf52811: Boolean = false): String? = when {
    build == null || build <= 0 -> null
    else -> {
      val tag = hmClockTagForBuild(build, isNrf52811)
      if (tag != null) "$tag (build #$build)" else "build #$build"
    }
  }

  /**
   * Detects whether an HMCLOCK `.img` or raw `.bin` targets DA14585 or nRF52811
   * by inspecting the Cortex-M vector table and embedded version markers.
   */
  fun detectHmClockArch(data: ByteArray): HmClockArch {
    val payload = if (isHmClockImage(data) && data.size > HMCLOCK_OTA_HEADER) {
      data.copyOfRange(HMCLOCK_OTA_HEADER, data.size)
    } else {
      data
    }
    if (payload.size >= 8) {
      val initialSp = readU32le(payload, 0)
      val resetHandler = readU32le(payload, 4)
      // nRF52811: 24 KB SRAM at 0x20000000..0x20006000, S112 app flash starts at 0x00019000.
      val nrfSp = (initialSp and 0x3L) == 0L && initialSp in 0x20000400L..0x20006000L
      val nrfReset = (resetHandler and 0x1L) == 1L && resetHandler in 0x00019001L..0x0002FFFFL
      if (nrfSp && nrfReset) return HmClockArch.NRF52811

      // DA14585: SysRAM at 0x07FC0000..0x07FD8000, Reset_Handler in SysRAM (Thumb).
      val daSp = (initialSp and 0x3L) == 0L && initialSp in 0x07FC0400L..0x07FE0000L
      val daReset = (resetHandler and 0x1L) == 1L && resetHandler in 0x07FC0001L..0x07FE0000L
      if (daSp && daReset) return HmClockArch.DA14585
    }
    if (hmClockVersionOffset(payload) >= 0) return HmClockArch.DA14585
    return HmClockArch.UNKNOWN
  }

  /** Extracts the low 16-bit `EPD_VERSION` build code from BLE advertising manufacturer keys. */
  fun extractHmClockScanBuild(manufacturerIds: List<Int>): Int? =
    manufacturerIds.firstOrNull { it in 1..0xFFFE }

  /**
   * Resolves the 16-bit `EPD_VERSION` build code from either a wrapped `hmclock.img`
   * header (`[12..27]` version tag or `[28..31]` `0xA50Fxxxx` word) or the embedded binary marker.
   */
  fun hmClockPackageBuild(data: ByteArray, isNrf52811: Boolean? = null): Int? {
    val resolvedNrf = isNrf52811 ?: (detectHmClockArch(data) == HmClockArch.NRF52811)
    if (isHmClockImage(data)) {
      val hdrVer = readU32le(data, 28)
      if ((hdrVer ushr 16) == 0xA50FL) {
        val low = (hdrVer and 0xFFFFL).toInt()
        if (low > 0) return low
      }
      val payload = data.copyOfRange(HMCLOCK_OTA_HEADER, data.size)
      hmClockFirmwareVersion(payload)?.takeIf { it > 0 }?.let { return it }
      val verBytes = data.copyOfRange(12, 28)
      val zeroIdx = verBytes.indexOf(0.toByte()).let { if (it >= 0) it else verBytes.size }
      val tagStr = String(verBytes, 0, zeroIdx, Charsets.US_ASCII)
      hmClockBuildForTag(tagStr, resolvedNrf)?.let { return it }
    }
    return hmClockFirmwareVersion(data)?.takeIf { it > 0 }
  }

  /**
   * Builds the 64-byte image header followed by the raw firmware, mirroring the
   * reference web client: magic 0, size 4, CRC32 8, build version 28, 0 at 32.
   */
  fun buildHmClockImage(firmware: ByteArray, version: Int? = hmClockFirmwareVersion(firmware)): ByteArray {
    require(firmware.isNotEmpty()) { "Firmware image is empty" }
    val header = ByteArray(HMCLOCK_OTA_HEADER) { 0xFF.toByte() }
    header[0] = 0x70
    header[1] = 0x51
    header[2] = 0xAA.toByte()
    header[3] = 0x00
    u32le(firmware.size.toLong()).copyInto(header, 4)
    u32le(crc32(firmware)).copyInto(header, 8)
    u32le(0xA50F0000L + (version ?: 0).toLong()).copyInto(header, 28)
    header[32] = 0x00
    return header + firmware
  }

  /** `0xA0` — begins the OTA and erases the inactive image. */
  fun hmClockOtaBegin(firmwareSize: Int): ByteArray {
    require(firmwareSize in 1..0xFFFF) { "HMCLOCK firmware size must fit 16 bits" }
    val packet = ByteArray(HMCLOCK_OTA_PACKET) { 0xFF.toByte() }
    packet[0] = HMCLOCK_CMD_OTA_BEGIN.toByte()
    packet[1] = 0
    packet[2] = (firmwareSize and 0xFF).toByte()
    packet[3] = ((firmwareSize shr 8) and 0xFF).toByte()
    return packet
  }

  /** `0xA2` — first half of a 256-byte flash page. */
  fun hmClockOtaPageHead(page: ByteArray): ByteArray {
    require(page.size == HMCLOCK_OTA_PAGE) { "OTA pages are 256 bytes" }
    val packet = ByteArray(HMCLOCK_OTA_PACKET) { 0xFF.toByte() }
    packet[0] = HMCLOCK_CMD_OTA_PAGE_HEAD.toByte()
    page.copyInto(packet, 8, 0, 128)
    return packet
  }

  /** `0xA3` — second half of the page; the firmware commits it to flash. */
  fun hmClockOtaPageTail(page: ByteArray): ByteArray {
    require(page.size == HMCLOCK_OTA_PAGE) { "OTA pages are 256 bytes" }
    val packet = ByteArray(HMCLOCK_OTA_PACKET) { 0xFF.toByte() }
    packet[0] = HMCLOCK_CMD_OTA_PAGE_TAIL.toByte()
    page.copyInto(packet, 8, 128, 256)
    return packet
  }

  /** `0xA4` — finishes the transfer so the device restarts into the new image. */
  fun hmClockOtaEnd(): ByteArray {
    val packet = ByteArray(HMCLOCK_OTA_PACKET)
    packet[0] = HMCLOCK_CMD_OTA_END.toByte()
    return packet
  }

  /**
   * `0xA8` — controls the RGB LED on nRF52811 tags:
   * mask (bit0=R, bit1=G, bit2=B), mode (0=off, 1=solid, 2=blink, 3=police, 4=SOS),
   * onTenths/offTenths (×100ms), durationSec (0=infinite, 1..255s auto-off).
   */
  fun hmClockLed(
    mask: Int,
    mode: Int,
    onTenths: Int = 3,
    offTenths: Int = 3,
    durationSec: Int = 0,
  ): ByteArray = byteArrayOf(
    HMCLOCK_CMD_LED.toByte(),
    (mask and 0x07).toByte(),
    mode.coerceIn(0, 4).toByte(),
    onTenths.coerceIn(1, 50).toByte(),
    offTenths.coerceIn(0, 50).toByte(),
    durationSec.coerceIn(0, 255).toByte(),
  )

  // ----------------------------------------------------------- VN transport

  fun vnFrame(op: Int, sequence: Int, body: ByteArray = ByteArray(0)): ByteArray =
    byteArrayOf(
      VN_MAGIC_0.toByte(),
      VN_MAGIC_1.toByte(),
      VN_MAGIC_2.toByte(),
      (op and 0xFF).toByte(),
      (sequence and 0xFF).toByte(),
    ) + body

  fun isVnFrame(data: ByteArray): Boolean =
    data.size >= VN_REPLY_HEADER &&
      (data[0].toInt() and 0xFF) == VN_MAGIC_0 &&
      (data[1].toInt() and 0xFF) == VN_MAGIC_1 &&
      (data[2].toInt() and 0xFF) == VN_MAGIC_2

  /** Reply body starts after `[magic x3, op, seq, status]`. */
  fun vnBody(data: ByteArray): ByteArray =
    if (data.size <= VN_REPLY_HEADER) ByteArray(0) else data.copyOfRange(VN_REPLY_HEADER, data.size)

  fun vnStatus(data: ByteArray): Int? =
    if (isVnFrame(data)) data[5].toInt() and 0xFF else null

  fun vnWriteBeginBody(byteCount: Int, crc: Long): ByteArray =
    u32le(VN_WRITE_MAGIC.toLong()) + u16le(byteCount) + u32le(crc)

  fun vnWriteConfigBody(crc: Long): ByteArray =
    u32le(VN_WRITE_MAGIC.toLong()) + u32le(crc)

  fun vnDateMarksWriteBody(crc: Long): ByteArray =
    u32le(VN_WRITE_MAGIC.toLong()) + u32le(crc)

  fun vnWriteChunkBody(offset: Int, chunk: ByteArray): ByteArray =
    byteArrayOf((offset and 0xFF).toByte(), ((offset shr 8) and 0xFF).toByte()) + chunk

  fun vnCommitBody(deferRedraw: Boolean = false): ByteArray =
    if (deferRedraw) byteArrayOf(1) else ByteArray(0)

  fun parseVnStatus(reply: ByteArray): VnStatus? {
    if (!isVnFrame(reply) || reply.size < 14) return null
    val version = reply[6].toInt() and 0xFF
    if (version !in 1..8) return null
    return VnStatus(
      protocolVersion = version,
      installed = reply[7].toInt() != 0,
      pendingWrite = reply[8].toInt() != 0,
      chunkSize = reply[9].toInt() and 0xFF,
      baseAddress = readU32le(reply, 10),
    )
  }

  // ------------------------------------------------------------ date marks

  private const val DMK_MAGIC_0 = 68
  private const val DMK_MAGIC_1 = 77
  private const val DMK_MAGIC_2 = 75
  private const val DMK_MAGIC_3 = 49
  private const val DMK_VERSION = 1
  private const val DMK_ROW_START = 8
  private const val DMK_ROW_SIZE = 80
  private const val DMK_TEXT_MAX = 71

  /**
   * Builds the 256-byte `DMK1` block: header `[D,M,K,1,version,rowCount]`,
   * then up to three 80-byte rows sorted by date.
   */
  fun encodeDateMarks(marks: List<DateMark>): ByteArray {
    require(marks.size <= DateMark.MAX_ROWS) { "At most ${DateMark.MAX_ROWS} date marks fit" }
    val sorted = marks.sortedBy { it.date }
    for (i in 1 until sorted.size) {
      require(sorted[i].date != sorted[i - 1].date) { "Two date marks share the same date" }
    }
    val block = ByteArray(DATE_MARKS_SIZE)
    block[0] = DMK_MAGIC_0.toByte()
    block[1] = DMK_MAGIC_1.toByte()
    block[2] = DMK_MAGIC_2.toByte()
    block[3] = DMK_MAGIC_3.toByte()
    block[4] = DMK_VERSION.toByte()
    block[5] = sorted.size.toByte()
    sorted.forEachIndexed { index, mark ->
      val at = DMK_ROW_START + index * DMK_ROW_SIZE
      block[at] = (mark.year and 0xFF).toByte()
      block[at + 1] = ((mark.year shr 8) and 0xFF).toByte()
      block[at + 2] = mark.month.toByte()
      block[at + 3] = mark.day.toByte()
      val text = mark.text.toByteArray(Charsets.UTF_8)
      require(text.size <= DMK_TEXT_MAX) { "Date mark text is too long" }
      block[at + 4] = text.size.toByte()
      text.copyInto(block, at + 8)
    }
    return block
  }

  fun isDateMarkBlock(block: ByteArray): Boolean =
    block.size == DATE_MARKS_SIZE &&
      (block[0].toInt() and 0xFF) == DMK_MAGIC_0 &&
      (block[1].toInt() and 0xFF) == DMK_MAGIC_1 &&
      (block[2].toInt() and 0xFF) == DMK_MAGIC_2 &&
      (block[3].toInt() and 0xFF) == DMK_MAGIC_3 &&
      (block[4].toInt() and 0xFF) == DMK_VERSION &&
      (block[5].toInt() and 0xFF) <= DateMark.MAX_ROWS

  fun decodeDateMarks(block: ByteArray): List<DateMark> {
    require(isDateMarkBlock(block)) { "Not a DMK1 date-mark block" }
    val count = block[5].toInt() and 0xFF
    return (0 until count).mapNotNull { index ->
      val at = DMK_ROW_START + index * DMK_ROW_SIZE
      val year = readU16le(block, at)
      val month = block[at + 2].toInt() and 0xFF
      val day = block[at + 3].toInt() and 0xFF
      val length = block[at + 4].toInt() and 0xFF
      if (year !in 2000..2099 || month !in 1..12 || day !in 1..31) return@mapNotNull null
      if (length > DMK_TEXT_MAX || at + 8 + length > block.size) return@mapNotNull null
      DateMark(
        year = year,
        month = month,
        day = day,
        text = String(block, at + 8, length, Charsets.UTF_8),
      )
    }
  }

  // ------------------------------------------------------------ todo config

  /**
   * 512-byte task configuration.
   *
   * Legacy mode (4 rows, 100-byte slots): byte 0 = 1, rows start at 80 with
   * `flags, textLength, text[<=96]`. Full mode (8 rows): byte 0 = 2, per-row
   * `flags, textLength, start u32, due u32, text[<=64]`, with `max/lead/keep`
   * at bytes 77..79.
   */
  fun encodeTodoConfig(config: TodoConfig): ByteArray {
    val full = config.isFullMode
    val maxRows = if (full) 8 else 4
    require(config.rows.size <= maxRows) { "Too many todo rows for the selected mode" }
    val block = ByteArray(TODO_CONFIG_SIZE)
    block[0] = (if (full) 2 else 1).toByte()
    block[1] = (if (config.enabled) 1 else 0).toByte()
    block[2] = config.rows.size.toByte()
    val title = config.title.toByteArray(Charsets.UTF_8)
    require(title.size <= 72) { "Todo title is too long" }
    block[3] = title.size.toByte()
    title.copyInto(block, 4)
    if (full) {
      block[77] = config.showCount.coerceIn(1, 8).toByte()
      block[78] = config.leadMinutes.coerceIn(0, 255).toByte()
      block[79] = config.keepDoneMinutes.coerceIn(0, 255).toByte()
    }
    var at = 80
    for (row in config.rows) {
      val text = row.text.trim().toByteArray(Charsets.UTF_8)
      require(text.isNotEmpty()) { "Todo text must not be empty" }
      require(text.none { it == 0.toByte() }) { "Todo text must not contain NUL" }
      val maxText = if (full) 64 else 96
      require(text.size <= maxText) { "Todo text is too long" }
      var flags = (if (row.done) 1 else 0) or (if (row.red) 2 else 0)
      if (full && row.alwaysVisible) flags = flags or 4
      val head = if (full) 10 else 2
      require(at + head + text.size < 480) { "Todo list is full" }
      block[at] = flags.toByte()
      block[at + 1] = text.size.toByte()
      if (full) {
        val start = row.start?.let { it.toEpochDay() * 86400 } ?: 0L
        val due = row.due?.let { it.toEpochDay() * 86400 } ?: 0L
        u32le(start).copyInto(block, at + 2)
        u32le(due).copyInto(block, at + 6)
        if (!row.alwaysVisible) {
          require(row.start != null && row.due != null) { "Scheduled todos need start and due dates" }
          require(due >= start) { "Due date must not be before the start date" }
        }
      }
      text.copyInto(block, at + head)
      at += if (full) head + text.size + 1 else 100
    }
    return block
  }

  fun decodeTodoConfig(block: ByteArray): TodoConfig {
    require(block.size >= TODO_CONFIG_SIZE) { "Todo config must be 512 bytes" }
    val mode = block[0].toInt() and 0xFF
    require(mode == 1 || mode == 2) { "Unknown todo config mode $mode" }
    val full = mode == 2
    val count = block[2].toInt() and 0xFF
    require(count <= if (full) 8 else 4) { "Too many todo rows" }
    val titleLength = block[3].toInt() and 0xFF
    val title = String(block, 4, titleLength.coerceAtMost(block.size - 4), Charsets.UTF_8)
    var at = 80
    val rows = ArrayList<TodoRow>(count)
    repeat(count) {
      val head = if (full) 10 else 2
      val flags = block[at].toInt() and 0xFF
      val length = block[at + 1].toInt() and 0xFF
      require(length <= if (full) 64 else 96) { "Invalid todo row length" }
      require(at + head + length <= 480) { "Todo row out of bounds" }
      val text = String(block, at + head, length, Charsets.UTF_8)
      val row = if (full) {
        val start = readU32le(block, at + 2)
        val due = readU32le(block, at + 6)
        TodoRow(
          text = text,
          done = flags and 1 != 0,
          red = flags and 2 != 0,
          alwaysVisible = flags and 4 != 0,
          start = if (start > 0) LocalDate.ofEpochDay(start / 86400) else null,
          due = if (due > 0) LocalDate.ofEpochDay(due / 86400) else null,
        )
      } else {
        TodoRow(
          text = text,
          done = flags and 1 != 0,
          red = flags and 2 != 0,
          alwaysVisible = true,
        )
      }
      rows += row
      at += if (full) head + length + 1 else 100
    }
    return TodoConfig(
      enabled = block[1].toInt() != 0,
      title = title,
      rows = rows,
      showCount = if (full) block[77].toInt() and 0xFF else 4,
      leadMinutes = if (full) block[78].toInt() and 0xFF else 0,
      keepDoneMinutes = if (full) block[79].toInt() and 0xFF else 0,
    )
  }

  // ------------------------------------------------------------- telemetry

  /**
   * nRF52 configuration notification. Model id sits at index 7, display mode
   * at 11, week start at 12 and the 2.13"/2.9" profile at 13.
   */
  data class ConfigNotification(
    val modelId: Int,
    val displayMode: Int?,
    val weekStart: WeekStart?,
    val panelProfile: Int?,
  )

  fun parseConfigNotification(data: ByteArray): ConfigNotification? {
    if (data.size < 8 || data.size > 64) return null
    val first = data[0].toInt() and 0xFF
    if (first in intArrayOf(0xEA, 0xE8, 0xD6, 0xD7, 0xD8, 0xFB, 0x21, 0xA0)) return null
    val model = data[7].toInt() and 0xFF
    if (model !in intArrayOf(1, 2, 3, 4, 5, 7)) return null
    val panelProfile = if (model == 2 && data.size > 13) {
      val value = data[13].toInt() and 0xFF
      if (value == 0x21 || value == 0x29) value else null
    } else {
      null
    }
    return ConfigNotification(
      modelId = model,
      displayMode = if (data.size > 11) data[11].toInt() and 0xFF else null,
      weekStart = if (data.size > 12) WeekStart.from(data[12].toInt()) else null,
      panelProfile = panelProfile,
    )
  }

  /** Parses ASCII `v=<millivolts>` telemetry; returns null for other packets. */
  fun parseBatteryNotification(data: ByteArray): Int? {
    if (data.size !in 5..12) return null
    val text = String(data, Charsets.US_ASCII).trim()
    val match = Regex("^v=(\\d{3,5})$").matchEntire(text) ?: return null
    val millivolts = match.groupValues[1].toIntOrNull() ?: return null
    return millivolts.takeIf { it in 500..10000 }
  }

  /** Parses the ASCII `mtu=<value>` notification some firmware sends. */
  fun parseMtuNotification(data: ByteArray): Int? {
    val text = String(data, Charsets.US_ASCII).trim()
    val match = Regex("^mtu=(\\d{1,4})$").matchEntire(text) ?: return null
    return match.groupValues[1].toIntOrNull()?.takeIf { it in 23..517 }
  }

  fun parseWeekStartNotification(data: ByteArray): WeekStart? {
    if (data.size != 3) return null
    if ((data[0].toInt() and 0xFF) != NRF52_CMD_SET_WEEK_START) return null
    val state = data[1].toInt() and 0xFF
    val weekStart = data[2].toInt() and 0xFF
    if (state != 0 || weekStart > 1) return null
    return WeekStart.from(weekStart)
  }

  /** Mode byte for a date-mark face, matching the panel profile. */
  fun dateMarksDisplayMode(panel: PanelSize?): Int =
    if (panel == PanelSize.P296x128) 12 else 11

  /**
   * Identifies a clock family from either its advertised local name or advertised
   * GATT service UUIDs so OEMs/phones that cache or omit scan names still match.
   */
  fun identifyAdvertisedClock(
    name: String?,
    serviceUuids: Collection<UUID> = emptyList(),
  ): ProtocolType = when {
    serviceUuids.contains(NRF52_SERVICE) -> ProtocolType.NRF52
    serviceUuids.contains(HMCLOCK_SERVICE) -> ProtocolType.HMCLOCK
    serviceUuids.contains(DA14585_RXTX_SERVICE) ||
      serviceUuids.contains(DA14585_LEGACY_EPD_SERVICE) -> ProtocolType.DA14585
    name == null -> ProtocolType.UNKNOWN
    name.startsWith(NRF52_NAME_PREFIX, ignoreCase = true) -> ProtocolType.NRF52
    name.startsWith(DA14585_NAME_PREFIX, ignoreCase = true) -> ProtocolType.DA14585
    else -> ProtocolType.UNKNOWN
  }

  // -------------------------------------------------------------- utilities

  /**
   * Whole-hour timezone byte used by nRF52 packets. The firmware only accepts
   * hour granularity, so half-hour zones are rounded like the reference client.
   */
  fun timezoneHours(zone: ZoneId, now: ZonedDateTime = ZonedDateTime.now(zone)): Int =
    Math.round(now.offset.totalSeconds / 3600.0).toInt()

  /** Local civil epoch seconds used by DA14585 countdown packets. */
  fun localEpochSeconds(now: ZonedDateTime = ZonedDateTime.now()): Long =
    now.toEpochSecond() + now.offset.totalSeconds

  fun yearFromEpochDay(epochDay: Long): Int = LocalDate.ofEpochDay(epochDay).year

  fun dayOfWeekValue(day: DayOfWeek): Int = day.value

  /** Converts a little-endian u32 read as `Int` back into an unsigned Long. */
  fun unsigned(value: Int): Long = value.toLong() and 0xFFFFFFFFL

  fun intFromLe(value: Long): Int = longToIntLe(value)
}

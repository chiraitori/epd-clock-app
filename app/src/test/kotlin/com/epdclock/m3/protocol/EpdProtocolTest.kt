package com.epdclock.m3.protocol

import com.epdclock.m3.ble.CountdownRequest
import com.epdclock.m3.ble.DateMark
import com.epdclock.m3.ble.HmClockFace
import com.epdclock.m3.ble.HmClockStatus
import com.epdclock.m3.ble.LedAlarmSchedule
import com.epdclock.m3.ble.SleepSchedule
import com.epdclock.m3.ble.WeekStart
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Byte-layout checks for the pure-Kotlin protocol layer. These mirror the
 * reference web client's packet builders so a regression in the wire format
 * fails here instead of on a physical clock.
 */
class EpdProtocolTest {

  private fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

  // --------------------------------------------------------------- set time

  @Test
  fun nrf52SetTime_isBigEndianEpochWithZoneAndMode() {
    val packet = EpdProtocol.nrf52SetTime(
      epochSeconds = 0x11223344L,
      timezoneHours = 7,
      mode = 0xFF,
    )
    assertEquals(7, packet.size)
    assertEquals(0x20, packet.u(0))
    assertEquals(0x11, packet.u(1))
    assertEquals(0x22, packet.u(2))
    assertEquals(0x33, packet.u(3))
    assertEquals(0x44, packet.u(4))
    assertEquals(7, packet.u(5))
    assertEquals(0xFF, packet.u(6))
  }

  @Test
  fun da14585SetTime_containsLocalCivilSecondsAndCivilFields() {
    val now = ZonedDateTime.of(2025, 12, 25, 10, 0, 0, 0, ZoneOffset.ofHours(7))
    val packet = EpdProtocol.da14585SetTime(now)
    val expectedLocal = LocalDateTime.of(2025, 12, 25, 10, 0).toEpochSecond(ZoneOffset.UTC) + 3600L

    assertEquals(10, packet.size)
    assertEquals(0xDD, packet.u(0))
    val encodedLocal =
      ((packet.u(1).toLong()) shl 24) or
        ((packet.u(2).toLong()) shl 16) or
        ((packet.u(3).toLong()) shl 8) or
        packet.u(4).toLong()
    assertEquals(expectedLocal, encodedLocal)
    // year (big endian: high byte first), month, day, ISO weekday (Thursday = 4)
    assertEquals((2025 shr 8) and 0xFF, packet.u(5))
    assertEquals(2025 and 0xFF, packet.u(6))
    assertEquals(12, packet.u(7))
    assertEquals(25, packet.u(8))
    assertEquals(4, packet.u(9))
  }

  // -------------------------------------------------------------------- LED

  private fun alarmReply(alarm: LedAlarmSchedule, state: Int): ByteArray = byteArrayOf(
    0xE8.toByte(),
    state.toByte(),
    0xFC.toByte(),
    (alarm.minuteOfDay and 0xFF).toByte(),
    ((alarm.minuteOfDay shr 8) and 0xFF).toByte(),
    (alarm.onceDateDays and 0xFF).toByte(),
    ((alarm.onceDateDays shr 8) and 0xFF).toByte(),
    alarm.mode.toByte(),
    alarm.seconds.toByte(),
    alarm.colorA.toByte(),
    alarm.colorB.toByte(),
    alarm.colorC.toByte(),
    alarm.onTenths.toByte(),
    alarm.offTenths.toByte(),
    0,
  )

  @Test
  fun ledAlarmWrite_hasCommandHeaderAndTwelveBytePayload() {
    val alarm = LedAlarmSchedule(
      minuteOfDay = 7 * 60 + 30,
      onceDateDays = 0,
      mode = 1,
      seconds = 5,
      colorA = 10,
      colorB = 20,
      colorC = 30,
      onTenths = 3,
      offTenths = 4,
    )
    val packet = EpdProtocol.nrf52LedAlarm(alarm)
    assertEquals(15, packet.size)
    assertEquals(0xE8, packet.u(0))
    assertEquals(0x4C, packet.u(1))
    assertEquals(8, packet.u(2))
    // minute low/high, daily flag, reserved, then the effect parameters
    assertEquals(alarm.minuteOfDay and 0xFF, packet.u(3))
    assertEquals((alarm.minuteOfDay shr 8) and 0xFF, packet.u(4))
    assertEquals(0, packet.u(5)) // daily
    assertEquals(0, packet.u(6)) // reserved
    assertEquals(alarm.mode, packet.u(7))
  }

  @Test
  fun ledAlarmReply_roundTripsThroughParser() {
    val alarm = LedAlarmSchedule(
      minuteOfDay = 21 * 60 + 45,
      onceDateDays = 20_000,
      mode = 2,
      seconds = 60,
      colorA = 1,
      colorB = 2,
      colorC = 3,
      onTenths = 5,
      offTenths = 6,
    )
    assertEquals(alarm, EpdProtocol.parseLedAlarm(alarmReply(alarm, state = 0)))
    // State 5 means "still writing" but is still a valid read-back.
    assertEquals(alarm, EpdProtocol.parseLedAlarm(alarmReply(alarm, state = 5)))
    // A bad state is rejected.
    assertNull(EpdProtocol.parseLedAlarm(alarmReply(alarm, state = 3)))
  }

  // -------------------------------------------------------------- countdown

  @Test
  fun nrf52Countdown_appendsBigEndianEpochAndZone() {
    val request = CountdownRequest(year = 2026, month = 1, day = 15, label = "Trip")
    val packet = EpdProtocol.nrf52Countdown(request, nowSeconds = 0x01020304L, timezoneHours = 7)
    // 7-byte header + 4 label + 4 epoch + 1 zone
    assertEquals(16, packet.size)
    assertEquals(0xD6, packet.u(0))
    assertEquals(0, packet.u(1)) // style
    assertEquals(0xEA, packet.u(2)) // 2026 low
    assertEquals(0x07, packet.u(3)) // 2026 high
    assertEquals(1, packet.u(4))
    assertEquals(15, packet.u(5))
    assertEquals(4, packet.u(6)) // label length
    assertEquals("Trip", String(packet, 7, 4, Charsets.US_ASCII))
    assertEquals(0x01, packet.u(11))
    assertEquals(0x02, packet.u(12))
    assertEquals(0x03, packet.u(13))
    assertEquals(0x04, packet.u(14))
    assertEquals(7, packet.u(15))
  }

  @Test
  fun parseCountdownStatus_readsLabelEcho() {
    val reply = byteArrayOf(
      0xD6.toByte(), 0, 0,
      0xEA.toByte(), 0x07,
      1, 15,
      4,
      'T'.code.toByte(), 'r'.code.toByte(), 'i'.code.toByte(), 'p'.code.toByte(),
    )
    val status = EpdProtocol.parseCountdownStatus(reply)!!
    assertEquals(0, status.state)
    assertEquals(2026, status.year)
    assertEquals(1, status.month)
    assertEquals(15, status.day)
    assertEquals("Trip", status.label)
  }

  // ------------------------------------------------------------------- sleep

  @Test
  fun sleepWriteAndReplyRoundTrip() {
    val schedule = SleepSchedule(
      enabled = true,
      startHour = 22,
      startMinute = 30,
      endHour = 6,
      endMinute = 0,
    )
    val packet = EpdProtocol.nrf52SleepWrite(schedule)
    assertEquals(6, packet.size)
    assertEquals(0xFB, packet.u(0))
    assertEquals(1, packet.u(1))
    assertEquals(22, packet.u(2))
    assertEquals(30, packet.u(3))
    assertEquals(6, packet.u(4))
    assertEquals(0, packet.u(5))

    val reply = byteArrayOf(0xFB.toByte(), 0, 1, 22, 30, 6, 0)
    val parsed = EpdProtocol.parseSleepScheduleReply(reply)!!
    assertEquals(schedule, parsed)
    assertNull(parsed.active)
  }

  // --------------------------------------------------------------- VN / DMK1

  @Test
  fun vnFrameCarriesMagicOpAndSequence() {
    val frame = EpdProtocol.vnFrame(EpdProtocol.VN_OP_READ_FAST, sequence = 3, body = byteArrayOf(9, 8))
    assertTrue(EpdProtocol.isVnFrame(frame))
    assertEquals(0xEA, frame.u(0))
    assertEquals(0x56, frame.u(1))
    assertEquals(0x4E, frame.u(2))
    assertEquals(EpdProtocol.VN_OP_READ_FAST, frame.u(3))
    assertEquals(3, frame.u(4))
    assertEquals(9, frame.u(5))

    assertFalse(EpdProtocol.isVnFrame(byteArrayOf(1, 2, 3, 4, 5, 6)))
  }

  @Test
  fun parseVnStatus_readsCapabilities() {
    val base = 0x12345678L
    val reply = byteArrayOf(
      0xEA.toByte(), 0x56, 0x4E,
      EpdProtocol.VN_OP_PROBE.toByte(), 1, 0,
      2, 1, 0, 60,
      0x78, 0x56, 0x34, 0x12,
    )
    val status = EpdProtocol.parseVnStatus(reply)!!
    assertEquals(2, status.protocolVersion)
    assertTrue(status.installed)
    assertFalse(status.pendingWrite)
    assertEquals(60, status.chunkSize)
    assertEquals(base, status.baseAddress)
  }

  @Test
  fun dateMarks_encodeDecodeRoundTrip() {
    val marks = listOf(
      DateMark(2025, 12, 25, "Noel"),
      DateMark(2025, 1, 1, "New Year"),
    )
    val block = EpdProtocol.encodeDateMarks(marks)
    assertEquals(EpdProtocol.DATE_MARKS_SIZE, block.size)
    assertEquals("DMK1", String(block, 0, 4, Charsets.US_ASCII))
    assertTrue(EpdProtocol.isDateMarkBlock(block))
    assertEquals(2, block.u(5))

    val decoded = EpdProtocol.decodeDateMarks(block)
    assertEquals(marks.sortedBy { it.date }, decoded)
  }

  @Test
  fun dateMarks_rejectsDuplicateDates() {
    val duplicate = listOf(
      DateMark(2025, 5, 1, "A"),
      DateMark(2025, 5, 1, "B"),
    )
    try {
      EpdProtocol.encodeDateMarks(duplicate)
      throw AssertionError("Expected duplicate dates to be rejected")
    } catch (expected: IllegalArgumentException) {
      // expected
    }
  }

  // ------------------------------------------------------------ week start

  @Test
  fun weekStartPacketCarriesEnumValue() {
    assertArrayEquals(
      byteArrayOf(0x21, 1),
      EpdProtocol.nrf52SetWeekStart(WeekStart.MONDAY),
    )
    assertArrayEquals(
      byteArrayOf(0x21, 0),
      EpdProtocol.nrf52SetWeekStart(WeekStart.SUNDAY),
    )
    assertEquals(WeekStart.MONDAY, EpdProtocol.parseWeekStartNotification(byteArrayOf(0x21, 0, 1)))
    assertNull(EpdProtocol.parseWeekStartNotification(byteArrayOf(0x21, 1, 1)))
  }

  // ---------------------------------------------------------------- HMCLOCK

  private val hmClockNow: ZonedDateTime =
    ZonedDateTime.of(2026, 2, 17, 9, 30, 15, 0, ZoneOffset.ofHours(7))

  @Test
  fun hmClockSetTime_encodesCivilAndLunarFields() {
    val packet = EpdProtocol.hmClockSetTime(hmClockNow, LunarDate(2026, 1, 1))
    assertEquals(12, packet.size)
    assertEquals(0x91, packet.u(0))
    assertEquals(2026 and 0xFF, packet.u(1))
    assertEquals((2026 shr 8) and 0xFF, packet.u(2))
    assertEquals(1, packet.u(3)) // February, stored 0-based
    assertEquals(17, packet.u(4))
    assertEquals(9, packet.u(5))
    assertEquals(30, packet.u(6))
    assertEquals(15, packet.u(7))
    assertEquals(2, packet.u(8)) // Tuesday, 0 = Sunday
    assertEquals(6, packet.u(9)) // lunar year - 2020
    assertEquals(0, packet.u(10)) // first lunar month, not leap
    assertEquals(1, packet.u(11))
  }

  @Test
  fun hmClockSetTime_marksLeapMonthWithHighBit() {
    val packet = EpdProtocol.hmClockSetTime(hmClockNow, LunarDate(2023, 2, 1, leap = true))
    assertEquals(1 or 0x80, packet.u(10))
  }

  @Test
  fun hmClockCalibration_encodesSignedLittleEndian() {
    assertArrayEquals(
      byteArrayOf(0x92.toByte(), 0x10, 0x00, 0x00),
      EpdProtocol.hmClockCalibration(16),
    )
    assertArrayEquals(
      byteArrayOf(0x92.toByte(), 0xF6.toByte(), 0xFF.toByte(), 0x00),
      EpdProtocol.hmClockCalibration(-10),
    )
  }

  @Test
  fun hmClockSleep_disabledUsesSentinelHours() {
    assertArrayEquals(
      byteArrayOf(0x96.toByte(), 0xFF.toByte(), 0xFF.toByte()),
      EpdProtocol.hmClockSleep(enabled = false, startHour = 22, endHour = 6),
    )
    assertArrayEquals(
      byteArrayOf(0x96.toByte(), 22, 6),
      EpdProtocol.hmClockSleep(enabled = true, startHour = 22, endHour = 6),
    )
  }

  @Test
  fun parseHmClockStatus_readsCivilTimeAndCounters() {
    // 2026-02-17 09:30:15, calMinute 3000, fixup -12
    val data = byteArrayOf(
      0xEA.toByte(), 0x07,
      1, 17, 9, 30, 15,
      0xB8.toByte(), 0x0B, 0, 0,
      0xF4.toByte(), 0xFF.toByte(),
    )
    val status = EpdProtocol.parseHmClockStatus(data)!!
    assertEquals(2026, status.year)
    assertEquals(2, status.month)
    assertEquals(17, status.day)
    assertEquals(9, status.hour)
    assertEquals(30, status.minute)
    assertEquals(15, status.second)
    assertEquals(3000, status.calMinute)
    assertEquals(-12, status.fixup)
    assertTrue(status.canCalibrate)
    assertEquals("2026-02-17 09:30:15", status.timeText)
    assertNull(status.uiWidth)
    assertTrue(status.supportsRedPlane)
  }

  @Test
  fun parseHmClockStatus_readsOptionalPanelDimensions() {
    val data = byteArrayOf(
      0xEA.toByte(), 0x07,
      11, 13, 12, 34, 0,
      10, 0, 0, 0,
      0, 0,
      212.toByte(), 0,
      104, 0,
      0x03,
      4,
      27,
      18, 0,
      1,
      120, 0,
    )
    val status = EpdProtocol.parseHmClockStatus(data)!!
    assertEquals(212, status.uiWidth)
    assertEquals(104, status.uiHeight)
    assertEquals(0x03, status.scrMode)
    assertEquals(4, status.clockFace)
    assertEquals(27, status.temperatureC)
    assertEquals(18, status.timerRemainingMin)
    assertEquals(1, status.timerState)
    assertEquals(120, status.tz2OffsetMin)
    assertFalse(status.supportsRedPlane)
    assertEquals(
      com.epdclock.m3.ble.PanelSize.P212x104,
      com.epdclock.m3.ble.PanelSize.fromDimensions(status.uiWidth, status.uiHeight),
    )
  }

  @Test
  fun hmClockTimerAndWorldTimezone_encodeOpcodes() {
    val start = EpdProtocol.hmClockTimerStart(25)
    assertEquals(0x9C, start.u(0))
    assertEquals(1, start.u(1))
    assertEquals(25, start.u(2))

    val tz = EpdProtocol.hmClockWorldTimezone(-420, "LONDON")
    assertEquals(0x9D, tz.u(0))
    val offset = tz.u(1) or (tz.u(2) shl 8)
    assertEquals((-420 and 0xFFFF), offset)
    assertEquals("LONDON", String(tz.copyOfRange(3, tz.size)))
  }

  @Test
  fun hmClockSetFace_acceptsAllFacesAndRejectsOutOfRange() {
    for (face in HmClockFace.entries) {
      val pkt = EpdProtocol.hmClockSetFace(face.index)
      assertEquals(2, pkt.size)
      assertEquals(0x93, pkt.u(0))
      assertEquals(face.index, pkt.u(1))
    }
    var failedNegative = false
    try {
      EpdProtocol.hmClockSetFace(-1)
    } catch (_: IllegalArgumentException) {
      failedNegative = true
    }
    assertTrue(failedNegative)

    var failedOverflow = false
    try {
      EpdProtocol.hmClockSetFace(HmClockFace.entries.size)
    } catch (_: IllegalArgumentException) {
      failedOverflow = true
    }
    assertTrue(failedOverflow)
  }

  @Test
  fun packBitsEncode_encodesRunsAndLiterals() {
    val raw = byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x12, 0x34, 0x00, 0x00)
    val encoded = EpdProtocol.packBitsEncode(raw)
    // Decode using matching C anim_decode_rle rules
    val decoded = ArrayList<Byte>()
    var s = 0
    while (s < encoded.size) {
      val c = encoded[s++].toInt() and 0xFF
      if ((c and 0x80) != 0) {
        val cnt = (c and 0x7F) + 2
        val v = encoded[s++]
        repeat(cnt) { decoded.add(v) }
      } else {
        val cnt = c + 1
        repeat(cnt) { decoded.add(encoded[s++]) }
      }
    }
    assertArrayEquals(raw, decoded.toByteArray())
  }

  @Test
  fun parseHmClockStatus_rejectsOutOfRangeMonths() {
    val data = byteArrayOf(
      0xEA.toByte(), 0x07,
      12, 1, 0, 0, 0,
      0, 0, 0, 0, 0, 0,
    )
    assertNull(EpdProtocol.parseHmClockStatus(data))
  }

  @Test
  fun parseHmClockAdc_readsLittleEndianMillivolts() {
    // 3700 mV
    assertEquals(3700, EpdProtocol.parseHmClockAdc(byteArrayOf(0x74, 0x0E)))
    assertNull(EpdProtocol.parseHmClockAdc(byteArrayOf(0x00, 0x00)))
  }

  @Test
  fun hmClockImageChunk_carriesPlaneAndOffset() {
    val black = EpdProtocol.hmClockImageChunk(red = false, offset = 0x0102, data = byteArrayOf(1, 2))
    assertEquals(0x9A, black.u(0))
    assertEquals(0, black.u(1))
    assertEquals(0x02, black.u(2))
    assertEquals(0x01, black.u(3))
    assertEquals(1, black.u(4))
    assertEquals(2, black.u(5))

    val red = EpdProtocol.hmClockImageChunk(red = true, offset = 0, data = byteArrayOf(3))
    assertEquals(1, red.u(1))
    val large296 = EpdProtocol.hmClockImageChunk(red = false, offset = 4680, data = ByteArray(56))
    assertEquals(4736 - 4680 + 4, large296.size)
    assertEquals(0x9B, EpdProtocol.hmClockImageCommit().u(0))
  }

  @Test
  fun buildHmClockImage_writesHeaderAndCrc() {
    val firmware = ByteArray(100) { it.toByte() }
    val image = EpdProtocol.buildHmClockImage(firmware, version = 0x1234)
    assertEquals(164, image.size)
    assertTrue(EpdProtocol.isHmClockImage(image))
    assertEquals(0x70, image.u(0))
    assertEquals(0x51, image.u(1))
    assertEquals(0xAA, image.u(2))
    assertEquals(0x00, image.u(3))
    assertEquals(100, EpdProtocol.readU32le(image, 4).toInt())
    assertEquals(EpdProtocol.crc32(firmware), EpdProtocol.readU32le(image, 8))
    assertEquals(0xA50F0000L + 0x1234, EpdProtocol.readU32le(image, 28))
    assertArrayEquals(firmware, image.copyOfRange(64, 164))
  }

  @Test
  fun hmClockOtaPackets_haveFixed136ByteFrames() {
    val begin = EpdProtocol.hmClockOtaBegin(0x1234)
    assertEquals(136, begin.size)
    assertEquals(0xA0, begin.u(0))
    assertEquals(0x34, begin.u(2))
    assertEquals(0x12, begin.u(3))

    val page = ByteArray(256) { it.toByte() }
    val head = EpdProtocol.hmClockOtaPageHead(page)
    assertEquals(136, head.size)
    assertEquals(0xA2, head.u(0))
    assertEquals(0, head.u(8))
    assertEquals(127, head.u(135))

    val tail = EpdProtocol.hmClockOtaPageTail(page)
    assertEquals(0xA3, tail.u(0))
    assertEquals(128, tail.u(8))
    assertEquals(255, tail.u(135))

    assertEquals(0xA4, EpdProtocol.hmClockOtaEnd().u(0))
  }

  @Test
  fun hmClockStatusCalibrationThreshold_isTwoDays() {
    val fresh = epdHmClockStatus(calMinute = 0)
    assertFalse(fresh.canCalibrate)
    assertTrue(epdHmClockStatus(HmClockStatus.CALIBRATION_MINUTES).canCalibrate)
  }

  @Test
  fun lunarCalendar_matchesRecentChineseNewYearDates() {
    assertEquals(
      LunarDate(2020, 1, 1),
      LunarCalendar.fromGregorian(LocalDate.of(2020, 1, 25)),
    )
    assertEquals(
      LunarDate(2024, 1, 1),
      LunarCalendar.fromGregorian(LocalDate.of(2024, 2, 10)),
    )
    assertEquals(
      LunarDate(2025, 1, 1),
      LunarCalendar.fromGregorian(LocalDate.of(2025, 1, 29)),
    )
    assertEquals(
      LunarDate(2026, 1, 1),
      LunarCalendar.fromGregorian(LocalDate.of(2026, 2, 17)),
    )
  }

  @Test
  fun gifDecoder_decodesMultiFrameGifOntoWhiteBackground() {
    // 2x1 GIF89a, 2 frames with disposal=2 + transparent color index 0 -> white bg + moving black pixel
    val gif = byteArrayOf(
      // Header "GIF89a"
      0x47, 0x49, 0x46, 0x38, 0x39, 0x61,
      // Logical screen 2x1, GCT=1 (2 colors), bg=0, aspect=0
      0x02, 0x00, 0x01, 0x00, 0x80.toByte(), 0x00, 0x00,
      // GCT: 0 = black (0,0,0), 1 = white (255,255,255)
      0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
      // Frame 1 GCE: disposal=2 (restore bg=white), trans=1 idx=1, delay=10 (100ms)
      0x21, 0xF9.toByte(), 0x04, 0x09, 0x0A, 0x00, 0x01, 0x00,
      // Frame 1 Image 2x1 at (0,0), no LCT, LZW minCodeSize=2 -> Clear(4), px0=0, px1=1, EOI(5)
      0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01, 0x00, 0x00,
      0x02, 0x02, 0x44, 0x0A, 0x00,
      // Frame 2 GCE: disposal=2, trans=1 idx=1, delay=15 (150ms)
      0x21, 0xF9.toByte(), 0x04, 0x09, 0x0F, 0x00, 0x01, 0x00,
      // Frame 2 Image 2x1 at (0,0), LZW minCodeSize=2 -> Clear(4), px0=1, px1=0, EOI(5)
      0x2C, 0x00, 0x00, 0x00, 0x00, 0x02, 0x00, 0x01, 0x00, 0x00,
      0x02, 0x02, 0x0C, 0x0A, 0x00,
      // Trailer
      0x3B,
    )
    val frames = GifDecoder.decodeRaw(gif)
    assertEquals(2, frames.size)
    // Frame 1: pixel 0 is black, pixel 1 (transparent) stays crisp white (-1)
    assertEquals(-16777216, frames[0].pixels[0])
    assertEquals(-1, frames[0].pixels[1])
    assertEquals(100, frames[0].delayMs)
    // Frame 2: after disposal=2 cleared pixel 0 to white, pixel 0 is white, pixel 1 is black
    assertEquals(-1, frames[1].pixels[0])
    assertEquals(-16777216, frames[1].pixels[1])
    assertEquals(150, frames[1].delayMs)
  }

  @Test
  fun packHmClockLuma_mapsRotate3FramebufferLayout() {
    val panel = com.epdclock.m3.ble.PanelSize.P250x128
    val luma = IntArray(panel.width * panel.height) { 255 }
    // Top-left UI pixel (x=0, y=0) -> row = 249, byte index 0, MSB bit 0x80 cleared (black = 0).
    luma[0] = 0
    // Bottom-right UI pixel (x=249, y=127) -> row = 0, byte index 15, LSB bit 0x01 cleared.
    luma[(panel.height - 1) * panel.width + (panel.width - 1)] = 0

    val packed = ImageProcessor.packHmClockLuma(luma, panel, dither = false)
    val stride = (panel.height + 7) / 8
    assertEquals(panel.width * stride, packed.size)
    assertEquals(0x7F, packed[(panel.width - 1) * stride].toInt() and 0xFF)
    assertEquals(0xFE, packed[15].toInt() and 0xFF)
  }

  @Test
  fun githubReleaseClient_parsesHmClockImgAsset() {
    val sampleJson = """
      {
        "tag_name": "v1.0.0",
        "name": "HMCLOCK v1.0.0",
        "body": "15 watch faces + Vietnamese font",
        "published_at": "2026-12-14T14:00:00Z",
        "html_url": "https://github.com/chiraitori/epd-clock-fw/releases/tag/v1.0.0",
        "assets": [
          {"name": "hmclock.bin", "size": 62992, "browser_download_url": "https://example.com/hmclock.bin"},
          {"name": "hmclock.img", "size": 63056, "browser_download_url": "https://example.com/hmclock.img"}
        ]
      }
    """.trimIndent()
    val rel = com.epdclock.m3.ble.GitHubReleaseClient.parseLatestReleaseJson(sampleJson)
    assertEquals("v1.0.0", rel.tagName)
    assertEquals("hmclock.img", rel.assetName)
    assertEquals(63056L, rel.assetSize)
    assertEquals("https://example.com/hmclock.img", rel.downloadUrl)
  }

  @Test
  fun truncateUtf8_preservesMultiByteVietnameseBoundaries() {
    // "ĐÀI BẮC" = 2+1+1 +1 +1+3+1 = 10 bytes; "ĐÀI BẮC VN" = 13 bytes -> truncated cleanly to <= 11 bytes.
    val cut = EpdProtocol.truncateUtf8("ĐÀI BẮC VIỆT", 11)
    val bytes = cut.toByteArray(Charsets.UTF_8)
    assertTrue(bytes.size <= 11)
    assertEquals(cut, String(bytes, Charsets.UTF_8))

    val pkt = EpdProtocol.hmClockWorldTimezone(60, "ĐÀI BẮC VIỆT")
    assertTrue(pkt.size in 4..14)
    val labelBytes = pkt.copyOfRange(3, pkt.size)
    assertEquals(cut, String(labelBytes, Charsets.UTF_8))
  }

  @Test
  fun worldTimezoneCatalog_dynamicallyBuildsAllSystemZonesWithoutHardcode() {
    val hcm = java.time.ZoneId.of("Asia/Ho_Chi_Minh")
    val fixedNow = java.time.Instant.parse("2026-12-14T12:00:00Z")
    val fakeMetadata = object : WorldTimezoneCatalog.MetadataProvider {
      override fun canonicalId(zoneId: String) = zoneId
      override fun regionCode(canonicalId: String) = when (canonicalId) {
        "Asia/Tokyo" -> "JP"
        "Asia/Kolkata" -> "IN"
        else -> null
      }
      override fun countryName(regionCode: String, locale: java.util.Locale) = when (regionCode) {
        "JP" -> if (locale.language == "vi") "Nhật Bản" else "Japan"
        "IN" -> if (locale.language == "vi") "Ấn Độ" else "India"
        else -> ""
      }
      override fun exemplarLocation(canonicalId: String, locale: java.util.Locale): String? = null
      override fun genericZoneName(canonicalId: String, locale: java.util.Locale, nowMillis: Long): String? = null
    }

    val all = WorldTimezoneCatalog.buildAllOptions(localZone = hcm, now = fixedNow, provider = fakeMetadata)
    assertTrue(all.size > 300)

    val tokyo = WorldTimezoneCatalog.filterOptions(all, "nhat ban", WorldRegionFilter.ASIA)
      .firstOrNull { it.id == "Asia/Tokyo" }
    assertEquals(120, tokyo?.offsetFromLocalMin)
    assertEquals("TOKYO", tokyo?.clockLabel)
    assertTrue(tokyo?.displayName?.contains("Nhật Bản") == true)

    val india = WorldTimezoneCatalog.filterOptions(all, "an do")
      .firstOrNull { it.id == "Asia/Kolkata" }
    assertEquals(-90, india?.offsetFromLocalMin)

    val london = WorldTimezoneCatalog.filterOptions(all, "london", WorldRegionFilter.EUROPE)
      .firstOrNull { it.id == "Europe/London" }
    assertEquals(-420, london?.offsetFromLocalMin)

    val (h, m, shift) = WorldTimezoneCatalog.computeWorldTime(23, 0, 120)
    assertEquals(1, h)
    assertEquals(0, m)
    assertEquals(1, shift)
  }

  @Test
  fun identifyAdvertisedClock_matchesByNameOrServiceUuids() {
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.DA14585,
      EpdProtocol.identifyAdvertisedClock("DLG-CLOCK-4785c0"),
    )
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.HMCLOCK,
      EpdProtocol.identifyAdvertisedClock("DLG-CLOCK-4785c0", listOf(EpdProtocol.HMCLOCK_SERVICE)),
    )
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.HMCLOCK,
      EpdProtocol.identifyAdvertisedClock(null, listOf(EpdProtocol.HMCLOCK_SERVICE)),
    )
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.NRF52,
      EpdProtocol.identifyAdvertisedClock(null, listOf(EpdProtocol.NRF52_SERVICE)),
    )
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.NRF52,
      EpdProtocol.identifyAdvertisedClock("NRF_EPD_9988"),
    )
    assertEquals(
      com.epdclock.m3.ble.ProtocolType.UNKNOWN,
      EpdProtocol.identifyAdvertisedClock("MI Smart Band 8", emptyList()),
    )
  }

  @Test
  fun hmClockFactoryReset_containsMagicGuard() {
    val packet = EpdProtocol.hmClockFactoryReset()
    assertEquals(3, packet.size)
    assertEquals(0x8F, packet.u(0))
    assertEquals(0x52, packet.u(1))
    assertEquals(0x54, packet.u(2))
  }

  @Test
  fun githubReleaseClient_parsesAppApkAssetAndComparesSemver() {
    val sampleJson = """
      {
        "tag_name": "v1.0.9",
        "name": "EPD Clock M3 v1.0.9",
        "body": "App self-update support",
        "published_at": "2026-12-15T10:00:00Z",
        "html_url": "https://github.com/chiraitori/epd-clock-app/releases/tag/v1.0.9",
        "assets": [
          {"name": "SHA256SUMS.txt", "size": 90, "browser_download_url": "https://example.com/SHA256SUMS.txt"},
          {"name": "epd-clock-m3-v1.0.9.apk", "size": 20666622, "browser_download_url": "https://example.com/epd-clock-m3-v1.0.9.apk"}
        ]
      }
    """.trimIndent()
    val rel = com.epdclock.m3.ble.GitHubReleaseClient.parseLatestAppReleaseJson(sampleJson)
    assertEquals("v1.0.9", rel.tagName)
    assertEquals("epd-clock-m3-v1.0.9.apk", rel.assetName)
    assertEquals(20666622L, rel.assetSize)
    assertEquals("https://example.com/epd-clock-m3-v1.0.9.apk", rel.downloadUrl)

    assertTrue(com.epdclock.m3.ble.GitHubReleaseClient.isNewerVersion("v1.0.9", "1.0.8"))
    assertTrue(com.epdclock.m3.ble.GitHubReleaseClient.isNewerVersion("v1.0.10", "1.0.9"))
    assertTrue(com.epdclock.m3.ble.GitHubReleaseClient.isNewerVersion("v1.1.0", "1.0.99"))
    assertFalse(com.epdclock.m3.ble.GitHubReleaseClient.isNewerVersion("v1.0.8", "1.0.8"))
    assertFalse(com.epdclock.m3.ble.GitHubReleaseClient.isNewerVersion("v1.0.7", "1.0.8"))
  }

  @Test
  fun hmClockFirmwareVersion_parsesGattStatusScanAndImageHeader() {
    // GATT 27-byte status with build #16 (0x0010) at bytes [25..26]
    val status27 = byteArrayOf(
      0xEA.toByte(), 0x07, // 2026
      11, 15, 16, 40, 0, // Dec 15 16:40:00
      10, 0, 0, 0, // calMinute = 10
      0, 0, // fixup = 0
      0xD4.toByte(), 0x00, 0x68, 0x00, 0x00, // 212x104
      0, 28, 0, 0, 0, 0, 0, // face, temp, timer, tz2
      0x10, 0x00, // firmwareBuild = 16
    )
    val parsed = EpdProtocol.parseHmClockStatus(status27)!!
    assertEquals(16, parsed.firmwareBuild)
    assertEquals("v1.2.5 (build #16)", EpdProtocol.formatHmClockBuild(parsed.firmwareBuild))

    // Advertising scan manufacturer ID key
    assertEquals(15, EpdProtocol.extractHmClockScanBuild(listOf(15)))
    assertNull(EpdProtocol.extractHmClockScanBuild(listOf(0, 0xFFFF)))

    // Wrapped hmclock.img header carrying 0xA50F0010 at bytes [28..31]
    val img = EpdProtocol.buildHmClockImage(ByteArray(32) { 0x11 }, version = 16)
    assertEquals(16, EpdProtocol.hmClockPackageBuild(img))
    assertEquals(16, EpdProtocol.hmClockBuildForTag("v1.2.5"))
    assertEquals(
      16,
      com.epdclock.m3.ble.GitHubReleaseClient.parseManifestBuildCode("""{"version":"v1.2.5","build_code":16}"""),
    )
    // DA14585 v1.2.10 (#21) vs nRF52811 v1.0.3 (#21) & v1.0.11 (#29)
    assertEquals("v1.2.10 (build #21)", EpdProtocol.formatHmClockBuild(21, isNrf52811 = false))
    assertEquals("v1.0.3 (build #21)", EpdProtocol.formatHmClockBuild(21, isNrf52811 = true))
    assertEquals("v1.0.11 (build #29)", EpdProtocol.formatHmClockBuild(29, isNrf52811 = true))
    assertEquals(21, EpdProtocol.hmClockBuildForTag("v1.2.10", isNrf52811 = false))
    assertEquals(29, EpdProtocol.hmClockBuildForTag("v1.0.11", isNrf52811 = true))
  }

  @Test
  fun detectHmClockArch_distinguishesNrf52811AndDa14585Binaries() {
    // nRF52811 vector table: SP = 0x20005E00, Reset_Handler = 0x00019201 (Thumb)
    val nrfBin = ByteArray(64)
    EpdProtocol.u32le(0x20005E00L).copyInto(nrfBin, 0)
    EpdProtocol.u32le(0x00019201L).copyInto(nrfBin, 4)
    val nrfImg = EpdProtocol.buildHmClockImage(nrfBin, version = 29)
    assertEquals(EpdProtocol.HmClockArch.NRF52811, EpdProtocol.detectHmClockArch(nrfBin))
    assertEquals(EpdProtocol.HmClockArch.NRF52811, EpdProtocol.detectHmClockArch(nrfImg))

    // DA14585 vector table: SP = 0x07FC8000, Reset_Handler = 0x07FC0201 (Thumb)
    val daBin = ByteArray(64)
    EpdProtocol.u32le(0x07FC8000L).copyInto(daBin, 0)
    EpdProtocol.u32le(0x07FC0201L).copyInto(daBin, 4)
    val daImg = EpdProtocol.buildHmClockImage(daBin, version = 21)
    assertEquals(EpdProtocol.HmClockArch.DA14585, EpdProtocol.detectHmClockArch(daBin))
    assertEquals(EpdProtocol.HmClockArch.DA14585, EpdProtocol.detectHmClockArch(daImg))

    // Coin-cell CR2450 vs Li-ion battery percentage
    val coin = com.epdclock.m3.ble.BatteryStatus(3000, isCoinCell = true)
    assertEquals(100, coin.percent)
    val coinMid = com.epdclock.m3.ble.BatteryStatus(2600, isCoinCell = true)
    assertEquals(50, coinMid.percent)
    val liIon = com.epdclock.m3.ble.BatteryStatus(3750, isCoinCell = false)
    assertEquals(50, liIon.percent)
  }

  @Test
  fun vietQrBuilder_producesValidEmvCoCrc16Payload() {
    val payload = VietQrBuilder.buildPayload(
      bankBin = "970436",
      accountNumber = "0123456789",
      amountVnd = 50_000L,
      purpose = "Cafe",
    )
    assertTrue(payload.startsWith("000201010212"))
    assertTrue(payload.contains("970436"))
    assertTrue(payload.contains("0123456789"))
    assertTrue(payload.contains("5303704"))
    assertTrue(payload.contains("540550000"))
    val dataPart = payload.dropLast(4)
    val crcHex = payload.takeLast(4)
    val expectedCrc = "%04X".format(VietQrBuilder.crc16CcittFalse(dataPart.toByteArray(Charsets.UTF_8)))
    assertEquals(expectedCrc, crcHex)
  }

  private fun epdHmClockStatus(calMinute: Int): HmClockStatus = HmClockStatus(
    year = 2026,
    month = 2,
    day = 17,
    hour = 9,
    minute = 30,
    second = 0,
    calMinute = calMinute,
    fixup = 0,
  )
}

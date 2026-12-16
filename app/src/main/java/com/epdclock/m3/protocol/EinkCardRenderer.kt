package com.epdclock.m3.protocol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.epdclock.m3.ble.CryptoTicker
import com.epdclock.m3.ble.FootballMatch
import com.epdclock.m3.ble.LiveDashboardClient
import com.epdclock.m3.ble.PanelSize
import com.epdclock.m3.ble.WeatherSnapshot
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Renders razor-sharp 1-bit E-Ink cards (anti-aliasing disabled + integer QR
 * module sizing + hard monochrome pass) matching pixel-font clarity on 2.13"/2.9" panels.
 */
object EinkCardRenderer {

  val FUN_QUOTES: List<String> = listOf(
    "Hôm nay nhẹ nhàng thôi, việc khó để mai tính!",
    "Uống ngụm nước đi bạn ơi, ngồi lâu quá rồi đó.",
    "Cà phê sáng chưa? Làm một ly cho tỉnh táo nào!",
    "Đừng nhìn đồng hồ nữa, tập trung làm xong việc đi!",
    "Mục tiêu hôm nay: bớt overthinking, ngủ đủ giấc.",
    "Tiền có thể không tự sinh ra, nhưng deadline thì tự tới.",
    "Làm hết mình, chơi hết sức, tối về ngủ ngon!",
    "Bình tĩnh, mọi chuyện rồi cũng sẽ có cách giải quyết.",
  )

  private fun crispPaint(
    color: Int = Color.BLACK,
    textSize: Float = 12f,
    bold: Boolean = false,
    mono: Boolean = false,
  ): Paint = Paint().apply {
    isAntiAlias = false
    isFilterBitmap = false
    isDither = false
    this.color = color
    this.textSize = textSize
    typeface = Typeface.create(if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
  }

  /** Forces every pixel to pure BLACK or pure WHITE so zero grey anti-alias fringes leak onto E-Ink. */
  private fun snapToPure1Bit(bmp: Bitmap): Bitmap {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    for (i in px.indices) {
      val c = px[i]
      val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
      px[i] = if (lum < 165) Color.BLACK else Color.WHITE
    }
    bmp.setPixels(px, 0, w, 0, 0, w, h)
    return bmp
  }

  fun renderQrCard(
    panel: PanelSize,
    qrContent: String,
    headerTitle: String,
    lines: List<String>,
    invert: Boolean = false,
  ): Bitmap {
    val w = panel.width
    val h = panel.height
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val bg = if (invert) Color.BLACK else Color.WHITE
    val fg = if (invert) Color.WHITE else Color.BLACK
    canvas.drawColor(bg)

    val hints = mapOf(
      EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
      EncodeHintType.MARGIN to 1,
      EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(qrContent, BarcodeFormat.QR_CODE, 0, 0, hints)
    val margin = 4
    val maxQrDim = h - margin * 2
    val scale = (maxQrDim / matrix.height).coerceAtLeast(1)
    val qrSize = matrix.height * scale
    val qrX = margin
    val qrY = (h - qrSize) / 2

    val qrBackPaint = Paint().apply { isAntiAlias = false; color = Color.WHITE }
    val qrDotPaint = Paint().apply { isAntiAlias = false; color = Color.BLACK }
    canvas.drawRect(qrX.toFloat(), qrY.toFloat(), (qrX + qrSize).toFloat(), (qrY + qrSize).toFloat(), qrBackPaint)
    for (my in 0 until matrix.height) {
      for (mx in 0 until matrix.width) {
        if (matrix.get(mx, my)) {
          val x0 = (qrX + mx * scale).toFloat()
          val y0 = (qrY + my * scale).toFloat()
          canvas.drawRect(x0, y0, x0 + scale, y0 + scale, qrDotPaint)
        }
      }
    }

    val textX = (qrX + qrSize + 6).toFloat()
    val availW = w - textX - 4f
    if (availW >= 40f) {
      val barH = if (h >= 128) 20f else 17f
      val barPaint = Paint().apply { isAntiAlias = false; color = fg }
      canvas.drawRect(textX - 2f, 4f, w - 4f, 4f + barH, barPaint)

      val headPaint = crispPaint(bg, textSize = if (h >= 128) 13f else 11.5f, bold = true)
      drawClippedText(canvas, headerTitle, textX + 2f, 4f + barH - 4f, availW - 4f, headPaint)

      var curY = 4f + barH + (if (h >= 128) 16f else 13f)
      val lineStep = if (h >= 128) 17f else 14f
      val linePaint = crispPaint(fg, textSize = if (h >= 128) 13f else 11.5f, bold = false)
      val boldPaint = crispPaint(fg, textSize = if (h >= 128) 13.5f else 12f, bold = true)
      lines.forEachIndexed { idx, line ->
        if (line.isBlank()) return@forEachIndexed
        val p = if (idx == 0) boldPaint else linePaint
        for (wrapped in wrapText(line, availW, p)) {
          if (curY > h - 4f) break
          canvas.drawText(wrapped, textX, curY, p)
          curY += lineStep
        }
      }
    }
    return snapToPure1Bit(bmp)
  }

  fun renderTextCard(
    panel: PanelSize,
    title: String,
    body: String,
    centered: Boolean = true,
    inverted: Boolean = false,
    bordered: Boolean = true,
  ): Bitmap {
    val w = panel.width
    val h = panel.height
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val bg = if (inverted) Color.BLACK else Color.WHITE
    val fg = if (inverted) Color.WHITE else Color.BLACK
    canvas.drawColor(bg)

    if (bordered) {
      val borderPaint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = fg
      }
      canvas.drawRect(2f, 2f, (w - 2).toFloat(), (h - 2).toFloat(), borderPaint)
    }

    var contentTop = 8f
    val cleanTitle = title.trim()
    if (cleanTitle.isNotEmpty()) {
      val barH = if (h >= 128) 22f else 19f
      val barPaint = Paint().apply { isAntiAlias = false; color = fg }
      canvas.drawRect(4f, 4f, (w - 4).toFloat(), 4f + barH, barPaint)
      val titlePaint = crispPaint(bg, textSize = if (h >= 128) 14f else 12.5f, bold = true)
      drawClippedText(canvas, cleanTitle, 8f, 4f + barH - 5f, (w - 16).toFloat(), titlePaint)
      contentTop = 4f + barH + 8f
    }

    val cleanBody = body.trim().ifEmpty { "Nhập nội dung để hiển thị..." }
    val maxW = (w - 16).toFloat()
    val availH = h - contentTop - 6f

    // Pick largest crisp text size that fits cleanly inside the remaining box
    val candidates = if (h >= 128) listOf(18f, 16f, 14f, 12.5f, 11f) else listOf(16f, 14f, 12.5f, 11f)
    var chosenSize = candidates.last()
    var chosenLines = emptyList<String>()
    for (sz in candidates) {
      val p = crispPaint(fg, textSize = sz, bold = sz >= 14f)
      val wrapped = cleanBody.split('\n').flatMap { wrapText(it, maxW, p) }
      val step = sz * 1.25f
      if (wrapped.size * step <= availH) {
        chosenSize = sz
        chosenLines = wrapped
        break
      }
      chosenLines = wrapped
    }

    val p = crispPaint(fg, textSize = chosenSize, bold = chosenSize >= 14f)
    val step = chosenSize * 1.25f
    val totalH = chosenLines.size * step
    var y = contentTop + ((availH - totalH).coerceAtLeast(0f) / 2f) + chosenSize
    for (line in chosenLines) {
      if (y > h - 4f) break
      val x = if (centered) ((w - p.measureText(line)) / 2f).coerceAtLeast(8f) else 8f
      canvas.drawText(line, x, y, p)
      y += step
    }
    return snapToPure1Bit(bmp)
  }

  fun renderWeatherDashboard(panel: PanelSize, data: WeatherSnapshot): Bitmap {
    val w = panel.width
    val h = panel.height
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)

    val barH = if (h >= 128) 21f else 18f
    val barPaint = Paint().apply { isAntiAlias = false; color = Color.BLACK }
    canvas.drawRect(0f, 0f, w.toFloat(), barH, barPaint)

    val headPaint = crispPaint(Color.WHITE, textSize = if (h >= 128) 13f else 11.5f, bold = true)
    drawClippedText(canvas, "THỜI TIẾT · ${data.cityName.uppercase(Locale.getDefault())}", 6f, barH - 4f, (w - 12).toFloat(), headPaint)

    val bigTemp = crispPaint(Color.BLACK, textSize = if (h >= 128) 38f else 32f, bold = true, mono = true)
    val tempStr = "${data.tempC.roundToInt()}°C"
    val tempY = barH + (if (h >= 128) 40f else 33f)
    canvas.drawText(tempStr, 6f, tempY, bigTemp)

    val rightX = 6f + bigTemp.measureText(tempStr) + 10f
    val descPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 14f else 12.5f, bold = true)
    val subPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 12.5f else 11f)
    val cond = LiveDashboardClient.weatherLabelVi(data.weatherCode)
    canvas.drawText(cond, rightX, barH + 17f, descPaint)
    val feel = "Cảm giác ${data.apparentC.roundToInt()}° · Ẩm ${data.humidityPct}%"
    drawClippedText(canvas, feel, rightX, barH + 33f, w - rightX - 4f, subPaint)

    val airLine = buildString {
      data.uvIndex?.let { append("UV ${"%.1f".format(Locale.US, it)}") }
      data.pm25?.let {
        if (isNotEmpty()) append(" · ")
        append("PM2.5 ${it.roundToInt()}")
      }
    }
    if (airLine.isNotEmpty()) {
      drawClippedText(canvas, airLine, rightX, barH + 48f, w - rightX - 4f, subPaint)
    }

    // Bottom hourly forecast bar
    if (data.hourlySlots.isNotEmpty()) {
      val divY = h - (if (h >= 128) 28f else 24f)
      canvas.drawLine(4f, divY, (w - 4).toFloat(), divY, barPaint)
      val slotW = (w - 8f) / data.hourlySlots.size
      val slotPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 12f else 11f, bold = true, mono = true)
      data.hourlySlots.forEachIndexed { idx, (hh, t) ->
        val txt = "$hh ${t}°"
        val cx = 4f + idx * slotW + ((slotW - slotPaint.measureText(txt)) / 2f).coerceAtLeast(0f)
        canvas.drawText(txt, cx, h - 7f, slotPaint)
      }
    }
    return snapToPure1Bit(bmp)
  }

  fun renderCryptoDashboard(panel: PanelSize, tickers: List<CryptoTicker>): Bitmap {
    val w = panel.width
    val h = panel.height
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)

    val barH = if (h >= 128) 21f else 18f
    val barPaint = Paint().apply { isAntiAlias = false; color = Color.BLACK }
    canvas.drawRect(0f, 0f, w.toFloat(), barH, barPaint)
    val headPaint = crispPaint(Color.WHITE, textSize = if (h >= 128) 13f else 11.5f, bold = true)
    canvas.drawText("CRYPTO · BINANCE 24H", 6f, barH - 4f, headPaint)

    val symPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 14f else 12.5f, bold = true, mono = true)
    val valPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 14f else 12.5f, bold = true, mono = true)
    val pctPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 13f else 11.5f, bold = false, mono = true)

    val rows = tickers.take(4)
    val rowH = (h - barH - 4f) / rows.size.coerceAtLeast(1)
    rows.forEachIndexed { idx, t ->
      val y = barH + (idx + 0.72f) * rowH
      canvas.drawText(t.symbol, 6f, y, symPaint)
      val priceStr = if (t.priceUsd >= 1000) "$%,.0f".format(Locale.US, t.priceUsd) else "$%.2f".format(Locale.US, t.priceUsd)
      val pctStr = "%+.1f%%".format(Locale.US, t.changePct24h)
      val pctW = pctPaint.measureText(pctStr)
      canvas.drawText(pctStr, w - pctW - 6f, y, pctPaint)
      val priceW = valPaint.measureText(priceStr)
      canvas.drawText(priceStr, w - pctW - priceW - 14f, y, valPaint)
      if (idx < rows.lastIndex) {
        val lineY = barH + (idx + 1) * rowH
        canvas.drawLine(6f, lineY, (w - 6).toFloat(), lineY, barPaint)
      }
    }
    return snapToPure1Bit(bmp)
  }

  fun renderFootballDashboard(panel: PanelSize, matches: List<FootballMatch>): Bitmap {
    val w = panel.width
    val h = panel.height
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(Color.WHITE)

    val barH = if (h >= 128) 21f else 18f
    val barPaint = Paint().apply { isAntiAlias = false; color = Color.BLACK }
    canvas.drawRect(0f, 0f, w.toFloat(), barH, barPaint)
    val headPaint = crispPaint(Color.WHITE, textSize = if (h >= 128) 13f else 11.5f, bold = true)
    canvas.drawText("BÓNG ĐÁ · EPL & C1", 6f, barH - 4f, headPaint)

    if (matches.isEmpty()) {
      val emptyPaint = crispPaint(Color.BLACK, textSize = 13f, bold = true)
      canvas.drawText("Hiện chưa có trận đấu nào.", 10f, h / 2f + 5f, emptyPaint)
      return snapToPure1Bit(bmp)
    }

    val rowPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 13f else 11.5f, bold = true, mono = true)
    val detPaint = crispPaint(Color.BLACK, textSize = if (h >= 128) 11.5f else 10.5f, mono = true)
    val rows = matches.take(4)
    val rowH = (h - barH - 4f) / rows.size.coerceAtLeast(1)
    rows.forEachIndexed { idx, m ->
      val y = barH + (idx + 0.72f) * rowH
      val matchText = "${m.league} ${m.home} ${m.score} ${m.away}"
      canvas.drawText(matchText, 6f, y, rowPaint)
      val detW = detPaint.measureText(m.statusText)
      canvas.drawText(m.statusText, (w - detW - 6f).coerceAtLeast(6f), y, detPaint)
      if (idx < rows.lastIndex) {
        val lineY = barH + (idx + 1) * rowH
        canvas.drawLine(6f, lineY, (w - 6).toFloat(), lineY, barPaint)
      }
    }
    return snapToPure1Bit(bmp)
  }

  private fun drawClippedText(canvas: Canvas, text: String, x: Float, y: Float, maxW: Float, paint: Paint) {
    var out = text
    while (out.length > 1 && paint.measureText(out) > maxW) {
      out = out.dropLast(1)
    }
    canvas.drawText(out, x, y, paint)
  }

  private fun wrapText(text: String, maxW: Float, paint: Paint): List<String> {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return listOf("")
    val lines = mutableListOf<String>()
    var cur = ""
    for (w in words) {
      val cand = if (cur.isEmpty()) w else "$cur $w"
      if (paint.measureText(cand) <= maxW) {
        cur = cand
      } else {
        if (cur.isNotEmpty()) lines.add(cur)
        cur = w
      }
    }
    if (cur.isNotEmpty()) lines.add(cur)
    return lines
  }
}

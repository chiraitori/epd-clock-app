package com.epdclock.m3.protocol

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.epdclock.m3.ble.PanelSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Bitmap preparation for the monochrome / black-white-red e-paper panels.
 *
 * The panel expects one bit per pixel, most significant bit first, with `1`
 * meaning "not black" on the black plane. The red plane is inverted: `0`
 * selects red, `1` leaves the pixel for the black plane.
 */
object ImageProcessor {

  enum class DitherMode(val label: String) {
    ATKINSON("Ít nhiễu"),
    FLOYD_STEINBERG("Mịn (FS)"),
    THRESHOLD("Sắc nét"),
  }

  /** Both packed planes for a panel upload. [red] is null for BW panels. */
  class EpdPlanes(
    val black: ByteArray,
    val red: ByteArray? = null,
  ) {
    val planeBytes: Int get() = black.size
  }

  /**
   * Scales [source] to exactly [panel] dimensions using multi-step halving
   * downsampling to prevent aliasing / jagged crop artifacts on high-res photos.
   *
   * @param crop `true` center-crops to fill the panel (cover), `false` letterboxes
   *   on a white background (contain).
   */
  fun fitToPanel(
    source: Bitmap,
    panel: PanelSize,
    crop: Boolean = true,
    rotationDeg: Int = 0,
    zoom: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
    background: Int = Color.WHITE,
    contrast: Float = 1f,
  ): Bitmap {
    require(source.width > 0 && source.height > 0) { "Source bitmap is empty" }
    val rotated = if (rotationDeg % 360 != 0) {
      val matrix = android.graphics.Matrix().apply { postRotate((rotationDeg % 360).toFloat()) }
      Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    } else {
      source
    }

    val baseScale = if (crop) {
      max(panel.width.toFloat() / rotated.width, panel.height.toFloat() / rotated.height)
    } else {
      min(panel.width.toFloat() / rotated.width, panel.height.toFloat() / rotated.height)
    }
    val effectiveScale = baseScale * zoom.coerceIn(0.5f, 4f)
    val scaledWidth = rotated.width * effectiveScale
    val scaledHeight = rotated.height * effectiveScale

    // Progressive 2x downsampling prevents single-step bilinear aliasing ("vỡ hình")
    // when shrinking 12MP/4K photos down to a 212x104 e-paper panel.
    val sampled = progressiveDownscale(rotated, scaledWidth, scaledHeight)

    val output = Bitmap.createBitmap(panel.width, panel.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    canvas.drawColor(background)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    val c = contrast.coerceIn(0.5f, 2.0f)
    if (c != 1f) {
      val translate = (1f - c) * 128f
      paint.colorFilter = ColorMatrixColorFilter(
        ColorMatrix(
          floatArrayOf(
            c, 0f, 0f, 0f, translate,
            0f, c, 0f, 0f, translate,
            0f, 0f, c, 0f, translate,
            0f, 0f, 0f, 1f, 0f,
          ),
        ),
      )
    }

    val maxShiftX = max(0f, (scaledWidth - panel.width) / 2f)
    val maxShiftY = max(0f, (scaledHeight - panel.height) / 2f)
    val shiftX = if (scaledWidth > panel.width) panX.coerceIn(-1f, 1f) * maxShiftX else panX.coerceIn(-1f, 1f) * (panel.width - scaledWidth) / 2f
    val shiftY = if (scaledHeight > panel.height) panY.coerceIn(-1f, 1f) * maxShiftY else panY.coerceIn(-1f, 1f) * (panel.height - scaledHeight) / 2f
    val left = (panel.width - scaledWidth) / 2f + shiftX
    val top = (panel.height - scaledHeight) / 2f + shiftY
    val dst = android.graphics.RectF(left, top, left + scaledWidth, top + scaledHeight)
    canvas.drawBitmap(sampled, null, dst, paint)

    if (sampled !== rotated && !sampled.isRecycled) sampled.recycle()
    if (rotated !== source && !rotated.isRecycled) rotated.recycle()
    return output
  }

  private fun progressiveDownscale(src: Bitmap, targetW: Float, targetH: Float): Bitmap {
    var cur = src
    var cw = cur.width
    var ch = cur.height
    val minW = max(1, targetW.roundToInt())
    val minH = max(1, targetH.roundToInt())
    while (cw / 2 >= minW * 2 && ch / 2 >= minH * 2) {
      val nw = max(1, cw / 2)
      val nh = max(1, ch / 2)
      val next = Bitmap.createScaledBitmap(cur, nw, nh, true)
      if (cur !== src && !cur.isRecycled) cur.recycle()
      cur = next
      cw = nw
      ch = nh
    }
    return cur
  }

  /**
   * Floyd-Steinberg dithering to pure black and white.
   * Red pixels are treated as dark, matching the BW web converter.
   */
  fun ditherBlackWhite(source: Bitmap): Bitmap = dither(source, withRed = false)

  /** Atkinson dithering (6/8 error diffusion) keeps highlights/shadows clean on small E-Ink panels. */
  fun ditherAtkinson(source: Bitmap, withRed: Boolean = false, redThreshold: Int = 160): Bitmap =
    dither(source, withRed = withRed, redThreshold = redThreshold, atkinson = true)

  /** Crisp 1-bit luminance threshold (best for anime, logos, and text). */
  fun thresholdBlackWhite(source: Bitmap, withRed: Boolean = false, redThreshold: Int = 160): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val output = IntArray(pixels.size)
    for (i in pixels.indices) {
      val p = pixels[i]
      output[i] = when {
        withRed && isRed(p, redThreshold) -> RED
        luminance(p) < 128 -> Color.BLACK
        else -> Color.WHITE
      }
    }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setPixels(output, 0, width, 0, 0, width, height)
    return result
  }

  fun applyDitherMode(
    source: Bitmap,
    mode: DitherMode,
    withRed: Boolean = false,
    redThreshold: Int = 160,
  ): Bitmap = when (mode) {
    DitherMode.ATKINSON -> dither(source, withRed = withRed, redThreshold = redThreshold, atkinson = true)
    DitherMode.FLOYD_STEINBERG -> dither(source, withRed = withRed, redThreshold = redThreshold, atkinson = false)
    DitherMode.THRESHOLD -> thresholdBlackWhite(source, withRed = withRed, redThreshold = redThreshold)
  }

  /**
   * Floyd-Steinberg dithering with a black / white / red palette.
   * Pixels above [redThreshold] that are clearly redder than they are green or
   * blue are painted with pure red and do not diffuse error.
   */
  fun ditherBlackWhiteRed(source: Bitmap, redThreshold: Int = 160): Bitmap =
    dither(source, withRed = true, redThreshold = redThreshold)

  private fun dither(
    source: Bitmap,
    withRed: Boolean,
    redThreshold: Int = 160,
    atkinson: Boolean = false,
  ): Bitmap {
    val width = source.width
    val height = source.height
    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val buffer = FloatArray(pixels.size) { luminance(pixels[it]).toFloat() }
    val output = IntArray(pixels.size)

    for (y in 0 until height) {
      for (x in 0 until width) {
        val index = y * width + x
        if (withRed && isRed(pixels[index], redThreshold)) {
          output[index] = RED
          continue
        }
        val old = buffer[index].coerceIn(0f, 255f)
        val newValue = if (old < 128f) 0f else 255f
        output[index] = if (newValue == 0f) Color.BLACK else Color.WHITE
        val error = old - newValue
        if (atkinson) {
          val e = error / 8f
          if (x + 1 < width) buffer[index + 1] += e
          if (x + 2 < width) buffer[index + 2] += e
          if (y + 1 < height) {
            if (x > 0) buffer[index + width - 1] += e
            buffer[index + width] += e
            if (x + 1 < width) buffer[index + width + 1] += e
          }
          if (y + 2 < height) buffer[index + width * 2] += e
        } else {
          if (x + 1 < width) buffer[index + 1] += error * 7f / 16f
          if (y + 1 < height) {
            if (x > 0) buffer[index + width - 1] += error * 3f / 16f
            buffer[index + width] += error * 5f / 16f
            if (x + 1 < width) buffer[index + width + 1] += error * 1f / 16f
          }
        }
      }
    }
    val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    result.setPixels(output, 0, width, 0, 0, width, height)
    return result
  }

  /** Packs the black plane: `1` for white/red pixels, `0` for black. */
  fun packBlackPlane(bitmap: Bitmap, columnMajor: Boolean = false): ByteArray =
    pack(bitmap, redPlane = false, columnMajor = columnMajor)

  /** Packs the red plane: `0` for red pixels, `1` for everything else. */
  fun packRedPlane(bitmap: Bitmap, columnMajor: Boolean = false): ByteArray =
    pack(bitmap, redPlane = true, columnMajor = columnMajor)

  /**
   * DA14585 image download: plain row-major packing, `1` = white, MSB first.
   * The legacy firmware expects the whole plane, not a rotated one.
   */
  fun packDa14585(bitmap: Bitmap): ByteArray {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val packed = ByteArray((pixels.size + 7) / 8) { 0xFF.toByte() }
    for (index in pixels.indices) {
      val pixel = pixels[index]
      val white = !isRed(pixel, 160) && luminance(pixel) >= 128
      if (!white) {
        packed[index shr 3] = (packed[index shr 3].toInt() and (0x80 shr (index and 7)).inv()).toByte()
      }
    }
    return packed
  }

  private fun pack(bitmap: Bitmap, redPlane: Boolean, columnMajor: Boolean): ByteArray {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val packed = ByteArray((pixels.size + 7) / 8) { 0xFF.toByte() }
    var bitIndex = 0
    if (columnMajor) {
      // 2.13"/2.9" nRF52 firmware streams bytes column-first, right to left.
      for (x in width - 1 downTo 0) {
        for (y in 0 until height) {
          writeBit(packed, bitIndex++, bitValue(pixels[y * width + x], redPlane))
        }
      }
    } else {
      for (y in 0 until height) {
        for (x in 0 until width) {
          writeBit(packed, bitIndex++, bitValue(pixels[y * width + x], redPlane))
        }
      }
    }
    return packed
  }

  private fun bitValue(pixel: Int, redPlane: Boolean): Boolean =
    if (redPlane) {
      !isRed(pixel, 160)
    } else {
      isRed(pixel, 160) || luminance(pixel) >= 128
    }

  private fun writeBit(target: ByteArray, bitIndex: Int, value: Boolean) {
    if (!value) {
      val byteIndex = bitIndex shr 3
      if (byteIndex < target.size) {
        target[byteIndex] =
          (target[byteIndex].toInt() and (0x80 shr (bitIndex and 7)).inv()).toByte()
      }
    }
  }

  /** Convenience pipeline: fit, dither, pack both planes. */
  fun process(
    source: Bitmap,
    panel: PanelSize,
    redEnabled: Boolean,
    crop: Boolean = true,
    rotationDeg: Int = 0,
    zoom: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
    columnMajor: Boolean = panel.nrf52ColumnMajor,
    redThreshold: Int = 160,
    contrast: Float = 1f,
    ditherMode: DitherMode = DitherMode.ATKINSON,
  ): EpdPlanes {
    val fitted = fitToPanel(source, panel, crop, rotationDeg, zoom, panX, panY, contrast = contrast)
    val dithered = applyDitherMode(fitted, ditherMode, withRed = redEnabled, redThreshold = redThreshold)
    val black = packBlackPlane(dithered, columnMajor)
    val red = if (redEnabled) packRedPlane(dithered, columnMajor) else null
    if (dithered !== fitted && !fitted.isRecycled) fitted.recycle()
    return EpdPlanes(black, red)
  }

  /**
   * Converts an already-sized grayscale luma buffer (`panel.width * panel.height`,
   * 0 = black .. 255 = white) directly into an HMCLOCK 1bpp packed black plane.
   */
  fun packHmClockLuma(
    luma: IntArray,
    panel: PanelSize = PanelSize.P250x128,
    dither: Boolean = false,
  ): ByteArray {
    val width = panel.width
    val height = panel.height
    val stride = (height + 7) / 8
    val black = ByteArray(width * stride) { 0xFF.toByte() }
    val work = if (dither) FloatArray(minOf(luma.size, width * height)) { luma[it].toFloat() } else null

    for (y in 0 until height) {
      for (x in 0 until width) {
        val idx = y * width + x
        if (idx >= luma.size) break
        val isWhite = if (work != null) {
          val old = work[idx].coerceIn(0f, 255f)
          val nv = if (old < 128f) 0f else 255f
          val e = (old - nv) / 8f
          if (x + 1 < width) work[idx + 1] += e
          if (x + 2 < width) work[idx + 2] += e
          if (y + 1 < height) {
            if (x > 0) work[idx + width - 1] += e
            work[idx + width] += e
            if (x + 1 < width) work[idx + width + 1] += e
          }
          if (y + 2 < height) work[idx + width * 2] += e
          nv >= 128f
        } else {
          luma[idx] >= 128
        }
        if (!isWhite) {
          val row = width - 1 - x
          val at = row * stride + (y shr 3)
          if (at in black.indices) {
            black[at] = (black[at].toInt() and (0x80 shr (y and 7)).inv()).toByte()
          }
        }
      }
    }
    return black
  }

  /**
   * HMCLOCK image upload (supports 212x104, 250x128, 296x128).
   *
   * The firmware draws with `ROTATE_3` and uploads the raw framebuffer, so UI
   * pixel `(x, y)` lands at physical row `(rows - 1 - x)`, column `y`, MSB first.
   */
  fun processHmClock(
    source: Bitmap,
    panel: PanelSize = PanelSize.P250x128,
    redEnabled: Boolean,
    crop: Boolean = true,
    rotationDeg: Int = 0,
    zoom: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
    redThreshold: Int = 160,
    dither: Boolean = true,
    contrast: Float = 1f,
    ditherMode: DitherMode = if (dither) DitherMode.ATKINSON else DitherMode.THRESHOLD,
  ): EpdPlanes {
    val fitted = fitToPanel(source, panel, crop, rotationDeg, zoom, panX, panY, contrast = contrast)
    val dithered = when {
      !dither -> fitted
      else -> applyDitherMode(fitted, ditherMode, withRed = redEnabled, redThreshold = redThreshold)
    }
    val width = dithered.width
    val height = dithered.height
    val pixels = IntArray(width * height)
    dithered.getPixels(pixels, 0, width, 0, 0, width, height)

    val rows = panel.width
    val stride = (panel.height + 7) / 8
    val size = rows * stride
    val black = ByteArray(size) { 0xFF.toByte() }
    val red = if (redEnabled) ByteArray(size) { 0x00 } else null
    for (y in 0 until height) {
      for (x in 0 until width) {
        if (x >= rows) break
        val row = rows - 1 - x
        val at = row * stride + (y shr 3)
        if (at !in 0 until size) continue
        val bit = 0x80 shr (y and 7)
        val pixel = pixels[y * width + x]
        if (isRed(pixel, redThreshold)) {
          black[at] = (black[at].toInt() and bit.inv()).toByte()
          red?.set(at, (red[at].toInt() or bit).toByte())
        } else if (luminance(pixel) < 128) {
          black[at] = (black[at].toInt() and bit.inv()).toByte()
        }
      }
    }
    if (dithered !== fitted && !fitted.isRecycled) fitted.recycle()
    return EpdPlanes(black, red)
  }

  fun isRed(pixel: Int, threshold: Int = 160): Boolean {
    val red = Color.red(pixel)
    return red > threshold && red > Color.green(pixel) && red > Color.blue(pixel)
  }

  fun luminance(pixel: Int): Int {
    val red = Color.red(pixel)
    val green = Color.green(pixel)
    val blue = Color.blue(pixel)
    return (0.2126 * red + 0.7152 * green + 0.0722 * blue).roundToInt().coerceIn(0, 255)
  }

  private const val RED = -0x10000 // Color.rgb(255, 0, 0) without JVM stub init
}

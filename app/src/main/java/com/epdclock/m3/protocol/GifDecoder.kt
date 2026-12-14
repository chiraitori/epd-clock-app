package com.epdclock.m3.protocol

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Pure-Kotlin GIF87a/89a decoder so animated GIF frames always composite onto a crisp
 * white background with accurate disposal methods (fixing Android `Movie` black/disposal bugs).
 */
object GifDecoder {

  data class Frame(val bitmap: Bitmap, val delayMs: Int)
  data class RawFrame(val width: Int, val height: Int, val pixels: IntArray, val delayMs: Int)

  private const val WHITE_ARGB = -1
  private const val BLACK_ARGB = -16777216

  fun decode(bytes: ByteArray, maxFrames: Int = 320): List<Frame> =
    decodeRaw(bytes, maxFrames).map { rf ->
      val bmp = Bitmap.createBitmap(rf.width, rf.height, Bitmap.Config.ARGB_8888)
      bmp.setPixels(rf.pixels, 0, rf.width, 0, 0, rf.width, rf.height)
      Frame(bmp, rf.delayMs)
    }

  fun decodeRaw(bytes: ByteArray, maxFrames: Int = 320): List<RawFrame> {
    val out = ArrayList<RawFrame>()
    streamRaw(bytes) { w, h, px, delayMs ->
      out += RawFrame(w, h, px.copyOf(), delayMs)
      out.size < maxFrames
    }
    return out
  }

  /**
   * Streams decoded GIF frames sequentially into [onFrame] using a single reusable pixel buffer.
   * Return `true` from [onFrame] to continue decoding, or `false` to stop early.
   */
  fun streamRaw(
    bytes: ByteArray,
    onFrame: (width: Int, height: Int, pixels: IntArray, delayMs: Int) -> Boolean,
  ) {
    if (bytes.size < 14) return
    val hdr = String(bytes, 0, 6, Charsets.US_ASCII)
    if (hdr != "GIF87a" && hdr != "GIF89a") return

    var pos = 6
    val width = u16(bytes, pos); pos += 2
    val height = u16(bytes, pos); pos += 2
    if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return

    val packed = bytes[pos++].toInt() and 0xFF
    val hasGct = (packed and 0x80) != 0
    val gctSize = 1 shl ((packed and 0x07) + 1)
    pos += 2 // bgColorIndex + pixelAspectRatio

    var gct: IntArray? = null
    if (hasGct) {
      if (pos + gctSize * 3 > bytes.size) return
      gct = readColorTable(bytes, pos, gctSize)
      pos += gctSize * 3
    }

    val canvasPixels = IntArray(width * height) { WHITE_ARGB }
    var prevPixels: IntArray? = null

    var disposal = 0
    var transparentFlag = false
    var transparentIndex = 0
    var delayMs = 100

    while (pos < bytes.size) {
      val block = bytes[pos++].toInt() and 0xFF
      when (block) {
        0x3B -> break // Trailer
        0x21 -> { // Extension
          if (pos >= bytes.size) break
          val label = bytes[pos++].toInt() and 0xFF
          if (label == 0xF9 && pos + 5 <= bytes.size) {
            val blockSize = bytes[pos++].toInt() and 0xFF
            if (blockSize >= 4 && pos + blockSize <= bytes.size) {
              val flags = bytes[pos].toInt() and 0xFF
              disposal = (flags shr 2) and 0x07
              transparentFlag = (flags and 0x01) != 0
              val cs = u16(bytes, pos + 1)
              delayMs = if (cs > 1) cs * 10 else 100
              transparentIndex = bytes[pos + 3].toInt() and 0xFF
              pos += blockSize
            }
            if (pos < bytes.size && (bytes[pos++].toInt() and 0xFF) != 0) {
              pos = skipSubBlocks(bytes, pos - 1)
            }
          } else {
            pos = skipSubBlocks(bytes, pos)
          }
        }
        0x2C -> { // Image Descriptor
          if (pos + 9 > bytes.size) break
          val ix = u16(bytes, pos); pos += 2
          val iy = u16(bytes, pos); pos += 2
          val iw = u16(bytes, pos); pos += 2
          val ih = u16(bytes, pos); pos += 2
          val lp = bytes[pos++].toInt() and 0xFF
          val hasLct = (lp and 0x80) != 0
          val interlaced = (lp and 0x40) != 0
          val lctSize = 1 shl ((lp and 0x07) + 1)

          val ct = if (hasLct) {
            if (pos + lctSize * 3 > bytes.size) break
            val t = readColorTable(bytes, pos, lctSize)
            pos += lctSize * 3
            t
          } else {
            gct ?: IntArray(256) { BLACK_ARGB }
          }

          if (pos >= bytes.size) break
          val minCodeSize = bytes[pos++].toInt() and 0xFF
          val (lzwData, nextPos) = readSubBlocks(bytes, pos)
          pos = nextPos

          if (disposal == 3) {
            prevPixels = canvasPixels.copyOf()
          }

          val indices = decodeLzw(lzwData, minCodeSize, iw * ih)
          blitFrame(
            canvasPixels, width, height,
            indices, ix, iy, iw, ih, interlaced,
            ct, transparentFlag, transparentIndex,
          )

          val keepGoing = onFrame(width, height, canvasPixels, delayMs)

          when (disposal) {
            2 -> clearRect(canvasPixels, width, height, ix, iy, iw, ih, WHITE_ARGB)
            3 -> if (prevPixels != null) prevPixels.copyInto(canvasPixels)
          }

          disposal = 0
          transparentFlag = false
          transparentIndex = 0
          delayMs = 100
          if (!keepGoing) break
        }
        else -> break
      }
    }
  }

  private fun u16(b: ByteArray, o: Int): Int =
    (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

  private fun readColorTable(b: ByteArray, off: Int, count: Int): IntArray {
    val out = IntArray(count)
    var p = off
    for (i in 0 until count) {
      val r = b[p].toInt() and 0xFF
      val g = b[p + 1].toInt() and 0xFF
      val bl = b[p + 2].toInt() and 0xFF
      out[i] = BLACK_ARGB or (r shl 16) or (g shl 8) or bl
      p += 3
    }
    return out
  }

  private fun skipSubBlocks(b: ByteArray, start: Int): Int {
    var p = start
    while (p < b.size) {
      val sz = b[p++].toInt() and 0xFF
      if (sz == 0) break
      p = minOf(b.size, p + sz)
    }
    return p
  }

  private fun readSubBlocks(b: ByteArray, start: Int): Pair<ByteArray, Int> {
    var p = start
    val chunks = ArrayList<ByteArray>()
    var total = 0
    while (p < b.size) {
      val sz = b[p++].toInt() and 0xFF
      if (sz == 0) break
      val take = minOf(sz, b.size - p)
      chunks += b.copyOfRange(p, p + take)
      total += take
      p += take
    }
    val out = ByteArray(total)
    var dst = 0
    for (c in chunks) {
      c.copyInto(out, dst)
      dst += c.size
    }
    return out to p
  }

  private fun clearRect(px: IntArray, cw: Int, ch: Int, x: Int, y: Int, w: Int, h: Int, color: Int) {
    val x0 = x.coerceIn(0, cw)
    val y0 = y.coerceIn(0, ch)
    val x1 = (x + w).coerceIn(0, cw)
    val y1 = (y + h).coerceIn(0, ch)
    for (row in y0 until y1) {
      val base = row * cw
      for (col in x0 until x1) px[base + col] = color
    }
  }

  private fun blitFrame(
    dst: IntArray, cw: Int, ch: Int,
    src: ByteArray, ix: Int, iy: Int, iw: Int, ih: Int, interlaced: Boolean,
    ct: IntArray, trans: Boolean, transIdx: Int,
  ) {
    var pass = 1
    var inc = if (interlaced) 8 else 1
    var row = 0
    for (sy in 0 until ih) {
      var dy = sy
      if (interlaced) {
        if (row >= ih) {
          pass++
          when (pass) {
            2 -> { row = 4; inc = 8 }
            3 -> { row = 2; inc = 4 }
            4 -> { row = 1; inc = 2 }
          }
        }
        dy = row
        row += inc
      }
      val cy = iy + dy
      if (cy !in 0 until ch) continue
      val dstRow = cy * cw
      val srcRow = sy * iw
      for (sx in 0 until iw) {
        val cx = ix + sx
        if (cx !in 0 until cw) continue
        val idx = srcRow + sx
        if (idx >= src.size) continue
        val cidx = src[idx].toInt() and 0xFF
        if (trans && cidx == transIdx) continue
        if (cidx < ct.size) dst[dstRow + cx] = ct[cidx]
      }
    }
  }

  private fun decodeLzw(data: ByteArray, minCodeSize: Int, outSize: Int): ByteArray {
    val pixels = ByteArray(outSize)
    if (outSize == 0 || minCodeSize < 2 || minCodeSize > 11) return pixels
    val clearCode = 1 shl minCodeSize
    val eoiCode = clearCode + 1
    val prefix = IntArray(4096)
    val suffix = ByteArray(4096)
    val stack = ByteArray(4097)

    var codeSize = minCodeSize + 1
    var codeMask = (1 shl codeSize) - 1
    var available = clearCode + 2
    var oldCode = -1
    var firstChar = 0

    for (c in 0 until clearCode) {
      prefix[c] = 0
      suffix[c] = c.toByte()
    }

    var bitBuf = 0
    var bitCount = 0
    var bytePos = 0
    var outPos = 0
    var sp = 0

    while (outPos < outSize) {
      while (bitCount < codeSize) {
        if (bytePos >= data.size) break
        bitBuf = bitBuf or ((data[bytePos++].toInt() and 0xFF) shl bitCount)
        bitCount += 8
      }
      if (bitCount < codeSize) break
      val code = bitBuf and codeMask
      bitBuf = bitBuf ushr codeSize
      bitCount -= codeSize

      if (code == clearCode) {
        codeSize = minCodeSize + 1
        codeMask = (1 shl codeSize) - 1
        available = clearCode + 2
        oldCode = -1
        continue
      }
      if (code == eoiCode) break
      if (oldCode == -1) {
        pixels[outPos++] = suffix[code]
        oldCode = code
        firstChar = code
        continue
      }

      var inCode = code
      if (code >= available) {
        stack[sp++] = firstChar.toByte()
        inCode = oldCode
      }
      var c = inCode
      while (c >= clearCode && sp < stack.size - 1) {
        stack[sp++] = suffix[c]
        c = prefix[c]
      }
      firstChar = suffix[c].toInt() and 0xFF
      stack[sp++] = firstChar.toByte()

      if (available < 4096) {
        prefix[available] = oldCode
        suffix[available] = firstChar.toByte()
        available++
        if ((available and codeMask) == 0 && available < 4096) {
          codeSize++
          codeMask = (1 shl codeSize) - 1
        }
      }
      oldCode = code
      while (sp > 0 && outPos < outSize) {
        pixels[outPos++] = stack[--sp]
      }
      sp = 0
    }
    return pixels
  }
}

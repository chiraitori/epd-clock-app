package com.epdclock.m3.protocol

import android.content.Context
import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.epdclock.m3.ble.PanelSize
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.max
import kotlin.math.min

/**
 * Hardware-accelerated sequential video decoder (`MP4`/`WEBM`/`MKV`) that reads
 * decoded YUV luma (`planes[0]`) directly into 1bpp HMCLOCK framebuffers with
 * minimal heap allocation, emitting frames as they decode for zero-wait BLE streaming.
 */
object VideoDecoder {

  /** Reads total video duration in milliseconds, or `0L` if unavailable. */
  fun probeDurationMs(context: Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(context, uri)
      retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (_: Throwable) {
      0L
    } finally {
      runCatching { retriever.release() }
    }
  }

  /**
   * Sequentially decodes [uri] sampled every [stepMs] and emits each packed
   * 1bpp BW plane via [onFrame]. Falls back to [MediaMetadataRetriever] if the
   * hardware codec does not expose raw `Image` buffers.
   */
  suspend fun streamPackedFrames(
    context: Context,
    uri: Uri,
    panel: PanelSize,
    stepMs: Long,
    dither: Boolean,
    crop: Boolean,
    maxFrames: Int = 3600,
    onFrame: suspend (plane: ByteArray, timestampMs: Long) -> Unit,
  ): Int {
    val decoded = runCatching {
      streamWithMediaCodec(context, uri, panel, stepMs, dither, crop, maxFrames, onFrame)
    }.getOrNull()
    if (decoded != null && decoded > 0) return decoded
    return streamWithRetriever(context, uri, panel, stepMs, dither, crop, maxFrames, onFrame)
  }

  private suspend fun streamWithMediaCodec(
    context: Context,
    uri: Uri,
    panel: PanelSize,
    stepMs: Long,
    dither: Boolean,
    crop: Boolean,
    maxFrames: Int,
    onFrame: suspend (ByteArray, Long) -> Unit,
  ): Int {
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    try {
      extractor.setDataSource(context, uri, null)
      var trackIdx = -1
      var trackFormat: MediaFormat? = null
      for (i in 0 until extractor.trackCount) {
        val fmt = extractor.getTrackFormat(i)
        val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
        if (mime.startsWith("video/")) {
          trackIdx = i
          trackFormat = fmt
          break
        }
      }
      if (trackIdx < 0 || trackFormat == null) return 0

      val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return 0
      val rotation = if (trackFormat.containsKey(MediaFormat.KEY_ROTATION)) {
        ((trackFormat.getInteger(MediaFormat.KEY_ROTATION) % 360) + 360) % 360
      } else {
        0
      }

      extractor.selectTrack(trackIdx)
      codec = MediaCodec.createDecoderByType(mime)
      codec.configure(trackFormat, null, null, 0)
      codec.start()

      val info = MediaCodec.BufferInfo()
      val lumaBuf = IntArray(panel.width * panel.height)
      val stepUs = stepMs.coerceAtLeast(50L) * 1000L
      var nextSampleUs = 0L
      var emitted = 0
      var inputDone = false
      var outputDone = false
      var imageUnsupported = false
      var drainStalls = 0

      while (!outputDone && emitted < maxFrames) {
        coroutineContext.ensureActive()

        if (!inputDone) {
          val inIdx = codec.dequeueInputBuffer(5_000L)
          if (inIdx >= 0) {
            val inBuf = codec.getInputBuffer(inIdx)
            val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
            if (sampleSize < 0) {
              codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
              extractor.advance()
            }
          }
        }

        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
        if (outIdx >= 0) {
          drainStalls = 0
          if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
            outputDone = true
          }
          val ptsUs = info.presentationTimeUs
          val shouldKeep = info.size > 0 && ptsUs >= nextSampleUs
          if (shouldKeep) {
            val image = codec.getOutputImage(outIdx)
            if (image == null) {
              codec.releaseOutputBuffer(outIdx, false)
              imageUnsupported = true
              break
            }
            try {
              fillLumaFromYPlane(image, rotation, panel.width, panel.height, crop, lumaBuf)
            } finally {
              image.close()
            }
            codec.releaseOutputBuffer(outIdx, false)
            val packed = ImageProcessor.packHmClockLuma(lumaBuf, panel, dither = dither)
            onFrame(packed, ptsUs / 1000L)
            emitted++
            nextSampleUs = ptsUs + stepUs
          } else {
            codec.releaseOutputBuffer(outIdx, false)
          }
        } else if (inputDone && outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
          if (++drainStalls > 200) break
        }
      }
      return if (imageUnsupported && emitted == 0) 0 else emitted
    } finally {
      runCatching { codec?.stop() }
      runCatching { codec?.release() }
      runCatching { extractor.release() }
    }
  }

  private suspend fun streamWithRetriever(
    context: Context,
    uri: Uri,
    panel: PanelSize,
    stepMs: Long,
    dither: Boolean,
    crop: Boolean,
    maxFrames: Int,
    onFrame: suspend (ByteArray, Long) -> Unit,
  ): Int {
    val retriever = MediaMetadataRetriever()
    try {
      retriever.setDataSource(context, uri)
      val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      if (durationMs <= 0L) return 0
      var tMs = 0L
      var emitted = 0
      val safeStep = stepMs.coerceAtLeast(80L)
      while (tMs <= durationMs && emitted < maxFrames) {
        coroutineContext.ensureActive()
        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
          retriever.getScaledFrameAtTime(
            tMs * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST,
            panel.width,
            panel.height,
          )
        } else {
          @Suppress("DEPRECATION")
          retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
        }
        if (bmp != null) {
          try {
            val plane = ImageProcessor.processHmClock(bmp, panel, redEnabled = false, crop = crop, dither = dither).black
            onFrame(plane, tMs)
            emitted++
          } finally {
            if (!bmp.isRecycled) bmp.recycle()
          }
        }
        tMs += safeStep
      }
      return emitted
    } finally {
      runCatching { retriever.release() }
    }
  }

  private fun fillLumaFromYPlane(
    image: Image,
    rotationDeg: Int,
    dstW: Int,
    dstH: Int,
    crop: Boolean,
    out: IntArray,
  ) {
    val rect = image.cropRect
    val cw = rect.width().coerceAtLeast(1)
    val ch = rect.height().coerceAtLeast(1)
    val plane = image.planes[0]
    val buf = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride

    val dispW = if (rotationDeg == 90 || rotationDeg == 270) ch else cw
    val dispH = if (rotationDeg == 90 || rotationDeg == 270) cw else ch

    val scale = if (crop) {
      max(dstW.toFloat() / dispW, dstH.toFloat() / dispH)
    } else {
      min(dstW.toFloat() / dispW, dstH.toFloat() / dispH)
    }
    val scaledW = dispW * scale
    val scaledH = dispH * scale
    val offX = (dstW - scaledW) / 2f
    val offY = (dstH - scaledH) / 2f

    for (dy in 0 until dstH) {
      val vy = ((dy - offY) / scale)
      if (vy < 0f || vy >= dispH) {
        val base = dy * dstW
        for (dx in 0 until dstW) out[base + dx] = 255
        continue
      }
      for (dx in 0 until dstW) {
        val vx = ((dx - offX) / scale)
        if (vx < 0f || vx >= dispW) {
          out[dy * dstW + dx] = 255
          continue
        }
        val ix = vx.toInt().coerceIn(0, dispW - 1)
        val iy = vy.toInt().coerceIn(0, dispH - 1)
        val (sx, sy) = when (rotationDeg) {
          90 -> iy to (ch - 1 - ix)
          180 -> (cw - 1 - ix) to (ch - 1 - iy)
          270 -> (cw - 1 - iy) to ix
          else -> ix to iy
        }
        val rawIdx = (rect.top + sy) * rowStride + (rect.left + sx) * pixelStride
        val rawY = if (rawIdx in 0 until buf.limit()) (buf.get(rawIdx).toInt() and 0xFF) else 255
        // Stretch standard limited-range YUV [16..235] cleanly to [0..255] so black/white thresholds stay crisp.
        out[dy * dstW + dx] = ((rawY - 16) * 255 / 219).coerceIn(0, 255)
      }
    }
  }
}

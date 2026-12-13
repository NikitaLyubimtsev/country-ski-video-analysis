package com.skicoach.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Надёжная нормализация короткого фрагмента: кадры декодируются через
 * MediaMetadataRetriever, физически поворачиваются, масштабируются до 960p
 * и кодируются в H.264 с rotation=0.
 *
 * Это не зависит от того, как конкретный плеер трактует матрицу tkhd,
 * и даёт одинаковый результат для одного и того же спортсмена на разных
 * видео. Звук не сохраняется — для анализа техники он не нужен.
 */
object FrameNormalizer {

    suspend fun normalize(
        source: File,
        output: File,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int,
        onProgress: (Float) -> Unit,
    ): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var success = false
        try {
            retriever.setDataSource(source.absolutePath)
            val rawWidth = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: return@withContext false
            val rawHeight = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: return@withContext false
            if (rawWidth <= 0 || rawHeight <= 0 || endMs <= startMs) return@withContext false

            val rotation = ((rotationDegrees % 360) + 360) % 360
            val quarterTurn = rotation == 90 || rotation == 270
            val targetHeight = 960
            val outHeight = targetHeight
            val outWidth = if (quarterTurn) {
                even(targetHeight * rawHeight / rawWidth)
            } else {
                even(targetHeight * rawWidth / rawHeight)
            }
            // Кадр декодируем в «сырой» ориентации, затем поворачиваем.
            val decodeWidth = if (quarterTurn) outHeight else outWidth
            val decodeHeight = if (quarterTurn) outWidth else outHeight

            val duration = endMs - startMs
            val frameCount = (duration / 1000f * 30f).roundToInt().coerceAtLeast(1)
            val frameIntervalMs = duration.toFloat() / frameCount

            val colorFormat = chooseColorFormat()
            if (colorFormat == 0) return@withContext false

            val format = MediaFormat.createVideoFormat("video/avc", outWidth, outHeight).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    colorFormat,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val encoder = MediaCodec.createEncoderByType("video/avc")
            codec = encoder
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer.setOrientationHint(0)

            val info = MediaCodec.BufferInfo()
            var outputTrack = -1

            fun drain(endOfStream: Boolean) {
                while (true) {
                    val index = encoder.dequeueOutputBuffer(info, 10_000)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            outputTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        index >= 0 -> {
                            val buffer = encoder.getOutputBuffer(index)
                            if (buffer != null && info.size > 0 && outputTrack >= 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                muxer.writeSampleData(outputTrack, buffer, info)
                            }
                            encoder.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                        else -> {
                            if (endOfStream) continue else return
                        }
                    }
                }
            }

            var frameIndex = 0
            while (frameIndex < frameCount) {
                val tMs = startMs + (frameIndex * frameIntervalMs).toLong()
                val raw = retriever.getScaledFrameAtTime(
                    tMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    decodeWidth,
                    decodeHeight,
                ) ?: break
                val upright = if (rotation == 0) {
                    raw
                } else {
                    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                        .also { raw.recycle() }
                }
                val inputIndex = encoder.dequeueInputBuffer(10_000)
                if (inputIndex >= 0) {
                    val input = encoder.getInputBuffer(inputIndex)
                    if (input == null) {
                        upright.recycle()
                        break
                    }
                    if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) {
                        val image = encoder.getInputImage(inputIndex)
                        if (image == null) {
                            upright.recycle()
                            break
                        }
                        fillImage(image, upright)
                        image.close()
                        input.clear()
                        encoder.queueInputBuffer(inputIndex, 0, input.capacity(), frameIndex * 1_000_000L / 30L, 0)
                    } else {
                        val yuv = argbToYuv(upright, colorFormat)
                        if (yuv == null) {
                            upright.recycle()
                            break
                        }
                        input.clear()
                        input.put(yuv)
                        encoder.queueInputBuffer(inputIndex, 0, yuv.size, frameIndex * 1_000_000L / 30L, 0)
                    }
                    upright.recycle()
                } else {
                    upright.recycle()
                }
                drain(endOfStream = false)
                frameIndex++
                onProgress(frameIndex.toFloat() / frameCount)
            }

            val eosIndex = encoder.dequeueInputBuffer(10_000)
            if (eosIndex >= 0) {
                encoder.queueInputBuffer(
                    eosIndex,
                    0,
                    0,
                    frameCount * 1_000_000L / 30L,
                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                )
            }
            drain(endOfStream = true)
            success = frameIndex > 0
        } catch (e: Exception) {
            Log.w("FrameNormalizer", "normalize failed: ${e.message}", e)
            success = false
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { retriever.release() }
            if (!success) runCatching { output.delete() }
        }
        success
    }

    private fun even(value: Int): Int {
        val v = value.coerceAtLeast(2)
        return if (v % 2 == 0) v else v - 1
    }

    private fun chooseColorFormat(): Int {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val encoder = list.codecInfos.firstOrNull { info ->
            info.isEncoder && info.supportedTypes.any { it.equals("video/avc", ignoreCase = true) }
        } ?: return 0
        val formats = runCatching {
            encoder.getCapabilitiesForType("video/avc").colorFormats
        }.getOrDefault(IntArray(0))
        // Большинство аппаратных/софтовых энкодеров ждут NV12 (semi-planar).
        // Flexible даёт доступ к Image с правильными rowStride/pixelStride —
        // это единственный надёжный способ не получить цветные полосы.
        val chosen = when {
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            else -> 0
        }
        Log.d("FrameNormalizer", "colorFormats=${formats.joinToString()} chosen=$chosen")
        return chosen
    }

    private fun fillImage(image: Image, bitmap: Bitmap) {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        for (row in 0 until height) {
            val base = row * yPlane.rowStride
            for (col in 0 until width) {
                val color = pixels[row * width + col]
                val r = (color shr 16) and 0xFF
                val g = (color shr 8) and 0xFF
                val b = color and 0xFF
                val y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yPlane.buffer.put(base + col * yPlane.pixelStride, y.coerceIn(0, 255).toByte())
            }
        }
        for (row in 0 until height step 2) {
            val uBase = (row / 2) * uPlane.rowStride
            val vBase = (row / 2) * vPlane.rowStride
            for (col in 0 until width step 2) {
                var uSum = 0
                var vSum = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val color = pixels[(row + dy) * width + (col + dx)]
                        val r = (color shr 16) and 0xFF
                        val g = (color shr 8) and 0xFF
                        val b = color and 0xFF
                        uSum += ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                        vSum += ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    }
                }
                val u = (uSum / 4).coerceIn(0, 255).toByte()
                val v = (vSum / 4).coerceIn(0, 255).toByte()
                uPlane.buffer.put(uBase + (col / 2) * uPlane.pixelStride, u)
                vPlane.buffer.put(vBase + (col / 2) * vPlane.pixelStride, v)
            }
        }
    }

    private fun argbToYuv(bitmap: Bitmap, colorFormat: Int): ByteArray? {
        val width = bitmap.width
        val height = bitmap.height
        if (width % 2 != 0 || height % 2 != 0) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val ySize = width * height
        val uvSize = ySize / 4
        val yPlane = ByteArray(ySize)
        val uPlane = ByteArray(uvSize)
        val vPlane = ByteArray(uvSize)

        for (index in pixels.indices) {
            val color = pixels[index]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            yPlane[index] = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte()
        }
        val uvWidth = width / 2
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                var uSum = 0
                var vSum = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val color = pixels[(y + dy) * width + (x + dx)]
                        val r = (color shr 16) and 0xFF
                        val g = (color shr 8) and 0xFF
                        val b = color and 0xFF
                        uSum += ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                        vSum += ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    }
                }
                val uvIndex = (y / 2) * uvWidth + (x / 2)
                uPlane[uvIndex] = (uSum / 4).toByte()
                vPlane[uvIndex] = (vSum / 4).toByte()
            }
        }

        val semiPlanar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        return if (semiPlanar) {
            val out = ByteArray(ySize + uvSize * 2)
            yPlane.copyInto(out, 0)
            var index = ySize
            for (i in 0 until uvSize) {
                out[index++] = uPlane[i]
                out[index++] = vPlane[i]
            }
            out
        } else {
            val out = ByteArray(ySize + uvSize * 2)
            yPlane.copyInto(out, 0)
            uPlane.copyInto(out, ySize)
            vPlane.copyInto(out, ySize + uvSize)
            out
        }
    }
}

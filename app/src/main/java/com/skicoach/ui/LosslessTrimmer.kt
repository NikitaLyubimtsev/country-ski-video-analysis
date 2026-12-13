package com.skicoach.ui

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.util.Log
import com.skicoach.analysis.Mp4Rotation
import java.io.File
import java.nio.ByteBuffer

/**
 * Обрезка без перекодирования: копирует уже сжатые сэмплы из исходного
 * контейнера в новый MP4 и сохраняет ориентацию через setOrientationHint.
 *
 * Media3 Transformer перекодирует кадры и иногда теряет/дважды применяет
 * rotation — после такой обрезки видео «разворачивалось». Lossless-путь
 * не трогает пиксели и метаданные поворота, поэтому ориентация остаётся
 * такой же, как у исходника.
 *
 * Начало выравнивается по предыдущему ключевому кадру (обычно 1–2 секунды
 * раньше выбранной точки): иначе первые кадры не декодируются.
 */
object LosslessTrimmer {

    fun trim(
        source: File,
        output: File,
        startMs: Long,
        endMs: Long,
        rotationAdjustment: Int = 0,
    ): Boolean {
        if (!source.exists() || endMs <= startMs) return false
        if (trimInternal(source, output, startMs, endMs, includeAudio = true, rotationAdjustment)) {
            return true
        }
        // Часть телефонов пишет аудио в кодеке, который MediaMuxer не принимает.
        // Для анализа звук не нужен — повторяем без звуковой дорожки, чтобы
        // не уходить в перекодирующий Transformer и не терять ориентацию.
        Log.w("LosslessTrim", "retry without audio")
        return trimInternal(source, output, startMs, endMs, includeAudio = false, rotationAdjustment)
    }

    /**
     * Приводит ориентацию уже готового файла к ориентации исходника.
     * Нужен только для запасного пути через Transformer: если перекодировщик
     * потерял rotation, возвращаем его без повторного кодирования.
     */
    fun normalizeOrientation(
        source: File,
        target: File,
        rotationAdjustment: Int = 0,
    ): Boolean {
        return try {
            val sourceRotation = normalizeDegrees(readRotation(source) + rotationAdjustment)
            val targetRotation = readRotation(target)
            val sourceSize = readSize(source)
            val targetSize = readSize(target)
            if (sourceSize == null || targetSize == null) return targetRotation == sourceRotation
            val swapped = sourceSize.first != sourceSize.second &&
                targetSize.first == sourceSize.second &&
                targetSize.second == sourceSize.first
            // Если пиксели перекодировщик уже развернул, метаданные должны быть 0.
            // Если размеры те же — должны совпадать с исходным поворотом.
            val expected = if (swapped) 0 else sourceRotation
            if (targetRotation == expected) return true
            Log.d(
                "LosslessTrim",
                "normalize rotation ${targetRotation} -> $expected " +
                    "(source $sourceRotation, ${sourceSize.first}x${sourceSize.second})",
            )
            val temp = File(target.parentFile, "${target.name}.rot")
            if (remux(target, temp, expected)) {
                if (target.delete()) temp.renameTo(target) else false
            } else {
                temp.delete()
                false
            }
        } catch (e: Exception) {
            Log.w("LosslessTrim", "normalize failed: ${e.message}", e)
            false
        }
    }

    private fun trimInternal(
        source: File,
        output: File,
        startMs: Long,
        endMs: Long,
        includeAudio: Boolean,
        rotationAdjustment: Int,
    ): Boolean {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var success = false
        try {
            extractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            var videoTrack = -1
            var audioTrack = -1
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
                when {
                    mime.startsWith("video/") && videoTrack < 0 -> videoTrack = index
                    mime.startsWith("audio/") && audioTrack < 0 && includeAudio -> audioTrack = index
                }
            }
            if (videoTrack < 0) return false

            val startUs = startMs * 1000L
            val endUs = endMs * 1000L
            extractor.selectTrack(videoTrack)
            if (audioTrack >= 0) extractor.selectTrack(audioTrack)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val actualStartUs = extractor.sampleTime
            if (actualStartUs < 0L || actualStartUs > endUs) return false

            val rotation = normalizeDegrees(readRotation(source) + rotationAdjustment)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val videoOut = muxer.addTrack(extractor.getTrackFormat(videoTrack))
            val audioOut = if (audioTrack >= 0) {
                muxer.addTrack(extractor.getTrackFormat(audioTrack))
            } else {
                -1
            }
            muxer.setOrientationHint(rotation)
            muxer.start()
            muxerStarted = true

            // Ключевой кадр 4K/120fps может быть больше 16 МБ.
            val buffer = ByteBuffer.allocateDirect(
                maxOf(32 * 1024 * 1024, maxInputSize(extractor, videoTrack) * 2)
            )
            val info = MediaCodec.BufferInfo()
            var videoSamples = 0

            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs < 0L || timeUs > endUs) break
                val track = extractor.sampleTrackIndex
                info.set(
                    0,
                    size,
                    (timeUs - actualStartUs).coerceAtLeast(0L),
                    extractor.sampleFlags,
                )
                when (track) {
                    videoTrack -> {
                        muxer.writeSampleData(videoOut, buffer, info)
                        videoSamples++
                    }
                    audioTrack -> if (audioOut >= 0) {
                        muxer.writeSampleData(audioOut, buffer, info)
                    }
                }
                extractor.advance()
            }
            success = videoSamples > 0
        } catch (e: Exception) {
            Log.w("LosslessTrim", "trim failed: ${e.message}", e)
            success = false
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            if (!success) {
                runCatching { output.delete() }
            }
        }
        return success
    }

    /** Полный ремукс без изменения временных меток, с нужным orientation hint. */
    private fun remux(source: File, output: File, rotation: Int): Boolean {
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var started = false
        var success = false
        try {
            extractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            if (extractor.trackCount == 0) return false
            val trackMap = LinkedHashMap<Int, Int>()
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                extractor.selectTrack(index)
                trackMap[index] = muxer.addTrack(extractor.getTrackFormat(index))
            }
            if (trackMap.isEmpty()) return false
            muxer.setOrientationHint(rotation)
            muxer.start()
            started = true

            val buffer = ByteBuffer.allocateDirect(32 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val outTrack = trackMap[extractor.sampleTrackIndex] ?: break
                info.set(0, size, extractor.sampleTime.coerceAtLeast(0L), extractor.sampleFlags)
                muxer.writeSampleData(outTrack, buffer, info)
                extractor.advance()
            }
            success = true
        } catch (e: Exception) {
            Log.w("LosslessTrim", "remux failed: ${e.message}", e)
            success = false
        } finally {
            if (started) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            if (!success) runCatching { output.delete() }
        }
        return success
    }

    private fun readRotation(file: File): Int {
        // Матрица tkhd — источник истины. MediaMetadataRetriever на OnePlus
        // для HEVC+Dolby Vision может вернуть 90 вместо реальных 270.
        val fromTkhd = Mp4Rotation.displayRotation(file)
        if (fromTkhd != 0) return fromTkhd

        val retriever = MediaMetadataRetriever()
        val fromRetriever = try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
        if (fromRetriever != 0) return normalizeDegrees(fromRetriever)

        // На части контейнеров поворот лежит в матрице трека, а не в
        // отдельном теге, который отдаёт MediaMetadataRetriever.
        var extractor: MediaExtractor? = null
        val fromExtractor = try {
            extractor = MediaExtractor().apply { setDataSource(file.absolutePath) }
            var rotation = 0
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (!format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) continue
                if (format.containsKey("rotation-degrees")) {
                    rotation = format.getInteger("rotation-degrees")
                }
            }
            normalizeDegrees(rotation)
        } catch (e: Exception) {
            0
        } finally {
            runCatching { extractor?.release() }
        }
        return fromExtractor
    }

    private fun normalizeDegrees(value: Int): Int {
        val normalized = value % 360
        return if (normalized < 0) normalized + 360 else normalized
    }

    private fun maxInputSize(extractor: MediaExtractor, track: Int): Int {
        return runCatching {
            val format = extractor.getTrackFormat(track)
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else {
                0
            }
        }.getOrDefault(0)
    }

    private fun readSize(file: File): Pair<Int, Int>? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (width > 0 && height > 0) width to height else null
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}

package com.skicoach.ui

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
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
    ): Boolean {
        if (!source.exists() || endMs <= startMs) return false
        var extractor: MediaExtractor? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var success = false
        try {
            extractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            var videoTrack = -1
            var audioTrack = -1
            for (index in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(index).getString(MediaFormatMime) ?: continue
                when {
                    mime.startsWith("video/") && videoTrack < 0 -> videoTrack = index
                    mime.startsWith("audio/") && audioTrack < 0 -> audioTrack = index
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

            val rotation = readRotation(source)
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

            val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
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

    private fun readRotation(file: File): Int {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
        } catch (e: Exception) {
            0
        } finally {
            runCatching { retriever.release() }
        }
    }

    private const val MediaFormatMime = "mime"
}

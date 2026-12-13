package com.skicoach.analysis

import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Поворот из матрицы tkhd внутри MP4/MOV.
 *
 * Android MediaMetadataRetriever и MediaExtractor иногда не отдают rotation
 * для файлов OnePlus/Oppo с HEVC + Dolby Vision, хотя матрица в контейнере
 * есть. Читаем её сами, чтобы не потерять ориентацию при обрезке.
 */
object Mp4Rotation {

    fun displayRotation(file: File): Int {
        if (!file.exists()) return 0
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                findTkhd(raf, 0L, raf.length(), 0)
            }
        }.getOrDefault(0)
    }

    private fun findTkhd(
        raf: RandomAccessFile,
        start: Long,
        end: Long,
        depth: Int,
    ): Int {
        if (depth > 8) return 0
        var position = start
        while (position + 8 <= end) {
            raf.seek(position)
            val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4).also { raf.readFully(it) }.toString(Charsets.US_ASCII)
            var header = 8L
            val size = when (size32) {
                1L -> {
                    header = 16L
                    raf.readLong()
                }
                0L -> end - position
                else -> size32
            }
            if (size < header || position + size > end) return 0
            val body = position + header

            if (type == "moov" || type == "trak" || type == "mdia") {
                val nested = findTkhd(raf, body, position + size, depth + 1)
                if (nested != 0) return nested
            }
            if (type == "tkhd") {
                val rotation = readTkhdRotation(raf, body)
                if (rotation != 0) return rotation
            }
            position += size
        }
        return 0
    }

    private fun readTkhdRotation(raf: RandomAccessFile, body: Long): Int {
        raf.seek(body)
        val version = raf.readUnsignedByte()
        val matrixOffset = if (version == 1) 52L else 40L
        raf.seek(body + matrixOffset)
        val a = raf.readInt() / 65536.0
        val b = raf.readInt() / 65536.0
        // c и d не нужны для угла, но пропускаем их корректно.
        raf.readInt()
        raf.readInt()
        val angle = Math.toDegrees(atan2(b, a)).roundToInt()
        if (abs(angle) !in 1..179) return 0
        val rounded = ((angle + 45) / 90) * 90
        val hint = normalize(rounded)
        return if (hint % 90 == 0) hint else 0
    }

    private fun normalize(value: Int): Int {
        val normalized = value % 360
        return if (normalized < 0) normalized + 360 else normalized
    }
}

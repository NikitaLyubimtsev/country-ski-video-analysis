package com.skicoach.analysis

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Компактное описание внешнего вида спортсмена: нормированная RGB-гистограмма
 * области тела. Нужна, чтобы при обгоне/пересечении не «перескочить» на
 * другого человека в такой же одежде.
 */
class Appearance private constructor(private val bins: FloatArray) {

    fun similarity(other: Appearance?): Float {
        if (other == null || other.bins.size != bins.size) return 0.5f
        var intersection = 0f
        for (index in bins.indices) {
            intersection += min(bins[index], other.bins[index])
        }
        return intersection.coerceIn(0f, 1f)
    }

    fun blended(other: Appearance?, weight: Float): Appearance {
        if (other == null) return this
        val w = weight.coerceIn(0f, 1f)
        val merged = FloatArray(bins.size) { index ->
            bins[index] * (1f - w) + other.bins[index] * w
        }
        return Appearance(merged)
    }

    companion object {
        private const val COLOR_LEVELS = 4
        private const val BIN_COUNT = COLOR_LEVELS * COLOR_LEVELS * COLOR_LEVELS

        fun fromBitmap(bitmap: Bitmap, bbox: BBox): Appearance? {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 8 || height <= 8) return null

            // Берём центр рамки: фон и палки по краям меньше влияют.
            val insetX = bbox.width * 0.18f
            val insetY = bbox.height * 0.08f
            val left = ((bbox.left + insetX) * width).toInt().coerceIn(0, width - 1)
            val right = ((bbox.right - insetX) * width).toInt().coerceIn(left + 1, width)
            val top = ((bbox.top + insetY) * height).toInt().coerceIn(0, height - 1)
            val bottom = ((bbox.bottom - insetY) * height).toInt().coerceIn(top + 1, height)
            val cropWidth = right - left
            val cropHeight = bottom - top
            if (cropWidth < 6 || cropHeight < 6) {
                // Для совсем маленького спортсмена берём всю рамку, а не центр.
                val fallbackLeft = (bbox.left * width).toInt().coerceIn(0, width - 1)
                val fallbackTop = (bbox.top * height).toInt().coerceIn(0, height - 1)
                val fallbackRight = (bbox.right * width).toInt().coerceAtLeast(fallbackLeft + 1).coerceAtMost(width)
                val fallbackBottom = (bbox.bottom * height).toInt().coerceAtLeast(fallbackTop + 1).coerceAtMost(height)
                if (fallbackRight - fallbackLeft < 4 || fallbackBottom - fallbackTop < 4) return null
                return fromBitmapRegion(bitmap, fallbackLeft, fallbackTop, fallbackRight, fallbackBottom)
            }

            return fromBitmapRegion(bitmap, left, top, right, bottom)
        }

        private fun fromBitmapRegion(
            bitmap: Bitmap,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
        ): Appearance? {
            val cropWidth = right - left
            val cropHeight = bottom - top
            if (cropWidth < 4 || cropHeight < 4) return null
            val pixels = IntArray(cropWidth * cropHeight)
            bitmap.getPixels(pixels, 0, cropWidth, left, top, cropWidth, cropHeight)
            val histogram = FloatArray(BIN_COUNT)
            var count = 0
            for (pixel in pixels) {
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val ri = (r * COLOR_LEVELS / 256).coerceIn(0, COLOR_LEVELS - 1)
                val gi = (g * COLOR_LEVELS / 256).coerceIn(0, COLOR_LEVELS - 1)
                val bi = (b * COLOR_LEVELS / 256).coerceIn(0, COLOR_LEVELS - 1)
                histogram[(ri * COLOR_LEVELS + gi) * COLOR_LEVELS + bi] += 1f
                count++
            }
            if (count == 0) return null
            var norm = 0f
            for (index in histogram.indices) {
                histogram[index] /= count
                norm += histogram[index]
            }
            if (norm <= 0f) return null
            return Appearance(histogram)
        }

        /** Только для тестов и отладки. */
        fun fromBins(bins: FloatArray): Appearance = Appearance(bins.copyOf())
    }
}

package com.skicoach.analysis

import com.skicoach.data.Landmark
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

data class Pt(val x: Float, val y: Float)

enum class Side { LEFT, RIGHT }

object Geometry {

    fun point(landmark: Landmark, width: Int, height: Int): Pt =
        Pt(landmark.x * width, landmark.y * height)

    /** Угол ABC в градусах (0..180) в точке B. */
    fun angle(a: Pt, b: Pt, c: Pt): Float {
        val abx = a.x - b.x
        val aby = a.y - b.y
        val cbx = c.x - b.x
        val cby = c.y - b.y
        val dot = abx * cbx + aby * cby
        val cross = abx * cby - aby * cbx
        val deg = Math.toDegrees(atan2(abs(cross).toDouble(), dot.toDouble()))
        return deg.toFloat().coerceIn(0f, 180f)
    }

    fun distance(a: Pt, b: Pt): Float = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))

    fun mid(a: Pt, b: Pt): Pt = Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f)

    /**
     * Наклон линии бёдра → плечи относительно вертикали.
     * 0° — корпус вертикально, положительные значения — наклон вперёд
     * (в сторону +x экрана).
     */
    fun torsoLeanDeg(hip: Pt, shoulder: Pt): Float {
        val dx = shoulder.x - hip.x
        val dy = shoulder.y - hip.y
        return Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
    }

    /** Скользящее среднее с центрированным окном. */
    fun movingAverage(values: FloatArray, window: Int): FloatArray {
        if (values.isEmpty() || window <= 1) return values
        val half = window / 2
        val result = FloatArray(values.size)
        for (i in values.indices) {
            var sum = 0f
            var count = 0
            val from = max(0, i - half)
            val to = minOf(values.lastIndex, i + half)
            for (j in from..to) {
                sum += values[j]
                count++
            }
            result[i] = sum / count
        }
        return result
    }

    /**
     * Локальные максимумы сигнала с минимальным превышением (prominence)
     * и минимальным расстоянием между пиками.
     */
    fun findPeaks(
        values: FloatArray,
        minProminence: Float,
        minDistance: Int,
        minValue: Float = Float.NEGATIVE_INFINITY,
    ): List<Int> {
        if (values.size < 3) return emptyList()
        val candidates = ArrayList<Int>()
        for (i in 1 until values.size - 1) {
            if (values[i] >= values[i - 1] && values[i] > values[i + 1] && values[i] >= minValue) {
                candidates.add(i)
            }
        }
        if (candidates.isEmpty()) return emptyList()

        val filtered = ArrayList<Int>()
        for (candidate in candidates) {
            val last = filtered.lastOrNull()
            if (last != null && candidate - last < minDistance) {
                if (values[candidate] > values[last]) {
                    filtered[filtered.size - 1] = candidate
                }
                continue
            }
            filtered.add(candidate)
        }

        return filtered.filter { i ->
            val value = values[i]
            if (value < minValue) return@filter false
            var leftMin = value
            var left = i - 1
            while (left >= 0) {
                leftMin = minOf(leftMin, values[left])
                if (values[left] > value) break
                left--
            }
            var rightMin = value
            var right = i + 1
            while (right < values.size) {
                rightMin = minOf(rightMin, values[right])
                if (values[right] > value) break
                right++
            }
            value - max(leftMin, rightMin) >= minProminence
        }
    }

    /** Доля кадров с достоверной (видимой) точкой. */
    fun visible(lm: Landmark, threshold: Float = 0.5f): Boolean = lm.visibility >= threshold
}

package com.skicoach.analysis

import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex
import com.skicoach.data.Technique
import kotlin.math.abs
import kotlin.math.max

/**
 * Находит ключевые события техники: окончания отталкиваний ногами
 * и опускания кистей (толчки палками), а по ним — длительность цикла
 * и частоту.
 *
 * Работает по нормализованным точкам MediaPipe, переведённым в пиксели
 * кадра, чтобы углы не зависели от соотношения сторон видео.
 */
class PhaseDetector {

    data class LegEvent(val tMs: Long, val side: Side, val kneeAngle: Float)
    data class ArmEvent(val tMs: Long, val side: Side, val wristY: Float)

    data class PhaseResult(
        val legEvents: List<LegEvent> = emptyList(),
        val armEvents: List<ArmEvent> = emptyList(),
        val cycleTimeMs: Float? = null,
        val cadenceCpm: Float? = null,
        val fps: Float = 0f,
    )

    fun detect(frames: List<PoseFrame>, width: Int, height: Int, technique: Technique): PhaseResult {
        val valid = frames.filter { it.landmarks.size >= PoseIndex.COUNT }
        if (valid.size < 6) return PhaseResult()

        val times = LongArray(valid.size) { valid[it].tMs }
        val kneeL = FloatArray(valid.size) { frameKneeAngle(valid[it].landmarks, Side.LEFT, width, height) }
        val kneeR = FloatArray(valid.size) { frameKneeAngle(valid[it].landmarks, Side.RIGHT, width, height) }
        val ankleL = FloatArray(valid.size) { pointY(valid[it].landmarks, PoseIndex.LEFT_ANKLE, height) }
        val ankleR = FloatArray(valid.size) { pointY(valid[it].landmarks, PoseIndex.RIGHT_ANKLE, height) }
        val wristL = FloatArray(valid.size) { pointY(valid[it].landmarks, PoseIndex.LEFT_WRIST, height) }
        val wristR = FloatArray(valid.size) { pointY(valid[it].landmarks, PoseIndex.RIGHT_WRIST, height) }
        val fps = estimateFps(times)

        return detectFromSignals(
            times = times,
            kneeL = kneeL,
            kneeR = kneeR,
            ankleL = ankleL,
            ankleR = ankleR,
            wristL = wristL,
            wristR = wristR,
            fps = fps,
            technique = technique,
        )
    }

    /** Тестируемая версия, работающая только с числовыми рядами. */
    fun detectFromSignals(
        times: LongArray,
        kneeL: FloatArray,
        kneeR: FloatArray,
        ankleL: FloatArray,
        ankleR: FloatArray,
        wristL: FloatArray,
        wristR: FloatArray,
        fps: Float,
        technique: Technique,
    ): PhaseResult {
        if (times.size < 4) return PhaseResult(fps = fps)

        val kL = Geometry.movingAverage(fillGaps(kneeL), 3)
        val kR = Geometry.movingAverage(fillGaps(kneeR), 3)
        val aL = Geometry.movingAverage(fillGaps(ankleL), 3)
        val aR = Geometry.movingAverage(fillGaps(ankleR), 3)
        val wL = Geometry.movingAverage(fillGaps(wristL), 3)
        val wR = Geometry.movingAverage(fillGaps(wristR), 3)

        val minDistance = max(2, (0.30f * fps).toInt())

        val legEvents = buildList {
            Geometry.findPeaks(kL, minProminence = 6f, minDistance = minDistance, minValue = 110f)
                .forEach { add(LegEvent(times[it], Side.LEFT, kL[it])) }
            Geometry.findPeaks(kR, minProminence = 6f, minDistance = minDistance, minValue = 110f)
                .forEach { add(LegEvent(times[it], Side.RIGHT, kR[it])) }
        }.sortedBy { it.tMs }

        val armEvents = buildList {
            Geometry.findPeaks(wL, minProminence = 0.02f, minDistance = minDistance)
                .forEach { add(ArmEvent(times[it], Side.LEFT, wL[it])) }
            Geometry.findPeaks(wR, minProminence = 0.02f, minDistance = minDistance)
                .forEach { add(ArmEvent(times[it], Side.RIGHT, wR[it])) }
        }.sortedBy { it.tMs }

        val cycle = estimateCycle(technique, legEvents, armEvents, times, aL, wL, fps)

        return PhaseResult(
            legEvents = legEvents,
            armEvents = armEvents,
            cycleTimeMs = cycle,
            cadenceCpm = cycle?.takeIf { it > 0f }?.let { 60_000f / it },
            fps = fps,
        )
    }

    private fun estimateCycle(
        technique: Technique,
        legEvents: List<LegEvent>,
        armEvents: List<ArmEvent>,
        times: LongArray,
        ankleL: FloatArray,
        wristL: FloatArray,
        fps: Float,
    ): Float? {
        if (technique == Technique.CLASSIC_DOUBLE_POLE) {
            val perSide = listOf(
                armEvents.filter { it.side == Side.LEFT }.map { it.tMs },
                armEvents.filter { it.side == Side.RIGHT }.map { it.tMs },
            ).mapNotNull { timesOfSide -> meanInterval(timesOfSide) }
            if (perSide.isNotEmpty()) return perSide.average().toFloat()
            return oscillationPeriod(wristL, times)
                ?: oscillationPeriod(ankleL, times)
        }

        val left = legEvents.filter { it.side == Side.LEFT }.map { it.tMs }
        val right = legEvents.filter { it.side == Side.RIGHT }.map { it.tMs }
        val perSide = listOfNotNull(meanInterval(left), meanInterval(right))
        if (perSide.isNotEmpty()) return perSide.average().toFloat()

        val all = legEvents.map { it.tMs }
        if (all.size >= 3 && meanInterval(all) != null) {
            // События чередуются по сторонам: интервал между соседними — полцикла.
            return (meanInterval(all)!! * 2f).toFloat()
        }

        return oscillationPeriod(ankleL, times) ?: oscillationPeriod(wristL, times)
    }

    private fun meanInterval(timesMs: List<Long>): Double? {
        if (timesMs.size < 2) return null
        val diffs = timesMs.sorted().zipWithNext { a, b -> (b - a).toDouble() }
        val filtered = diffs.filter { it > 0 }
        if (filtered.isEmpty()) return null
        return filtered.average()
    }

    /** Период колебаний сигнала по положительным переходам через среднее. */
    private fun oscillationPeriod(signal: FloatArray, times: LongArray): Float? {
        val smoothed = Geometry.movingAverage(fillGaps(signal), 5)
        if (smoothed.all { it.isNaN() }) return null
        val valid = smoothed.filter { !it.isNaN() }
        val range = (valid.maxOrNull() ?: 0f) - (valid.minOrNull() ?: 0f)
        // Дрожание точек (шум MediaPipe) не должно превращаться в «частоту».
        if (range < 4f) return null
        val mean = valid.average().toFloat()
        val crossings = ArrayList<Long>()
        for (i in 1 until smoothed.size) {
            if (smoothed[i - 1] <= mean && smoothed[i] > mean) {
                crossings.add(times[i])
            }
        }
        if (crossings.size < 2) return null
        val intervals = crossings.zipWithNext { a, b -> (b - a).toFloat() }.filter { it > 200f }
        if (intervals.isEmpty()) return null
        return intervals.average().toFloat()
    }

    private fun fillGaps(values: FloatArray): FloatArray {
        if (values.none { it.isNaN() }) return values
        val result = values.copyOf()
        var index = 0
        while (index < result.size) {
            if (!result[index].isNaN()) {
                index++
                continue
            }
            var next = index + 1
            while (next < result.size && result[next].isNaN()) next++
            val prevValue = if (index > 0) result[index - 1] else null
            val nextValue = if (next < result.size) result[next] else null
            when {
                prevValue != null && nextValue != null -> {
                    val steps = (next - index + 1).toFloat()
                    for (k in index until next) {
                        result[k] = prevValue + (nextValue - prevValue) * ((k - index + 1) / steps)
                    }
                }
                prevValue != null -> for (k in index until next) result[k] = prevValue
                nextValue != null -> for (k in index until next) result[k] = nextValue
                else -> for (k in index until next) result[k] = Float.NaN
            }
            index = next
        }
        return result
    }

    private fun estimateFps(times: LongArray): Float {
        if (times.size < 2) return 0f
        val diffs = times.toList().zipWithNext { a, b -> (b - a).toFloat() }.filter { it > 0f }
        if (diffs.isEmpty()) return 0f
        val median = diffs.sorted().let { it[it.size / 2] }
        return if (median > 0f) 1000f / median else 0f
    }

    private fun frameKneeAngle(landmarks: List<Landmark>, side: Side, width: Int, height: Int): Float {
        val hipIndex = if (side == Side.LEFT) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP
        val kneeIndex = if (side == Side.LEFT) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE
        val ankleIndex = if (side == Side.LEFT) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE
        val hip = landmarks[hipIndex]
        val knee = landmarks[kneeIndex]
        val ankle = landmarks[ankleIndex]
        if (!Geometry.visible(hip) || !Geometry.visible(knee) || !Geometry.visible(ankle)) {
            return Float.NaN
        }
        return Geometry.angle(
            Geometry.point(hip, width, height),
            Geometry.point(knee, width, height),
            Geometry.point(ankle, width, height),
        )
    }

    private fun pointY(landmarks: List<Landmark>, index: Int, height: Int): Float {
        val lm = landmarks[index]
        return if (Geometry.visible(lm)) lm.y * height else Float.NaN
    }
}

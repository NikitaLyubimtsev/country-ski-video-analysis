package com.skicoach.analysis

import com.skicoach.data.CameraView
import com.skicoach.data.Landmark
import com.skicoach.data.Metric
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex
import com.skicoach.data.Technique
import kotlin.math.abs
import kotlin.math.max

/**
 * Считает объективные метрики техники по позе: углы, амплитуды,
 * симметрию, тайминги. Все углы считаются в пикселях кадра,
 * поэтому не зависят от соотношения сторон.
 */
class MetricsCalculator {

    data class Computed(
        val cadenceCpm: Float? = null,
        val cycleTimeMs: Float? = null,
        val kneeExtL: Float? = null,
        val kneeExtR: Float? = null,
        val kneeExt: Float? = null,
        val kneeFlexL: Float? = null,
        val kneeFlexR: Float? = null,
        val kneeFlex: Float? = null,
        val hipAngle: Float? = null,
        val torsoLean: Float? = null,
        val symmetry: Float? = null,
        val armAmplitude: Float? = null,
        val verticalOscillation: Float? = null,
        val plantLagMs: Float? = null,
        val poleSyncMs: Float? = null,
        val elbowAngle: Float? = null,
        val maxLeanMs: Long? = null,
        val kneeExtMs: Long? = null,
        val pushTimes: List<Long> = emptyList(),
        val frontalOffset: Float? = null,
    )

    fun compute(
        frames: List<PoseFrame>,
        width: Int,
        height: Int,
        technique: Technique,
        phases: PhaseDetector.PhaseResult,
    ): Computed {
        val valid = frames.filter { it.landmarks.size >= PoseIndex.COUNT }
        if (valid.isEmpty()) return Computed()

        val torsoLength = (median(valid.mapNotNull { torsoLength(it.landmarks, width, height) }) ?: 1f)
            .coerceAtLeast(1f)
        // Масштаб тела (нос–середина лодыжек) устойчивее к перспективе, чем длина корпуса.
        val bodyScale = (median(valid.mapNotNull { bodyLength(it.landmarks, width, height) })
            ?: (torsoLength * 2.4f)).coerceAtLeast(1f)

        val kneeL = valid.map { kneeAngle(it.landmarks, Side.LEFT, width, height) }.filter { !it.isNaN() }
        val kneeR = valid.map { kneeAngle(it.landmarks, Side.RIGHT, width, height) }.filter { !it.isNaN() }

        // Разгибание берём по пикам толчков: так шум MediaPipe не завышает угол.
        val kneeExtL = meanOfTop(phases.legEvents.filter { it.side == Side.LEFT }.map { it.kneeAngle }, 3)
            ?: kneeL.maxOrNull()
        val kneeExtR = meanOfTop(phases.legEvents.filter { it.side == Side.RIGHT }.map { it.kneeAngle }, 3)
            ?: kneeR.maxOrNull()
        val kneeFlexL = kneeL.minOrNull()
        val kneeFlexR = kneeR.minOrNull()
        val kneeExt = listOfNotNull(kneeExtL, kneeExtR).averageOrNull()
        val kneeFlex = listOfNotNull(kneeFlexL, kneeFlexR).averageOrNull()

        // Угол корпус–бедро считаем в моменты окончания толчка ногой.
        val hipAtPush = phases.legEvents.mapNotNull { event ->
            nearestFrame(valid, event.tMs)?.let { frameHipAngle(it.landmarks, width, height) }
        }
        val hipAngle = hipAtPush.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: percentile(valid.mapNotNull { frameHipAngle(it.landmarks, width, height) }, 0.9f)

        val leanSeries = valid.mapNotNull { frame ->
            val hip = framePoint(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
            val shoulder = framePoint(frame.landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
            if (hip == null || shoulder == null) null
            else frame.tMs to Geometry.torsoLeanDeg(hip, shoulder)
        }
        val torsoLean = leanSeries.map { abs(it.second) }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val maxLeanMs = leanSeries.maxByOrNull { abs(it.second) }?.first

        val armAmplitude = listOf(
            wristTravel(valid, PoseIndex.LEFT_WRIST, width, height, bodyScale),
            wristTravel(valid, PoseIndex.RIGHT_WRIST, width, height, bodyScale),
        ).filterNotNull().maxOrNull()

        // Высоту таза считаем относительно стоп и нормируем на масштаб тела:
        // так движение камеры и перспектива не раздувают «вертикальную работу».
        val hipHeights = valid.mapNotNull { frame ->
            val hipY = framePoint(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)?.y
                ?: return@mapNotNull null
            val ankleY = framePoint(frame.landmarks, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, width, height)?.y
                ?: return@mapNotNull null
            val scale = bodyLength(frame.landmarks, width, height)?.coerceAtLeast(1f) ?: bodyScale
            (hipY - ankleY) / scale
        }
        val verticalOscillation = if (hipHeights.size > 4) {
            val low = percentile(hipHeights, 0.05f)
            val high = percentile(hipHeights, 0.95f)
            if (low != null && high != null) (high - low) * 100f else null
        } else null

        val symmetry = symmetry(kneeExtL, kneeExtR, phases)
        val frontalOffset = computeFrontalOffset(valid, width, height)

        val plantLag = plantLag(phases)
        val poleSync = poleSync(phases)
        val elbowAngle = elbowAtPlant(valid, phases, width, height)
        val kneeExtMs = phases.legEvents.maxByOrNull { it.kneeAngle }?.tMs

        return Computed(
            cadenceCpm = phases.cadenceCpm,
            cycleTimeMs = phases.cycleTimeMs,
            kneeExtL = kneeExtL,
            kneeExtR = kneeExtR,
            kneeExt = kneeExt,
            kneeFlexL = kneeFlexL,
            kneeFlexR = kneeFlexR,
            kneeFlex = kneeFlex,
            hipAngle = hipAngle,
            torsoLean = torsoLean,
            symmetry = symmetry,
            armAmplitude = armAmplitude,
            verticalOscillation = verticalOscillation,
            plantLagMs = plantLag,
            poleSyncMs = poleSync,
            elbowAngle = elbowAngle,
            maxLeanMs = maxLeanMs,
            kneeExtMs = kneeExtMs,
            pushTimes = phases.legEvents.map { it.tMs },
            frontalOffset = frontalOffset,
        )
    }

    fun toMetrics(
        computed: Computed,
        technique: Technique,
        view: CameraView = CameraView.SIDE,
    ): List<Metric> {
        val cadenceGood = computed.cadenceCpm?.let { it in technique.cadenceLow..technique.cadenceHigh }
        val metrics = mutableListOf<Metric>()

        computed.cadenceCpm?.let {
            metrics += Metric(
                key = "cadence",
                label = "Частота, цикл/мин",
                value = it,
                unit = "",
                ideal = "${technique.cadenceLow.toInt()}–${technique.cadenceHigh.toInt()}",
                good = cadenceGood,
            )
        }
        computed.cycleTimeMs?.let {
            metrics += Metric("cycle", "Длительность цикла", it / 1000f, "с", ideal = "—", good = null)
        }
        val sideView = view == CameraView.SIDE
        computed.kneeExt?.let {
            metrics += Metric(
                "knee_ext", if (sideView) "Разгибание ноги" else "Разгибание ноги (справочно)",
                it, "°", ideal = if (sideView) "160–180" else "—",
                good = if (sideView) it >= 160f else null,
            )
        }
        computed.kneeFlex?.let {
            metrics += Metric(
                "knee_flex", if (sideView) "Сгибание ноги в переносе" else "Сгибание ноги (справочно)",
                it, "°", ideal = if (sideView) "70–110" else "—",
                good = if (sideView) it in 70f..110f else null,
            )
        }
        computed.hipAngle?.let {
            metrics += Metric(
                "hip_angle", if (sideView) "Угол корпус–бедро" else "Угол корпус–бедро (справочно)",
                it, "°", ideal = if (sideView) "160–175" else "—",
                good = if (sideView) it >= 160f else null,
            )
        }
        if (view == CameraView.SIDE) {
            computed.torsoLean?.let {
                val idealLow = if (technique == Technique.CLASSIC_DOUBLE_POLE) 20f else 12f
                val idealHigh = if (technique == Technique.CLASSIC_DOUBLE_POLE) 44f else 34f
                metrics += Metric("torso", "Наклон корпуса", it, "°", ideal = "${idealLow.toInt()}–${idealHigh.toInt()}", good = it in idealLow..idealHigh)
            }
        } else {
            computed.frontalOffset?.let {
                metrics += Metric("frontal", "Ось корпуса", it, "% плеч", ideal = "≤ 8", good = it <= 8f)
            }
        }
        computed.symmetry?.let {
            metrics += Metric("symmetry", "Симметрия ног", it, "%", ideal = "≥ 90", good = it >= 90f)
        }
        computed.armAmplitude?.let {
            val ideal = if (technique == Technique.CLASSIC_DOUBLE_POLE) 55f else 30f
            metrics += Metric("arm_amp", "Амплитуда рук", it, "% роста", ideal = "≥ ${ideal.toInt()}", good = it >= ideal)
        }
        computed.verticalOscillation?.let {
            val low = 6f
            val high = 22f
            metrics += Metric("vert_osc", "Вертикальные колебания", it, "% роста", ideal = "${low.toInt()}–${high.toInt()}", good = it in low..high)
        }
        if (view == CameraView.SIDE &&
            (technique == Technique.CLASSIC_DIAGONAL || technique == Technique.SKATE_V1)
        ) {
            computed.plantLagMs?.let {
                metrics += Metric("plant_lag", "Задержка рук", it, "мс", ideal = "≤ 250", good = kotlin.math.abs(it) <= 250f)
            }
        }
        if (technique == Technique.SKATE_V2 || technique == Technique.CLASSIC_DOUBLE_POLE) {
            computed.poleSyncMs?.let {
                metrics += Metric("pole_sync", "Синхронность палок", it, "мс", ideal = "≤ 80", good = it <= 80f)
            }
        }
        if (technique == Technique.CLASSIC_DOUBLE_POLE) {
            computed.elbowAngle?.let {
                metrics += Metric("elbow", "Угол локтя на постановке", it, "°", ideal = "100–140", good = it in 100f..140f)
            }
        }

        return metrics
    }

    private fun bodyLength(landmarks: List<Landmark>, width: Int, height: Int): Float? {
        val nose = landmarks.getOrNull(PoseIndex.NOSE)?.takeIf { Geometry.visible(it) }
            ?: return null
        val ankles = framePoint(landmarks, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, width, height)
            ?: return null
        return Geometry.distance(Geometry.point(nose, width, height), ankles)
    }

    private fun computeFrontalOffset(frames: List<PoseFrame>, width: Int, height: Int): Float? {
        val offsets = frames.mapNotNull { frame ->
            val shoulderMid = framePoint(frame.landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
                ?: return@mapNotNull null
            val hipMid = framePoint(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                ?: return@mapNotNull null
            val widthShoulders = shoulderWidth(frame.landmarks, width, height) ?: return@mapNotNull null
            abs(shoulderMid.x - hipMid.x) / widthShoulders * 100f
        }
        return median(offsets)?.coerceIn(0f, 100f)
    }

    private fun shoulderWidth(landmarks: List<Landmark>, width: Int, height: Int): Float? {
        val left = landmarks.getOrNull(PoseIndex.LEFT_SHOULDER)?.takeIf { Geometry.visible(it) }
            ?: return null
        val right = landmarks.getOrNull(PoseIndex.RIGHT_SHOULDER)?.takeIf { Geometry.visible(it) }
            ?: return null
        return Geometry.distance(
            Geometry.point(left, width, height),
            Geometry.point(right, width, height),
        ).takeIf { it > 1f }
    }

    private fun wristTravel(
        frames: List<PoseFrame>,
        wristIndex: Int,
        width: Int,
        height: Int,
        fallbackScale: Float,
    ): Float? {
        val values = frames.mapNotNull { frame ->
            val wrist = frame.landmarks.getOrNull(wristIndex)?.takeIf { Geometry.visible(it) }
                ?: return@mapNotNull null
            val shoulders = framePoint(
                frame.landmarks,
                PoseIndex.LEFT_SHOULDER,
                PoseIndex.RIGHT_SHOULDER,
                width,
                height,
            ) ?: return@mapNotNull null
            val scale = bodyLength(frame.landmarks, width, height)?.coerceAtLeast(1f) ?: fallbackScale
            (wrist.y * height - shoulders.y) / scale
        }
        if (values.size < 4) return null
        val low = percentile(values, 0.05f) ?: return null
        val high = percentile(values, 0.95f) ?: return null
        return (high - low) * 100f
    }

    private fun symmetry(kneeExtL: Float?, kneeExtR: Float?, phases: PhaseDetector.PhaseResult): Float? {
        val values = ArrayList<Float>()
        if (kneeExtL != null && kneeExtR != null) {
            val maxValue = max(kneeExtL, kneeExtR)
            if (maxValue > 0f) values += 100f * (1f - abs(kneeExtL - kneeExtR) / maxValue)
        }
        val left = phases.legEvents.filter { it.side == Side.LEFT }.map { it.tMs }
        val right = phases.legEvents.filter { it.side == Side.RIGHT }.map { it.tMs }
        val leftInterval = left.zipWithNext { a, b -> (b - a).toFloat() }
        val rightInterval = right.zipWithNext { a, b -> (b - a).toFloat() }
        if (leftInterval.isNotEmpty() && rightInterval.isNotEmpty()) {
            val l = leftInterval.average().toFloat()
            val r = rightInterval.average().toFloat()
            val maxValue = max(l, r)
            if (maxValue > 0f) values += 100f * (1f - abs(l - r) / maxValue)
        }
        return values.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun plantLag(phases: PhaseDetector.PhaseResult): Float? {
        val legs = phases.legEvents
        val arms = phases.armEvents
        if (legs.isEmpty() || arms.isEmpty()) return null
        val lags = legs.mapNotNull { leg ->
            arms.minByOrNull { abs(it.tMs - leg.tMs) }?.let { arm -> (arm.tMs - leg.tMs).toFloat() }
        }
        return lags.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun poleSync(phases: PhaseDetector.PhaseResult): Float? {
        val left = phases.armEvents.filter { it.side == Side.LEFT }
        val right = phases.armEvents.filter { it.side == Side.RIGHT }
        if (left.isEmpty() || right.isEmpty()) return null
        val diffs = left.mapNotNull { l ->
            right.minByOrNull { abs(it.tMs - l.tMs) }?.let { r -> abs(r.tMs - l.tMs).toFloat() }
        }
        return diffs.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun elbowAtPlant(
        frames: List<PoseFrame>,
        phases: PhaseDetector.PhaseResult,
        width: Int,
        height: Int,
    ): Float? {
        val angles = phases.armEvents.mapNotNull { event ->
            val frame = frames.minByOrNull { abs(it.tMs - event.tMs) } ?: return@mapNotNull null
            val shoulderIndex = if (event.side == Side.LEFT) PoseIndex.LEFT_SHOULDER else PoseIndex.RIGHT_SHOULDER
            val elbowIndex = if (event.side == Side.LEFT) PoseIndex.LEFT_ELBOW else PoseIndex.RIGHT_ELBOW
            val wristIndex = if (event.side == Side.LEFT) PoseIndex.LEFT_WRIST else PoseIndex.RIGHT_WRIST
            val s = frame.landmarks.getOrNull(shoulderIndex) ?: return@mapNotNull null
            val e = frame.landmarks.getOrNull(elbowIndex) ?: return@mapNotNull null
            val w = frame.landmarks.getOrNull(wristIndex) ?: return@mapNotNull null
            if (!Geometry.visible(s) || !Geometry.visible(e) || !Geometry.visible(w)) return@mapNotNull null
            Geometry.angle(
                Geometry.point(s, width, height),
                Geometry.point(e, width, height),
                Geometry.point(w, width, height),
            )
        }
        return angles.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun torsoLength(landmarks: List<Landmark>, width: Int, height: Int): Float? {
        val shoulders = framePoint(landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
        val hips = framePoint(landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
        if (shoulders == null || hips == null) return null
        return Geometry.distance(shoulders, hips)
    }

    private fun frameHipAngle(landmarks: List<Landmark>, width: Int, height: Int): Float? {
        val shoulder = framePoint(landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height) ?: return null
        val hip = framePoint(landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height) ?: return null
        val knee = framePoint(landmarks, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, width, height) ?: return null
        return Geometry.angle(shoulder, hip, knee)
    }

    private fun kneeAngle(landmarks: List<Landmark>, side: Side, width: Int, height: Int): Float {
        val hipIndex = if (side == Side.LEFT) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP
        val kneeIndex = if (side == Side.LEFT) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE
        val ankleIndex = if (side == Side.LEFT) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE
        val hip = landmarks[hipIndex]
        val knee = landmarks[kneeIndex]
        val ankle = landmarks[ankleIndex]
        if (!Geometry.visible(hip) || !Geometry.visible(knee) || !Geometry.visible(ankle)) return Float.NaN
        return Geometry.angle(
            Geometry.point(hip, width, height),
            Geometry.point(knee, width, height),
            Geometry.point(ankle, width, height),
        )
    }

    private fun framePoint(landmarks: List<Landmark>, a: Int, b: Int, width: Int, height: Int): Pt? {
        val first = landmarks.getOrNull(a)?.takeIf { Geometry.visible(it) }
        val second = landmarks.getOrNull(b)?.takeIf { Geometry.visible(it) }
        val points = listOfNotNull(
            first?.let { Geometry.point(it, width, height) },
            second?.let { Geometry.point(it, width, height) },
        )
        if (points.isEmpty()) return null
        return if (points.size == 1) points.first() else Geometry.mid(points[0], points[1])
    }

    private fun meanOfTop(values: List<Float>, count: Int): Float? =
        values.sortedDescending().take(count).takeIf { it.isNotEmpty() }?.average()?.toFloat()

    private fun nearestFrame(frames: List<PoseFrame>, tMs: Long): PoseFrame? =
        frames.minByOrNull { abs(it.tMs - tMs) }

    private fun median(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2f else sorted[mid]
    }

    private fun percentile(values: List<Float>, fraction: Float): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val index = ((sorted.size - 1) * fraction).toInt().coerceIn(0, sorted.lastIndex)
        return sorted[index]
    }

    private fun List<Float>.averageOrNull(): Float? = if (isEmpty()) null else average().toFloat()
}

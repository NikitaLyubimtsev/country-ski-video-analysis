package com.skicoach.analysis

import com.skicoach.data.BiomechComponent
import com.skicoach.data.BiomechMetric
import com.skicoach.data.BiomechProfile
import com.skicoach.data.CameraView
import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex
import com.skicoach.data.Technique
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Биомеханическая оценка: переводит метрики и тайминги в пять
 * компонентов (толчок, руки, корпус, симметрия, ритм), считает
 * уверенность по качеству позы и формулирует экспертный вердикт.
 */
class BiomechanicsEngine {

    private data class RhythmStats(val cvPercent: Float?, val timeSymmetry: Float?)

    fun fromFrames(
        frames: List<PoseFrame>,
        width: Int,
        height: Int,
        technique: Technique,
        phases: PhaseDetector.PhaseResult,
        computed: MetricsCalculator.Computed,
        durationMs: Long,
        view: CameraView = CameraView.SIDE,
    ): BiomechProfile {
        val valid = frames.filter { it.landmarks.size >= PoseIndex.COUNT }
        val coverage = if (frames.isEmpty()) 0f else valid.size.toFloat() / frames.size
        val visibility = meanVisibility(valid)
        var confidence = coverage * 0.55f + visibility * 0.45f
        if (valid.size < 10) confidence *= 0.7f
        if (durationMs < 3_000L) confidence *= 0.85f
        confidence = confidence.coerceIn(0.05f, 0.95f)

        return build(
            technique = technique,
            computed = computed,
            confidence = confidence,
            rhythm = rhythmStats(phases, technique),
            pushMs = pushDurationMs(valid, width, height, phases),
            leanStd = leanStdDeg(valid, width, height),
            view = view,
        )
    }

    fun fromComputed(
        computed: MetricsCalculator.Computed,
        technique: Technique,
        confidence: Float = 0.35f,
        view: CameraView = CameraView.SIDE,
    ): BiomechProfile = build(
        technique = technique,
        computed = computed,
        confidence = confidence,
        rhythm = null,
        pushMs = null,
        leanStd = null,
        view = view,
    )

    private fun build(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        confidence: Float,
        rhythm: RhythmStats?,
        pushMs: Float?,
        leanStd: Float?,
        view: CameraView,
    ): BiomechProfile {
        val doublePole = technique == Technique.CLASSIC_DOUBLE_POLE
        val torsoLow = if (doublePole) 20f else 12f
        val torsoHigh = if (doublePole) 44f else 34f
        val armLow = if (doublePole) 45f else 30f
        val armHigh = if (doublePole) 80f else 60f

        val metrics = mutableListOf<BiomechMetric>()

        fun metric(
            key: String,
            label: String,
            value: Float?,
            unit: String,
            normLow: Float?,
            normHigh: Float?,
            score: Float?,
            comment: String,
        ) {
            if (value == null || value.isNaN() || score == null) return
            metrics += BiomechMetric(
                key = key,
                label = label,
                value = value,
                unit = unit,
                normLow = normLow,
                normHigh = normHigh,
                score = score,
                comment = comment,
            )
        }

        if (view == CameraView.SIDE) {
            metric(
                "knee_ext", "Разгибание в толчке", computed.kneeExt, "°", 160f, 175f,
                scoreInside(computed.kneeExt, 160f, 175f, 15f),
                "Полное разгибание передаёт усилие в продвижение, а не в подсед",
            )
            metric(
                "hip_angle", "Угол корпус–бедро", computed.hipAngle, "°", 160f, 175f,
                scoreInside(computed.hipAngle, 160f, 175f, 15f),
                "Разгибание в тазобедренном суставе в конце толчка",
            )
            metric(
                "knee_flex", "Подтягивание ноги", computed.kneeFlex, "°", 70f, 110f,
                scoreInside(computed.kneeFlex, 70f, 110f, 25f),
                "Сгибание колена в переносе: нога должна проходить под телом",
            )
        }
        if (view == CameraView.SIDE) {
            metric(
                "torso", "Наклон корпуса", computed.torsoLean, "°", torsoLow, torsoHigh,
                scoreInside(computed.torsoLean, torsoLow, torsoHigh, 12f),
                "Наклон от бедра задаёт участие веса тела в толчке",
            )
        } else {
            metric(
                "frontal", "Ось корпуса", computed.frontalOffset, "% плеч", 0f, 8f,
                scoreMax(computed.frontalOffset ?: 0f, 8f, 12f),
                "Смещение плеч относительно таза: ровная ось — меньше потерь баланса",
            )
        }
        metric(
            "symmetry", "Симметрия ног", computed.symmetry, "%", 90f, 100f,
            scoreMin(computed.symmetry, 90f, 10f),
            "Разница в разгибании и длительности цикла между сторонами",
        )
        if (view == CameraView.SIDE) {
            metric(
                "push_ms", "Длительность толчка", pushMs, "мс", 180f, 340f,
                scoreInside(pushMs, 180f, 340f, 160f),
                "Время от максимального подседа до разгибания",
            )
        }
        metric(
            "arm_amp", "Амплитуда рук", computed.armAmplitude, "% роста", armLow, armHigh,
            scoreInside(computed.armAmplitude, armLow, armHigh, 20f),
            "Полная проводка палки от постановки до бедра",
        )
        if (view == CameraView.SIDE &&
            (technique == Technique.CLASSIC_DIAGONAL || technique == Technique.SKATE_V1)
        ) {
            metric(
                "plant_lag", "Задержка рук", computed.plantLagMs, "мс", 0f, 250f,
                scoreMax(abs(computed.plantLagMs ?: 0f), 250f, 250f),
                "Насколько кисти отстают от окончания толчка ногой",
            )
        }
        if (technique == Technique.SKATE_V2 || doublePole) {
            metric(
                "pole_sync", "Синхронность палок", computed.poleSyncMs, "мс", 0f, 80f,
                scoreMax(computed.poleSyncMs ?: 0f, 80f, 80f),
                "Одновременность постановки палок",
            )
        }
        metric(
            "rhythm_cv", "Стабильность ритма", rhythm?.cvPercent, "%", 0f, 6f,
            scoreMax(rhythm?.cvPercent ?: 0f, 6f, 6f),
            "Коэффициент вариации длительности цикла: меньше — стабильнее",
        )
        metric(
            "cadence", "Частота", computed.cadenceCpm, "цикл/мин",
            technique.cadenceLow, technique.cadenceHigh,
            scoreInside(computed.cadenceCpm, technique.cadenceLow, technique.cadenceHigh, 12f),
            "Темп, с которым выполняется полный цикл",
        )

        val pushScore = if (view == CameraView.SIDE) {
            weighted(
                scoreInside(computed.kneeExt, 160f, 175f, 15f) to 0.45f,
                scoreInside(computed.hipAngle, 160f, 175f, 15f) to 0.35f,
                scoreInside(pushMs, 180f, 340f, 160f) to 0.20f,
            ) ?: 50f
        } else {
            // Спереди/сзади длина шага и разгибание колена проецируются,
            // поэтому толчок оцениваем через симметрию и ритм.
            weighted(
                scoreMin(computed.symmetry, 90f, 10f) to 0.6f,
                scoreMax(rhythm?.cvPercent, 6f, 6f) to 0.4f,
            ) ?: 50f
        }

        val armScore = weighted(
            scoreInside(computed.armAmplitude, armLow, armHigh, 20f) to 0.5f,
            if (view == CameraView.SIDE) {
                if (doublePole || technique == Technique.SKATE_V2) {
                    scoreMax(computed.poleSyncMs ?: 0f, 80f, 80f) to 0.2f
                } else {
                    scoreMax(abs(computed.plantLagMs ?: 0f), 250f, 250f) to 0.2f
                }
            } else {
                scoreInside(computed.armAmplitude, armLow, armHigh, 30f) to 0.2f
            },
            scoreInside(computed.armAmplitude, armLow, armHigh, 30f) to 0.3f,
        ) ?: 50f

        val postureScore = if (view == CameraView.SIDE) {
            weighted(
                scoreInside(computed.torsoLean, torsoLow, torsoHigh, 12f) to 0.65f,
                scoreMax(leanStd ?: 0f, 6f, 6f) to 0.35f,
            ) ?: 50f
        } else {
            scoreMax(computed.frontalOffset ?: 0f, 8f, 12f) ?: 50f
        }

        val symmetryScore = weighted(
            scoreMin(computed.symmetry, 90f, 10f) to 0.7f,
            scoreMin(rhythm?.timeSymmetry, 92f, 8f) to 0.3f,
        ) ?: 50f

        val rhythmScore = weighted(
            scoreInside(computed.cadenceCpm, technique.cadenceLow, technique.cadenceHigh, 12f) to 0.6f,
            scoreMax(rhythm?.cvPercent, 6f, 6f) to 0.4f,
        ) ?: 50f

        val components = listOf(
            BiomechComponent(
                key = "push", label = "Толчок ногой", score = pushScore,
                comment = comment(pushScore, "Полное разгибание и своевременный толчок", "Есть запас по разгибанию/таймингу", "Толчок слабый: нога не разгибается"),
            ),
            BiomechComponent(
                key = "arms", label = "Работа рук", score = armScore,
                comment = comment(armScore, "Длинная проводка и синхронная постановка", "Проводку палки можно удлинить", "Короткая проводка, руки не работают на продвижение"),
            ),
            BiomechComponent(
                key = "posture", label = "Корпус", score = postureScore,
                comment = comment(postureScore, "Стабильный наклон от бедра", "Наклон нестабилен или неоптимален", "Корпус не участвует в толчке"),
            ),
            BiomechComponent(
                key = "symmetry", label = "Симметрия", score = symmetryScore,
                comment = comment(symmetryScore, "Стороны работают ровно", "Небольшой перекос", "Выраженная асимметрия"),
            ),
            BiomechComponent(
                key = "rhythm", label = "Ритм", score = rhythmScore,
                comment = comment(rhythmScore, "Ровный темп и стабильный цикл", "Ритм можно выровнять", "Темп рваный, цикл нестабилен"),
            ),
        )

        val overall = components.map { it.score }.average().toFloat()
        val best = components.maxByOrNull { it.score }
        val worst = components.minByOrNull { it.score }

        val verdict = buildString {
            if (worst != null && worst.score >= 80f) {
                append("Биомеханика близка к ориентирам: ограничивающих звеньев почти нет. ")
            } else if (worst != null && best != null) {
                append("Ограничивающее звено — ${worst.label.lowercase()} (${worst.score.roundToInt()}/100), ")
                append("сильная сторона — ${best.label.lowercase()} (${best.score.roundToInt()}/100). ")
            }
            if (confidence < 0.6f) {
                append("Уверенность ниже из-за неполного кадра — переснимите сбоку, чтобы человек был виден целиком.")
            } else {
                append("Данных достаточно для сравнения с ориентирами.")
            }
        }.trim()

        val phaseSummary = buildString {
            val cycle = computed.cycleTimeMs
            val cadence = computed.cadenceCpm
            if (cycle != null && cadence != null) {
                append(String.format(Locale.US, "Цикл %.2f с · %.0f цикл/мин", cycle / 1000f, cadence))
            }
            if (pushMs != null) {
                append(" · толчок ноги ~${pushMs.roundToInt()} мс")
            }
            computed.plantLagMs?.let { lag ->
                val direction = if (lag >= 0f) "позже" else "раньше"
                append(" · руки ${abs(lag).roundToInt()} мс $direction")
            }
        }

        val notes = buildList {
            add("Оценка по 2D-скелету с одной камеры; эталонный ракурс — строго сбоку.")
            if (view != CameraView.SIDE) {
                add("Фронтальная съёмка с места: масштаб спортсмена меняется по мере приближения, углы ног — справочно; акцент на симметрию, ось корпуса и ритм.")
            }
            if (confidence < 0.65f) add("Часть кадров без позы — показатели могут быть смещены.")
            if (doublePole) add("В дабл-полинге основная работа оценивается по корпусу и палкам.")
            if (technique == Technique.CLASSIC_DIAGONAL) add("Для классики критичны полное разгибание ноги и синхронность рук.")
            if (view != CameraView.SIDE) {
                add("Ракурс ${view.label.lowercase()}: наклон вперёд не оценивается, основной акцент — симметрия и ось корпуса.")
            }
        }

        return BiomechProfile(
            components = components,
            metrics = metrics,
            confidence = confidence,
            overall = overall,
            phaseSummary = phaseSummary,
            verdict = verdict,
            notes = notes,
        )
    }

    private fun rhythmStats(phases: PhaseDetector.PhaseResult, technique: Technique): RhythmStats {
        val left: List<Long>
        val right: List<Long>
        if (technique == Technique.CLASSIC_DOUBLE_POLE) {
            left = phases.armEvents.filter { it.side == Side.LEFT }.map { it.tMs }
            right = phases.armEvents.filter { it.side == Side.RIGHT }.map { it.tMs }
        } else {
            left = phases.legEvents.filter { it.side == Side.LEFT }.map { it.tMs }
            right = phases.legEvents.filter { it.side == Side.RIGHT }.map { it.tMs }
        }
        val allIntervals = (intervalsOf(left) + intervalsOf(right)).filter { it > 200f }
        val mean = allIntervals.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val cv = if (mean != null && mean > 0f && allIntervals.size >= 2) {
            val variance = allIntervals.map { (it - mean) * (it - mean) }.average().toFloat()
            sqrt(variance) / mean * 100f
        } else {
            null
        }
        val timeSymmetry = if (allIntervals.isNotEmpty()) {
            val leftMean = intervalsOf(left).takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val rightMean = intervalsOf(right).takeIf { it.isNotEmpty() }?.average()?.toFloat()
            if (leftMean != null && rightMean != null) {
                val maxValue = maxOf(leftMean, rightMean)
                if (maxValue > 0f) 100f * (1f - abs(leftMean - rightMean) / maxValue) else null
            } else null
        } else null
        return RhythmStats(cv, timeSymmetry)
    }

    private fun intervalsOf(times: List<Long>): List<Float> =
        times.sorted().zipWithNext { a, b -> (b - a).toFloat() }

    private fun pushDurationMs(
        frames: List<PoseFrame>,
        width: Int,
        height: Int,
        phases: PhaseDetector.PhaseResult,
    ): Float? {
        if (frames.size < 4 || phases.legEvents.isEmpty()) return null
        val durations = phases.legEvents.mapNotNull { event ->
            val peakIndex = frames.indexOfLast { it.tMs <= event.tMs }
            if (peakIndex < 2) return@mapNotNull null
            var minIndex = peakIndex
            var minAngle = kneeAngle(frames[peakIndex].landmarks, event.side, width, height)
            var index = peakIndex - 1
            while (index >= 0 && frames[peakIndex].tMs - frames[index].tMs <= 700L) {
                val angle = kneeAngle(frames[index].landmarks, event.side, width, height)
                if (!angle.isNaN() && angle < minAngle) {
                    minAngle = angle
                    minIndex = index
                }
                index--
            }
            val duration = (frames[peakIndex].tMs - frames[minIndex].tMs).toFloat()
            duration.takeIf { it in 80f..800f }
        }
        return durations.takeIf { it.isNotEmpty() }?.average()?.toFloat()
    }

    private fun leanStdDeg(frames: List<PoseFrame>, width: Int, height: Int): Float? {
        val leans = frames.mapNotNull { frame ->
            val hip = midPoint(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                ?: return@mapNotNull null
            val shoulder = midPoint(frame.landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
                ?: return@mapNotNull null
            Geometry.torsoLeanDeg(hip, shoulder)
        }
        if (leans.size < 4) return null
        val mean = leans.average()
        val variance = leans.map { (it - mean) * (it - mean) }.average()
        return sqrt(variance).toFloat()
    }

    private fun meanVisibility(frames: List<PoseFrame>): Float {
        if (frames.isEmpty()) return 0f
        val indices = intArrayOf(11, 12, 23, 24, 25, 26, 27, 28)
        var sum = 0f
        var count = 0
        frames.forEach { frame ->
            indices.forEach { index ->
                val lm = frame.landmarks.getOrNull(index) ?: return@forEach
                sum += lm.visibility
                count++
            }
        }
        return if (count == 0) 0f else sum / count
    }

    private fun kneeAngle(landmarks: List<Landmark>, side: Side, width: Int, height: Int): Float {
        val hipIndex = if (side == Side.LEFT) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP
        val kneeIndex = if (side == Side.LEFT) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE
        val ankleIndex = if (side == Side.LEFT) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE
        val hip = landmarks.getOrNull(hipIndex)?.takeIf { Geometry.visible(it) } ?: return Float.NaN
        val knee = landmarks.getOrNull(kneeIndex)?.takeIf { Geometry.visible(it) } ?: return Float.NaN
        val ankle = landmarks.getOrNull(ankleIndex)?.takeIf { Geometry.visible(it) } ?: return Float.NaN
        return Geometry.angle(
            Geometry.point(hip, width, height),
            Geometry.point(knee, width, height),
            Geometry.point(ankle, width, height),
        )
    }

    private fun midPoint(
        landmarks: List<Landmark>,
        first: Int,
        second: Int,
        width: Int,
        height: Int,
    ): Pt? {
        val a = landmarks.getOrNull(first)?.takeIf { Geometry.visible(it) } ?: return null
        val b = landmarks.getOrNull(second)?.takeIf { Geometry.visible(it) } ?: return null
        return Geometry.mid(
            Geometry.point(a, width, height),
            Geometry.point(b, width, height),
        )
    }

    private fun scoreInside(value: Float?, low: Float, high: Float, tolerance: Float): Float? {
        if (value == null || value.isNaN()) return null
        val distance = when {
            value < low -> low - value
            value > high -> value - high
            else -> 0f
        }
        return (100f - distance / tolerance * 100f).coerceIn(0f, 100f)
    }

    private fun scoreMin(value: Float?, target: Float, tolerance: Float): Float? {
        if (value == null || value.isNaN()) return null
        return (100f - (target - value).coerceAtLeast(0f) / tolerance * 100f).coerceIn(0f, 100f)
    }

    private fun scoreMax(value: Float?, limit: Float, tolerance: Float): Float? {
        if (value == null || value.isNaN()) return null
        return (100f - (value - limit).coerceAtLeast(0f) / tolerance * 100f).coerceIn(0f, 100f)
    }

    private fun weighted(vararg pairs: Pair<Float?, Float>): Float? {
        var sum = 0f
        var weight = 0f
        pairs.forEach { (score, w) ->
            if (score != null) {
                sum += score * w
                weight += w
            }
        }
        return if (weight > 0f) sum / weight else null
    }

    private fun comment(score: Float, good: String, medium: String, bad: String): String = when {
        score >= 80f -> good
        score >= 55f -> medium
        else -> bad
    }
}

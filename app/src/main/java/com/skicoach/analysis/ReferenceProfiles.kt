package com.skicoach.analysis

import com.skicoach.data.Session
import com.skicoach.data.Technique
import kotlin.math.abs

data class ReferenceTarget(
    val key: String,
    val label: String,
    val target: Float,
    val unit: String,
    val tolerance: Float,
)

data class ComparisonRow(
    val key: String,
    val label: String,
    val current: Float,
    val reference: Float,
    val unit: String,
    val delta: Float,
    /** true — текущее значение ближе к ориентиру, чем эталонное. */
    val good: Boolean?,
    /** true — сравнение со встроенными ориентирами, false — с выбранным разбором. */
    val againstNorms: Boolean,
)

/**
 * Эталонные ориентиры и сравнение с ними. Работает в двух режимах:
 * встроенные ориентиры для выбранного хода или сравнение с прошлым
 * разбором той же техники.
 */
object ReferenceProfiles {

    fun targets(technique: Technique): List<ReferenceTarget> {
        val doublePole = technique == Technique.CLASSIC_DOUBLE_POLE
        return listOf(
            ReferenceTarget("cadence", "Частота", (technique.cadenceLow + technique.cadenceHigh) / 2f, "цикл/мин", 5f),
            ReferenceTarget("knee_ext", "Разгибание ноги", 168f, "°", 10f),
            ReferenceTarget("knee_flex", "Сгибание в переносе", 90f, "°", 20f),
            ReferenceTarget("hip_angle", "Угол корпус–бедро", 168f, "°", 10f),
            ReferenceTarget("torso", "Наклон корпуса", if (doublePole) 32f else 23f, "°", 8f),
            ReferenceTarget("symmetry", "Симметрия", 95f, "%", 5f),
            ReferenceTarget("arm_amp", "Амплитуда рук", if (doublePole) 60f else 45f, "% роста", 12f),
            ReferenceTarget("vert_osc", "Вертикальные колебания", 10f, "% роста", 5f),
            ReferenceTarget("plant_lag", "Задержка рук", 120f, "мс", 150f),
            ReferenceTarget("pole_sync", "Синхронность палок", 30f, "мс", 50f),
            ReferenceTarget("elbow", "Угол локтя", 120f, "°", 20f),
        )
    }

    fun compare(session: Session, reference: Session?): List<ComparisonRow> {
        val targets = targets(session.technique).associateBy { it.key }
        val current = session.metrics.associateBy { it.key }
        val referenceMetrics = reference?.metrics?.associateBy { it.key }

        return targets.values.mapNotNull { target ->
            val now = current[target.key] ?: return@mapNotNull null
            val targetValue = target.target
            if (reference == null) {
                ComparisonRow(
                    key = target.key,
                    label = target.label,
                    current = now.value,
                    reference = targetValue,
                    unit = now.unit.ifBlank { target.unit },
                    delta = now.value - targetValue,
                    good = abs(now.value - targetValue) <= target.tolerance,
                    againstNorms = true,
                )
            } else {
                val before = referenceMetrics?.get(target.key) ?: return@mapNotNull null
                ComparisonRow(
                    key = target.key,
                    label = target.label,
                    current = now.value,
                    reference = before.value,
                    unit = now.unit.ifBlank { target.unit },
                    delta = now.value - before.value,
                    good = abs(now.value - targetValue) <= abs(before.value - targetValue),
                    againstNorms = false,
                )
            }
        }
    }

    /** Насколько текущий разбор лучше эталонного по числу попаданий в ориентиры. */
    fun advantage(rows: List<ComparisonRow>): Int =
        rows.count { it.good == true } - rows.count { it.good == false }
}

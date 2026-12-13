package com.skicoach.analysis

import com.skicoach.data.CameraView
import com.skicoach.data.Session
import com.skicoach.data.Severity

data class LinkHighlight(
    val from: Int,
    val to: Int,
    val severity: Severity,
)

/**
 * Сопоставляет метрики с звеньями скелета, чтобы подсветить не «всё звено»,
 * а именно те сегменты, где показатель вышел за норму.
 */
object TechniqueHighlights {

    private val LEFT_LEG = listOf(23 to 25, 25 to 27, 27 to 31)
    private val RIGHT_LEG = listOf(24 to 26, 26 to 28, 28 to 32)
    private val LEGS = LEFT_LEG + RIGHT_LEG
    private val TORSO = listOf(11 to 12, 11 to 23, 12 to 24, 23 to 24)
    private val ARMS = listOf(11 to 13, 13 to 15, 12 to 14, 14 to 16)

    fun forSession(session: Session): List<LinkHighlight> {
        val criticalKeys = session.findings
            .filter { it.severity == Severity.CRITICAL }
            .mapNotNull { criticalMetricKey(it.code) }
            .toSet()
        val result = LinkedHashMap<Pair<Int, Int>, Severity>()

        session.metrics.filter { it.good == false }.forEach { metric ->
            val links = when (metric.key) {
                "knee_ext", "knee_flex", "hip_angle" -> LEGS
                "symmetry" -> LEGS
                "torso", "frontal" -> TORSO
                "arm_amp", "plant_lag", "pole_sync", "elbow" -> ARMS
                else -> emptyList()
            }
            val severity = if (metric.key in criticalKeys) {
                Severity.CRITICAL
            } else {
                Severity.MAJOR
            }
            links.forEach { link ->
                val previous = result[link]
                if (previous == null || severity.ordinal < previous.ordinal) {
                    result[link] = severity
                }
            }
        }

        // Для фронтального ракурса важнее ось плечи–таз, а не наклон вперёд.
        if (session.view != CameraView.SIDE && session.metrics.any { it.key == "frontal" && it.good == false }) {
            TORSO.forEach { result[it] = Severity.MAJOR }
        }

        return result.map { (link, severity) ->
            LinkHighlight(link.first, link.second, severity)
        }
    }

    private fun criticalMetricKey(code: String): String? = when {
        code.startsWith("knee_ext") -> "knee_ext"
        code.startsWith("knee_flex") -> "knee_flex"
        code.startsWith("hip_") -> "hip_angle"
        code.startsWith("torso_") -> "torso"
        code.startsWith("frontal_") -> "frontal"
        code.startsWith("arm_") -> "arm_amp"
        code.startsWith("symmetry") -> "symmetry"
        else -> null
    }
}

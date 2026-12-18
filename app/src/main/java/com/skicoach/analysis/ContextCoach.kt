package com.skicoach.analysis

import com.skicoach.data.ActivityContext
import com.skicoach.data.CameraView
import com.skicoach.data.Finding
import com.skicoach.data.SessionType
import com.skicoach.data.SlopeSteepness
import com.skicoach.data.TerrainType

/**
 * Контекст занятия меняет интерпретацию находок, но не пересчитывает пиксели.
 * Это важно: на подъёме высокая частота — адаптация, на спуске низкая —
 * нормальная стойка, а «отработка упражнения» — не соревновательная оценка.
 */
object ContextCoach {

    fun filterFindings(findings: List<Finding>, activity: ActivityContext): List<Finding> {
        return findings.filterNot { finding ->
            when (activity.terrain) {
                TerrainType.UPHILL -> finding.code.startsWith("cadence_high") ||
                    (activity.slope != SlopeSteepness.SMALL && finding.code.startsWith("torso_high"))
                TerrainType.DOWNHILL -> finding.code.startsWith("cadence_low") ||
                    finding.code.startsWith("arm_amp_low")
                TerrainType.FLAT -> false
            }
        }.map { finding ->
            if (activity.sessionType == SessionType.DRILL) {
                finding.copy(
                    detail = finding.detail + "\nЭто отработка упражнения — оценка условна, сравнивайте с целью упражнения.",
                )
            } else finding
        }
    }

    fun note(activity: ActivityContext, view: CameraView): String = buildString {
        if (activity.sessionType == SessionType.DRILL) {
            append("Отработка упражнения: оценка условна и не равна соревновательной. ")
        }
        when (activity.terrain) {
            TerrainType.UPHILL -> append(
                "Подъём (${activity.slope.label.lowercase()} крутизна): нормальная частота выше, цикл короче, " +
                    "наклон корпуса больше — часть «высоких» значений не считается ошибкой. "
            )
            TerrainType.DOWNHILL -> append(
                "Спуск: низкая частота и аэродинамичная стойка ожидаемы; оценка идёт по устойчивости и симметрии. "
            )
            TerrainType.FLAT -> append("Прямая: базовые нормы частоты и наклона. ")
        }
        if (view != CameraView.SIDE) {
            append("Фронтальный ракурс: углы ног справочны, основной акцент — симметрия и ось корпуса. ")
        }
        activity.bmi?.let { bmi ->
            append(
                "Профиль: рост ${activity.heightCm} см, вес ${"%.1f".format(activity.weightKg)} кг, " +
                    "ИМТ ${"%.1f".format(bmi)}. "
            )
        }
        if (activity.sessionType == SessionType.RACE) {
            append("Гонка: учитывайте утомление по дистанции и километр, на котором снят фрагмент. ")
        }
    }.trim()
}

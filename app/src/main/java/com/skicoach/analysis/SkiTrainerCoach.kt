package com.skicoach.analysis

import com.skicoach.data.ActivityContext
import com.skicoach.data.Finding
import com.skicoach.data.Severity

/**
 * Оценка упражнения на лыжном тренажёре (SkiErg / Ski Time Race Trainer).
 * В отличие от лыжного хода здесь нет скольжения и отталкивания лыжами,
 * поэтому оцениваются жим руками, наклон/подсед корпуса, амплитуда,
 * ритм и симметрия. Углы коленей не считаются ошибкой.
 */
object SkiTrainerCoach {

    fun filterFindings(findings: List<Finding>): List<Finding> =
        findings.filterNot {
            it.code.startsWith("knee_") || it.code.startsWith("push_ms") ||
                it.code.startsWith("plant_lag")
        }

    fun findings(computed: MetricsCalculator.Computed, activity: ActivityContext): List<Finding> {
        val out = mutableListOf<Finding>()
        computed.hipAngle?.let {
            if (it < 150f) out += Finding(
                code = "skierg_hip_low",
                title = "Недостаточный подсед корпуса",
                detail = "Угол корпус–бедро ${it.toInt()}°. На тренажёре сила создаётся наклоном корпуса и жимом рук; при вертикальном корпусе работает только плечо.",
                severity = Severity.MAJOR,
                drill = "Наклон от таза, «складывание» в шарнире бедра, затем мощный жим руками вниз-назад.",
                metric = "hip_angle",
            )
        }
        computed.torsoLean?.let {
            if (it > 44f) out += Finding(
                code = "skierg_torso_high",
                title = "Корпус завален вперёд",
                detail = "Наклон корпуса ${it.toInt()}° — больше оптимума для double poling. Теряется жёсткость передачи усилия.",
                severity = Severity.MAJOR,
                drill = "Держите грудную клетку над тазом, наклоняйтесь единым блоком без прогиба в пояснице.",
                metric = "torso",
            )
        }
        computed.armAmplitude?.let {
            if (it < 45f) out += Finding(
                code = "skierg_arm_short",
                title = "Короткая проводка рук",
                detail = "Амплитуда кистей ${it.toInt()}% — руки не доходят до бедра и не используют всю длину жима.",
                severity = Severity.MAJOR,
                drill = "Дожимайте рукоятку до бедра, локоть проходит вдоль корпуса; возврат — мягкий, расслабленный.",
                metric = "arm_amp",
            )
        }
        computed.symmetry?.let {
            if (it < 90f) out += Finding(
                code = "skierg_asymmetry",
                title = "Асимметрия жима",
                detail = "Симметрия ${it.toInt()}% — одна сторона отстаёт по амплитуде или темпу. На тренажёре это снижает суммарную мощность.",
                severity = Severity.MAJOR,
                drill = "Отдельные подходы одной рукой, зеркальное видео, счёт «раз-два» на обе стороны.",
                metric = "symmetry",
            )
        }
        computed.cadenceCpm?.let { cadence ->
            if (cadence < 35f) out += Finding(
                code = "skierg_tempo_low",
                title = "Слишком медленный темп",
                detail = "Темп ${cadence.toInt()} цикл/мин. Для тренажёра это чаще затянутый возврат рук; рабочий темп обычно выше.",
                severity = Severity.MINOR,
                drill = "Короткий быстрый возврат рук, не разводите локти; работайте по метроному.",
                metric = "cadence",
            )
            if (cadence > 70f) out += Finding(
                code = "skierg_tempo_high",
                title = "Темп выше рабочего",
                detail = "Темп ${cadence.toInt()} цикл/мин. Следите, чтобы не терять амплитуду жима в погоне за частотой.",
                severity = Severity.MINOR,
                metric = "cadence",
            )
        }
        if (activity.sessionType == com.skicoach.data.SessionType.DRILL) {
            out += Finding(
                code = "skierg_drill_note",
                title = "Отработка упражнения",
                detail = "Оценка условна: сравнивайте с целью упражнения, а не с соревновательным double poling.",
                severity = Severity.POSITIVE,
            )
        }
        return out
    }

    fun note(): String =
        "Тренажёр лыжника (SkiErg): оценка жима руками, наклона и подседа, амплитуды, ритма и симметрии; " +
            "углы коленей не оцениваются как в лыжном ходе."
}

package com.skicoach.analysis

import com.skicoach.data.ActivityContext
import com.skicoach.data.CameraView
import com.skicoach.data.Finding
import com.skicoach.data.Metric
import com.skicoach.data.Severity
import com.skicoach.data.Technique
import kotlin.math.abs
import kotlin.math.roundToInt

data class AnalysisResult(
    val metrics: List<Metric>,
    val findings: List<Finding>,
    val summary: String,
    val score: Int,
)

/**
 * Локальный «тренер»: превращает числовые метрики в понятные замечания
 * и упражнения. Работает без интернета и без API-ключа.
 *
 * Пороговые значения — эвристики, настроенные по распространённым
 * ориентирам для любителей и спортсменов-разрядников. Это не медицинское
 * заключение и не замена живому тренеру.
 */
class LocalCoach(private val calculator: MetricsCalculator = MetricsCalculator()) {

    fun analyze(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        view: CameraView = CameraView.SIDE,
        activity: ActivityContext = ActivityContext(),
    ): AnalysisResult {
        val findings = mutableListOf<Finding>()
        val positives = mutableListOf<Finding>()

        analyzeCadence(technique, computed, findings)
        if (view == CameraView.SIDE) {
            analyzeLegs(technique, computed, findings, positives)
        }
        if (view == CameraView.SIDE) {
            analyzeTorso(technique, computed, findings, positives)
        } else {
            analyzeFrontal(computed, findings, positives)
        }
        analyzeArms(technique, computed, findings, positives)

        if (technique != Technique.CLASSIC_DOUBLE_POLE) {
            analyzeSymmetry(computed, findings)
            analyzeVertical(computed, findings)
        }
        if (view == CameraView.SIDE &&
            (technique == Technique.CLASSIC_DIAGONAL || technique == Technique.SKATE_V1)
        ) {
            analyzePlantLag(computed, findings)
        }
        if (technique == Technique.SKATE_V2) {
            analyzePoleSync(computed, findings)
        }

        val contextual = ContextCoach.filterFindings(findings, activity)
        val ordered = contextual.sortedWith(
            compareBy<Finding> { severityRank(it.severity) }.thenBy { it.tMs ?: Long.MAX_VALUE }
        ) + positives.take(2)

        val score = scoreOf(ordered)
        return AnalysisResult(
            metrics = calculator.toMetrics(computed, technique, view),
            findings = ordered,
            summary = buildSummary(technique, view, score, findings, positives),
            score = score,
        )
    }

    private fun analyzeCadence(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        findings: MutableList<Finding>,
    ) {
        val cadence = computed.cadenceCpm ?: return
        val low = technique.cadenceLow
        val high = technique.cadenceHigh
        val value = cadence.roundToInt()
        val range = "${low.roundToInt()}–${high.roundToInt()}"

        when {
            cadence < low * 0.85f -> findings += Finding(
                code = "cadence_low_crit",
                title = "Слишком низкая частота",
                detail = "Частота $value цикл/мин при ориентире $range. Цикл затянут: лыжник поздно переходит " +
                    "к следующему толчку и теряет набранную скорость.",
                severity = Severity.MAJOR,
                drill = "Короткие отрезки 20–30 с с акцентом на быстрый перенос рук и ног. " +
                    "Метроном или счёт про себя: «раз-и, два-и».",
                metric = "cadence",
            )

            cadence > high * 1.15f -> findings += Finding(
                code = "cadence_high_crit",
                title = "Слишком высокий темп",
                detail = "Частота $value цикл/мин при ориентире $range. Движения дробные, " +
                    "толчок не успевает раскрыться и передать усилие.",
                severity = Severity.MAJOR,
                drill = "Работа над длиной цикла: больше пауза на скольжении, " +
                    "полное разгибание ноги и проводка палки до бедра.",
                metric = "cadence",
            )

            cadence < low -> findings += Finding(
                code = "cadence_low",
                title = "Темп ниже оптимального",
                detail = "Частота $value цикл/мин, ориентир $range. Небольшое ускорение темпа " +
                    "обычно даёт более стабильное скольжение.",
                severity = Severity.MINOR,
                metric = "cadence",
            )

            cadence > high -> findings += Finding(
                code = "cadence_high",
                title = "Темп выше оптимального",
                detail = "Частота $value цикл/мин, ориентир $range. Стоит удлинить цикл, " +
                    "чтобы толчок успевал передать усилие в скольжение.",
                severity = Severity.MINOR,
                metric = "cadence",
            )
        }
    }

    private fun analyzeLegs(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        findings: MutableList<Finding>,
        positives: MutableList<Finding>,
    ) {
        val ext = computed.kneeExt ?: return
        val sides = "L ${deg(computed.kneeExtL)} / R ${deg(computed.kneeExtR)}"
        val text = "Среднее разгибание толчковой ноги — ${ext.roundToInt()}° ($sides)."

        when {
            ext < 135f -> findings += Finding(
                code = "knee_ext_crit",
                title = "Толчок почти без разгибания",
                detail = "$text В конце толчка нога остаётся сильно согнутой — усилие уходит в подсед, " +
                    "а не в продвижение. Это главный ограничитель скорости.",
                severity = Severity.CRITICAL,
                tMs = computed.kneeExtMs,
                drill = "Прыжки из глубокого приседа, выпрыгивания на одной ноге, " +
                    "имитация толчка с полным разгибанием и фиксацией 1–2 с.",
                metric = "knee_ext",
            )

            ext < 150f -> findings += Finding(
                code = "knee_ext_low",
                title = "Недостаточное разгибание ноги",
                detail = "$text Нога не доходит до полного разгибания в конце толчка.",
                severity = Severity.MAJOR,
                tMs = computed.kneeExtMs,
                drill = "Упражнения на «доталкивание»: толчок с акцентом на последнюю треть, " +
                    "прыжки в горку на одной ноге.",
                metric = "knee_ext",
            )

            ext < 160f -> findings += Finding(
                code = "knee_ext_minor",
                title = "Можно разгибать ногу полнее",
                detail = "$text До оптимума 160–175° не хватает ${(160f - ext).roundToInt()}°.",
                severity = Severity.MINOR,
                tMs = computed.kneeExtMs,
                drill = "Контрольные толчки у зеркала/видео: следите за коленом в последней фазе.",
                metric = "knee_ext",
            )
        }

        computed.kneeFlex?.let { flex ->
            if (flex > 125f) {
                findings += Finding(
                    code = "knee_flex_high",
                    title = "Нога не подтягивается под себя",
                    detail = "Минимальное сгибание колена в переносе — ${flex.roundToInt()}°. " +
                        "Прямая нога на махе тормозит и мешает поставить её под центр тяжести.",
                    severity = Severity.MINOR,
                    drill = "Перенос ноги с высоким подниманием колена, имитация без палок.",
                    metric = "knee_flex",
                )
            }
        }

        computed.hipAngle?.let { hip ->
            when {
                hip < 135f -> findings += Finding(
                    code = "hip_crit",
                    title = "Слишком глубокий подсед",
                    detail = "Угол корпус–бедро в конце толчка — ${hip.roundToInt()}°. " +
                        "Низкая посадка «съедает» амплитуду разгибания; таз проваливается, " +
                        "и толчок становится коротким.",
                    severity = Severity.MAJOR,
                    tMs = computed.pushTimes.firstOrNull(),
                    drill = "Подъёмы на носки/прыжки с фиксацией высокой посадки, " +
                        "видеоконтроль высоты таза. Не путать с глубоким подседом перед прыжком.",
                    metric = "hip_angle",
                )

                hip < 150f -> findings += Finding(
                    code = "hip_low",
                    title = "Таз занижен в толчке",
                    detail = "Угол корпус–бедро ${hip.roundToInt()}°. " +
                        "Стоит держать таз выше и разгибаться полнее.",
                    severity = Severity.MINOR,
                    drill = "Имитация с палками: таз выше, корпус «длинный», толчок вверх-вперёд.",
                    metric = "hip_angle",
                )
            }
        }

        if (ext >= 165f) {
            positives += Finding(
                code = "knee_ext_good",
                title = "Отличное разгибание ноги",
                detail = "Толчок завершается почти полным разгибанием (${ext.roundToInt()}°) — " +
                    "усилие передаётся в продвижение, а не в подсед.",
                severity = Severity.POSITIVE,
            )
        }
    }

    private fun analyzeFrontal(
        computed: MetricsCalculator.Computed,
        findings: MutableList<Finding>,
        positives: MutableList<Finding>,
    ) {
        val offset = computed.frontalOffset ?: return
        val value = offset.roundToInt()
        when {
            offset > 15f -> findings += Finding(
                code = "frontal_high",
                title = "Корпус заваливается в сторону",
                detail = "Ось плечи–таз смещена на $value% ширины плеч. При виде спереди/сзади это " +
                    "признак потери баланса и неравномерной нагрузки на ноги.",
                severity = Severity.MAJOR,
                drill = "Баланс на одной лыже, наклон корпуса строго над опорой, видео спереди.",
                metric = "frontal",
            )

            offset > 8f -> findings += Finding(
                code = "frontal_minor",
                title = "Небольшой перекос корпуса",
                detail = "Ось плечи–таз смещена на $value% ширины плеч — стоит выровнять.",
                severity = Severity.MINOR,
                drill = "Упражнения на стабильность таза и перенос веса без завала в сторону.",
                metric = "frontal",
            )

            else -> positives += Finding(
                code = "frontal_good",
                title = "Ровная ось корпуса",
                detail = "Смещение плечи–таз $value% — корпус держится над опорой.",
                severity = Severity.POSITIVE,
            )
        }
    }

    private fun analyzeTorso(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        findings: MutableList<Finding>,
        positives: MutableList<Finding>,
    ) {
        val lean = computed.torsoLean ?: return
        val (idealLow, idealHigh) = when (technique) {
            Technique.CLASSIC_DOUBLE_POLE -> 20f to 44f
            else -> 12f to 34f
        }
        val value = lean.roundToInt()

        when {
            lean > idealHigh + 10f -> findings += Finding(
                code = "torso_high_crit",
                title = "Избыточный наклон корпуса",
                detail = "Средний наклон корпуса $value° при ориентире ${idealLow.roundToInt()}–" +
                    "${idealHigh.roundToInt()}°. Сильный «завал» вперёд перегружает поясницу, " +
                    "мешает разгибанию и работе палками.",
                severity = Severity.MAJOR,
                tMs = computed.maxLeanMs,
                drill = "Упражнения на «длинный» корпус: наклон от бедра, а не от пояса, " +
                    "планка и тяга к поясу для стабилизации.",
                metric = "torso",
            )

            lean > idealHigh -> findings += Finding(
                code = "torso_high",
                title = "Корпус наклонён больше оптимума",
                detail = "Наклон $value°, ориентир ${idealLow.roundToInt()}–${idealHigh.roundToInt()}°. " +
                    "Немного выпрямиться поможет сохранить баланс и добавить разгибания в толчке.",
                severity = Severity.MINOR,
                tMs = computed.maxLeanMs,
                metric = "torso",
            )

            lean < idealLow - 4f -> findings += Finding(
                code = "torso_low",
                title = "Корпус слишком вертикально",
                detail = "Наклон $value° при ориентире ${idealLow.roundToInt()}–${idealHigh.roundToInt()}°. " +
                    "Без наклона вес тела почти не участвует в толчке.",
                severity = Severity.MINOR,
                tMs = computed.maxLeanMs,
                drill = "Наклон от бедра на 15–25°, вес на палки в момент постановки.",
                metric = "torso",
            )

            else -> positives += Finding(
                code = "torso_good",
                title = "Хороший наклон корпуса",
                detail = "Наклон $value° в рабочем коридоре — вес тела помогает толчку.",
                severity = Severity.POSITIVE,
            )
        }
    }

    private fun analyzeArms(
        technique: Technique,
        computed: MetricsCalculator.Computed,
        findings: MutableList<Finding>,
        positives: MutableList<Finding>,
    ) {
        val ideal = if (technique == Technique.CLASSIC_DOUBLE_POLE) 55f else 30f
        computed.armAmplitude?.let { amp ->
            val value = amp.roundToInt()
            when {
                amp < ideal * 0.7f -> findings += Finding(
                    code = "arm_amp_low_crit",
                    title = "Малая амплитуда работы рук",
                    detail = "Кисти проходят всего $value% роста при ориентире от " +
                        "${ideal.roundToInt()}%. Короткая проводка палки — слабый вклад рук в продвижение.",
                    severity = Severity.MAJOR,
                    drill = "Проводка палки до бедра/кармана, «длинные руки»: локоть не разворачивать, " +
                        "толчок заканчивается у бедра.",
                    metric = "arm_amp",
                )

                amp < ideal -> findings += Finding(
                    code = "arm_amp_low",
                    title = "Амплитуду рук можно увеличить",
                    detail = "Ход кистей $value% роста, ориентир от ${ideal.roundToInt()}%.",
                    severity = Severity.MINOR,
                    drill = "Упражнения с акцентом на длинную проводку палки и расслабленный мах.",
                    metric = "arm_amp",
                )

                amp >= ideal + 10f -> positives += Finding(
                    code = "arm_amp_good",
                    title = "Хорошая амплитуда рук",
                    detail = "Кисти проходят $value% роста — палки работают на всю длину.",
                    severity = Severity.POSITIVE,
                )
            }
        }

        if (technique == Technique.CLASSIC_DOUBLE_POLE) {
            computed.elbowAngle?.let { elbow ->
                if (elbow > 155f) {
                    findings += Finding(
                        code = "elbow_straight",
                        title = "Прямые руки при постановке палок",
                        detail = "Угол локтя ${elbow.roundToInt()}° — руки почти выпрямлены. " +
                            "Жёсткие руки не дают дожать палку корпусом и теряют мощность.",
                        severity = Severity.MINOR,
                        drill = "Постановка с мягким локтем (~120°), дожим корпусом, а не руками.",
                        metric = "elbow",
                    )
                }
            }
        }
    }

    private fun analyzeSymmetry(computed: MetricsCalculator.Computed, findings: MutableList<Finding>) {
        val symmetry = computed.symmetry ?: return
        val value = symmetry.roundToInt()
        when {
            symmetry < 80f -> findings += Finding(
                code = "symmetry_low",
                title = "Выраженная асимметрия",
                detail = "Симметрия ${value}% (L ${deg(computed.kneeExtL)} / R ${deg(computed.kneeExtR)}). " +
                    "Одна нога заметно слабее/короче толкает — это и риск перегрузки.",
                severity = Severity.MAJOR,
                drill = "Одноногие толчки, баланс на одной лыже, работа со слабой стороной " +
                    "в отдельном подходе.",
                metric = "symmetry",
            )

            symmetry < 90f -> findings += Finding(
                code = "symmetry_minor",
                title = "Небольшая асимметрия",
                detail = "Симметрия ${value}%. Разница между сторонами уже заметна — " +
                    "стоит выровнять работу ног.",
                severity = Severity.MINOR,
                drill = "Одноногие толчки и переносы, контроль по видео сзади.",
                metric = "symmetry",
            )

            symmetry >= 93f -> {
                // Позитив добавляем отдельно, чтобы не перегружать список.
            }
        }
    }

    private fun analyzeVertical(computed: MetricsCalculator.Computed, findings: MutableList<Finding>) {
        val value = computed.verticalOscillation ?: return
        when {
            value > 24f -> findings += Finding(
                code = "vert_high",
                title = "Лишняя вертикальная работа",
                detail = "Таз проходит ${value.roundToInt()}% роста по вертикали. " +
                    "Много энергии уходит вверх-вниз вместо продвижения вперёд.",
                severity = Severity.MAJOR,
                drill = "Скольжение на одной лыже, «тихий» таз, перенос веса вперёд, а не вверх-вниз.",
                metric = "vert_osc",
            )

            value < 3f -> findings += Finding(
                code = "vert_low",
                title = "Нет переноса веса",
                detail = "Таз почти не меняет высоту (${value.roundToInt()}% роста) — " +
                    "вес не переходит на толчковую ногу/палки.",
                severity = Severity.MINOR,
                drill = "Перенос веса с ноги на ногу, «пружина» в коленях, скольжение на одной лыже.",
                metric = "vert_osc",
            )
        }
    }

    private fun analyzePlantLag(computed: MetricsCalculator.Computed, findings: MutableList<Finding>) {
        val lag = computed.plantLagMs ?: return
        val value = abs(lag).roundToInt()
        val direction = if (lag >= 0f) "позже" else "раньше"
        if (lag > 400f || lag < -400f) {
            findings += Finding(
                code = "plant_lag_high",
                title = "Руки запаздывают относительно ног",
                detail = "Кисти приходят в нижнюю точку в среднем на $value мс $direction окончания толчка ногой. " +
                    "Работа рук и ног рассогласована — теряется общая мощность.",
                severity = Severity.MAJOR,
                drill = "Связка «толчок ногой — постановка палки — проводка»: медленные повторения " +
                    "с хлопком на постановке, видео сбоку.",
                metric = "plant_lag",
            )
        } else if (lag > 250f || lag < -250f) {
            findings += Finding(
                code = "plant_lag_minor",
                title = "Небольшое запаздывание рук",
                detail = "Кисти опускаются на $value мс $direction толчка ногой — есть куда синхронизировать.",
                severity = Severity.MINOR,
                drill = "Акцент на раннюю постановку палки в начале толчка ногой.",
                metric = "plant_lag",
            )
        }
    }

    private fun analyzePoleSync(computed: MetricsCalculator.Computed, findings: MutableList<Finding>) {
        val sync = computed.poleSyncMs ?: return
        when {
            sync > 120f -> findings += Finding(
                code = "pole_async_crit",
                title = "Палки ставятся не одновременно",
                detail = "Разница между кистями ${sync.roundToInt()} мс. При V2 это ломает " +
                    "единый импульс и разворачивает корпус.",
                severity = Severity.MAJOR,
                drill = "Постановка двух палок перед зеркалом, счёт «и-раз», симметричная тяга.",
                metric = "pole_sync",
            )

            sync > 60f -> findings += Finding(
                code = "pole_async",
                title = "Небольшая разница в постановке палок",
                detail = "Кисти приходят в нижнюю точку с разницей ${sync.roundToInt()} мс — " +
                    "можно выровнять.",
                severity = Severity.MINOR,
                drill = "Симметричная постановка палок под счёт, контроль по фронтальному видео.",
                metric = "pole_sync",
            )
        }
    }

    private fun scoreOf(findings: List<Finding>): Int {
        var score = 100
        findings.forEach { finding ->
            score -= when (finding.severity) {
                Severity.CRITICAL -> 20
                Severity.MAJOR -> 12
                Severity.MINOR -> 5
                Severity.POSITIVE -> 0
            }
        }
        return score.coerceIn(0, 100)
    }

    private fun buildSummary(
        technique: Technique,
        view: CameraView,
        score: Int,
        findings: List<Finding>,
        positives: List<Finding>,
    ): String {
        val problems = findings.filter { it.severity != Severity.POSITIVE }
        val top = problems.take(3).joinToString("; ") { it.title.lowercase() }
        val strong = positives.take(2).joinToString("; ") { it.title.lowercase() }

        return buildString {
            append("Оценка техники $score/100. ")
            if (problems.isEmpty()) {
                append("Ключевых ошибок не найдено — техника ${technique.label.lowercase()} выглядит стабильной. ")
            } else {
                append("Что улучшить: $top. ")
            }
            if (strong.isNotBlank()) {
                append("Сильные стороны: $strong.")
            }
            if (view != CameraView.SIDE) {
                append(" Ракурс ${view.label.lowercase()}: наклон корпуса вперёд не оценивается, " +
                    "зато видна симметрия.")
            }
        }.trim()
    }

    private fun severityRank(severity: Severity): Int = when (severity) {
        Severity.CRITICAL -> 0
        Severity.MAJOR -> 1
        Severity.MINOR -> 2
        Severity.POSITIVE -> 3
    }

    private fun deg(value: Float?): String = value?.let { "${it.roundToInt()}°" } ?: "—"
}

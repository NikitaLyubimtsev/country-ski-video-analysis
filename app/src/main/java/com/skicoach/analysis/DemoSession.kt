package com.skicoach.analysis

import com.skicoach.data.Session
import com.skicoach.data.Technique
import java.util.UUID

/**
 * Демонстрационный разбор без записи: позволяет посмотреть, как выглядит
 * результат, без ключа и без съёмки. Значения подобраны как типичные
 * любительские ошибки в попеременном ходе.
 */
object DemoSession {

    fun build(technique: Technique = Technique.CLASSIC_DIAGONAL): Session {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 41f,
            cycleTimeMs = 1463f,
            kneeExtL = 152f,
            kneeExtR = 140f,
            kneeExt = 146f,
            kneeFlexL = 104f,
            kneeFlexR = 96f,
            kneeFlex = 100f,
            hipAngle = 149f,
            torsoLean = 26f,
            symmetry = 82f,
            armAmplitude = 38f,
            verticalOscillation = 7f,
            plantLagMs = 180f,
            maxLeanMs = 12_600L,
            kneeExtMs = 8_400L,
            pushTimes = listOf(8_400L, 11_600L, 14_800L, 18_000L),
        )
        val result = LocalCoach().analyze(technique, computed)
        val biomech = BiomechanicsEngine().fromComputed(computed, technique, confidence = 0.30f)
        return Session(
            id = "demo-${UUID.randomUUID()}",
            createdAt = System.currentTimeMillis(),
            technique = technique,
            durationMs = 24_000L,
            videoPath = null,
            metrics = result.metrics,
            findings = result.findings,
            summary = result.summary,
            score = result.score,
            source = "demo",
            note = "Демонстрационный разбор без видео: так выглядит результат, " +
                "когда человек найден и метрики посчитаны.",
            biomech = biomech,
            pushEvents = computed.pushTimes,
        )
    }
}

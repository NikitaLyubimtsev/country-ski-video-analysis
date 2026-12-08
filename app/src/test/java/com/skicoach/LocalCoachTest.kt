package com.skicoach

import com.skicoach.analysis.LocalCoach
import com.skicoach.analysis.MetricsCalculator
import com.skicoach.data.Severity
import com.skicoach.data.Technique
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCoachTest {

    private val coach = LocalCoach()

    @Test
    fun `weak knee extension is critical`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 45f,
            kneeExtL = 128f,
            kneeExtR = 130f,
            kneeExt = 129f,
            kneeFlex = 100f,
            hipAngle = 160f,
            torsoLean = 20f,
            symmetry = 96f,
            armAmplitude = 95f,
            verticalOscillation = 12f,
        )
        val result = coach.analyze(Technique.CLASSIC_DIAGONAL, computed)

        assertTrue(result.findings.any { it.code == "knee_ext_crit" && it.severity == Severity.CRITICAL })
        assertTrue(result.score < 90)
        assertTrue(result.summary.contains("Оценка техники"))
    }

    @Test
    fun `good metrics produce high score and positive findings`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 45f,
            kneeExtL = 171f,
            kneeExtR = 170f,
            kneeExt = 170.5f,
            kneeFlex = 92f,
            hipAngle = 168f,
            torsoLean = 20f,
            symmetry = 96f,
            armAmplitude = 100f,
            verticalOscillation = 12f,
            plantLagMs = 120f,
        )
        val result = coach.analyze(Technique.CLASSIC_DIAGONAL, computed)

        assertEquals(100, result.score)
        assertTrue(result.findings.any { it.severity == Severity.POSITIVE })
    }

    @Test
    fun `low cadence is flagged`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 25f,
            kneeExtL = 170f,
            kneeExtR = 170f,
            kneeExt = 170f,
            kneeFlex = 95f,
            hipAngle = 165f,
            torsoLean = 20f,
            symmetry = 95f,
            armAmplitude = 90f,
            verticalOscillation = 12f,
        )
        val result = coach.analyze(Technique.CLASSIC_DIAGONAL, computed)

        assertTrue(result.findings.any { it.code == "cadence_low_crit" })
    }

    @Test
    fun `asymmetry is flagged`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 45f,
            kneeExtL = 170f,
            kneeExtR = 140f,
            kneeExt = 155f,
            kneeFlex = 95f,
            hipAngle = 165f,
            torsoLean = 20f,
            symmetry = 78f,
            armAmplitude = 90f,
            verticalOscillation = 12f,
        )
        val result = coach.analyze(Technique.CLASSIC_DIAGONAL, computed)

        assertTrue(result.findings.any { it.code == "symmetry_low" && it.severity == Severity.MAJOR })
    }
}

package com.skicoach

import com.skicoach.analysis.BiomechanicsEngine
import com.skicoach.analysis.MetricsCalculator
import com.skicoach.data.Technique
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BiomechanicsEngineTest {

    private val engine = BiomechanicsEngine()

    @Test
    fun `good metrics give high biomechanical score`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 45f,
            cycleTimeMs = 1333f,
            kneeExtL = 170f,
            kneeExtR = 170f,
            kneeExt = 170f,
            kneeFlex = 90f,
            hipAngle = 166f,
            torsoLean = 22f,
            symmetry = 96f,
            armAmplitude = 42f,
            verticalOscillation = 10f,
            plantLagMs = 120f,
            poleSyncMs = 40f,
            elbowAngle = 120f,
        )
        val profile = engine.fromComputed(computed, Technique.CLASSIC_DIAGONAL)

        assertEquals(5, profile.components.size)
        assertTrue(profile.overall > 80f)
        assertTrue(profile.components.all { it.score > 70f })
        assertTrue(profile.verdict.isNotBlank())
    }

    @Test
    fun `weak metrics lower the score and name the limiting link`() {
        val computed = MetricsCalculator.Computed(
            cadenceCpm = 20f,
            cycleTimeMs = 3000f,
            kneeExtL = 120f,
            kneeExtR = 118f,
            kneeExt = 119f,
            kneeFlex = 150f,
            hipAngle = 125f,
            torsoLean = 55f,
            symmetry = 55f,
            armAmplitude = 8f,
            verticalOscillation = 30f,
            plantLagMs = 650f,
        )
        val profile = engine.fromComputed(computed, Technique.CLASSIC_DIAGONAL)

        assertTrue(profile.overall < 55f)
        assertTrue(profile.verdict.contains("Ограничивающее звено"))
        assertTrue(profile.metrics.any { it.key == "knee_ext" && it.score < 50f })
    }

    @Test
    fun `confidence is reported`() {
        val computed = MetricsCalculator.Computed(kneeExt = 160f, hipAngle = 160f)
        val profile = engine.fromComputed(computed, Technique.SKATE_V2, confidence = 0.2f)
        assertTrue(profile.confidence in 0f..1f)
    }
}

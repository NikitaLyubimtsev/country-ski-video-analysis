package com.skicoach

import com.skicoach.analysis.BiomechanicsEngine
import com.skicoach.analysis.LocalCoach
import com.skicoach.analysis.MetricsCalculator
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraViewTest {

    private fun computed() = MetricsCalculator.Computed(
        cadenceCpm = 45f,
        kneeExtL = 168f,
        kneeExtR = 166f,
        kneeExt = 167f,
        kneeFlex = 95f,
        hipAngle = 165f,
        torsoLean = 50f,
        symmetry = 84f,
        armAmplitude = 40f,
        verticalOscillation = 10f,
        plantLagMs = 600f,
        frontalOffset = 18f,
    )

    @Test
    fun `front view ignores forward lean and checks frontal axis`() {
        val result = LocalCoach().analyze(Technique.CLASSIC_DIAGONAL, computed(), CameraView.FRONT)

        assertTrue(result.findings.any { it.code == "frontal_high" })
        assertFalse(result.findings.any { it.code == "torso_high" || it.code == "torso_low" })
        assertFalse(result.findings.any { it.code == "plant_lag_high" })
        assertFalse(result.metrics.any { it.key == "torso" })
        assertTrue(result.metrics.any { it.key == "frontal" })
    }

    @Test
    fun `side view still checks forward lean`() {
        val result = LocalCoach().analyze(Technique.CLASSIC_DIAGONAL, computed(), CameraView.SIDE)
        assertTrue(result.findings.any { it.code == "torso_high_crit" })
        assertFalse(result.metrics.any { it.key == "frontal" })
    }

    @Test
    fun `biomechanics front view replaces posture metric`() {
        val profile = BiomechanicsEngine().fromComputed(
            computed = computed(),
            technique = Technique.SKATE_V2,
            view = CameraView.FRONT,
        )
        assertTrue(profile.metrics.any { it.key == "frontal" })
        assertFalse(profile.metrics.any { it.key == "torso" })
        assertTrue(profile.notes.any { it.contains("Ракурс") })
    }
}

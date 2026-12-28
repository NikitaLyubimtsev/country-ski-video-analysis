package com.skicoach

import com.skicoach.analysis.MetricsCalculator
import com.skicoach.analysis.SkiTrainerCoach
import com.skicoach.data.ActivityContext
import com.skicoach.data.Equipment
import com.skicoach.data.Finding
import com.skicoach.data.Severity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkiTrainerCoachTest {

    private fun finding(code: String) = Finding(code, "t", "d", Severity.MAJOR)

    @Test
    fun `knee findings are not used on ski erg`() {
        val filtered = SkiTrainerCoach.filterFindings(
            listOf(finding("knee_ext_low"), finding("knee_flex_high"), finding("torso_high"))
        )
        assertFalse(filtered.any { it.code.startsWith("knee_") })
        assertTrue(filtered.any { it.code == "torso_high" })
    }

    @Test
    fun `shallow hinge and short arm pull are flagged`() {
        val computed = MetricsCalculator.Computed(
            hipAngle = 135f,
            armAmplitude = 35f,
            symmetry = 80f,
            cadenceCpm = 45f,
        )
        val findings = SkiTrainerCoach.findings(
            computed,
            ActivityContext(equipment = Equipment.SKI_ERG),
        )
        assertTrue(findings.any { it.code == "skierg_hip_low" })
        assertTrue(findings.any { it.code == "skierg_arm_short" })
        assertTrue(findings.any { it.code == "skierg_asymmetry" })
    }
}

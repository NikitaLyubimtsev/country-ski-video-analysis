package com.skicoach

import com.skicoach.analysis.ContextCoach
import com.skicoach.data.ActivityContext
import com.skicoach.data.Finding
import com.skicoach.data.SessionType
import com.skicoach.data.Severity
import com.skicoach.data.SlopeSteepness
import com.skicoach.data.TerrainType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCoachTest {

    private fun finding(code: String) = Finding(code, "t", "d", Severity.MAJOR)

    @Test
    fun `uphill does not flag high cadence or extra lean`() {
        val context = ActivityContext(terrain = TerrainType.UPHILL, slope = SlopeSteepness.MEDIUM)
        val result = ContextCoach.filterFindings(
            listOf(finding("cadence_high"), finding("torso_high"), finding("knee_ext_low")),
            context,
        )
        assertEquals(listOf("knee_ext_low"), result.map { it.code })
    }

    @Test
    fun `downhill does not flag low cadence`() {
        val context = ActivityContext(terrain = TerrainType.DOWNHILL)
        val result = ContextCoach.filterFindings(
            listOf(finding("cadence_low"), finding("cadence_high"), finding("torso_high")),
            context,
        )
        assertFalse(result.any { it.code == "cadence_low" })
        assertTrue(result.any { it.code == "torso_high" })
    }

    @Test
    fun `drill marks findings as conditional`() {
        val context = ActivityContext(sessionType = SessionType.DRILL)
        val result = ContextCoach.filterFindings(listOf(finding("knee_ext_low")), context)
        assertTrue(result.single().detail.contains("условна"))
    }

    @Test
    fun `bmi computed from profile`() {
        val context = ActivityContext(heightCm = 180, weightKg = 75f)
        assertEquals(23.1f, context.bmi ?: 0f, 0.1f)
    }
}

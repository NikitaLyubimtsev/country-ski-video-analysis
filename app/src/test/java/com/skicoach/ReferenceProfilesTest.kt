package com.skicoach

import com.skicoach.analysis.ReferenceProfiles
import com.skicoach.data.Metric
import com.skicoach.data.Session
import com.skicoach.data.Technique
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReferenceProfilesTest {

    private fun session(
        id: String,
        score: Int,
        kneeExt: Float,
        torso: Float,
        symmetry: Float,
    ) = Session(
        id = id,
        createdAt = 1L,
        technique = Technique.CLASSIC_DIAGONAL,
        durationMs = 10_000L,
        score = score,
        metrics = listOf(
            Metric("knee_ext", "Разгибание ноги", kneeExt, "°"),
            Metric("torso", "Наклон корпуса", torso, "°"),
            Metric("symmetry", "Симметрия", symmetry, "%"),
        ),
        findings = emptyList(),
    )

    @Test
    fun `comparison against built-in norms marks good and bad rows`() {
        val current = session("a", 80, kneeExt = 168f, torso = 23f, symmetry = 70f)
        val rows = ReferenceProfiles.compare(current, null)

        assertTrue(rows.isNotEmpty())
        assertTrue(rows.first { it.key == "knee_ext" }.good == true)
        assertTrue(rows.first { it.key == "symmetry" }.good == false)
        assertTrue(rows.all { it.againstNorms })
    }

    @Test
    fun `comparison with previous session finds who is closer to norms`() {
        val current = session("a", 80, kneeExt = 150f, torso = 23f, symmetry = 96f)
        val better = session("b", 90, kneeExt = 168f, torso = 23f, symmetry = 96f)

        val rows = ReferenceProfiles.compare(current, better)
        val kneeRow = rows.first { it.key == "knee_ext" }

        assertFalse(kneeRow.good!!)
        assertTrue(kneeRow.delta < 0f)
        assertFalse(kneeRow.againstNorms)
        assertTrue(ReferenceProfiles.advantage(rows) == 1)
    }
}

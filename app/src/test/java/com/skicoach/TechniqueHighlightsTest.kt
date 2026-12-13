package com.skicoach

import com.skicoach.analysis.TechniqueHighlights
import com.skicoach.data.CameraView
import com.skicoach.data.Finding
import com.skicoach.data.Metric
import com.skicoach.data.Session
import com.skicoach.data.Severity
import com.skicoach.data.Technique
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TechniqueHighlightsTest {

    private fun session(
        metrics: List<Metric>,
        findings: List<Finding> = emptyList(),
        view: CameraView = CameraView.SIDE,
    ) = Session(
        id = "test",
        createdAt = 0L,
        technique = Technique.SKATE_V2,
        durationMs = 10_000L,
        metrics = metrics,
        findings = findings,
        view = view,
    )

    @Test
    fun `critical knee finding colors both legs`() {
        val session = session(
            metrics = listOf(
                Metric("knee_ext", "Разгибание", 140f, "°", good = false),
                Metric("torso", "Наклон", 20f, "°", good = true),
            ),
            findings = listOf(
                Finding("knee_ext_crit", "Колено", "Мало", Severity.CRITICAL),
            ),
        )

        val links = TechniqueHighlights.forSession(session)

        assertTrue(links.any { it.from == 23 && it.to == 25 && it.severity == Severity.CRITICAL })
        assertTrue(links.any { it.from == 24 && it.to == 26 && it.severity == Severity.CRITICAL })
        assertTrue(links.none { it.from == 11 && it.to == 12 })
    }

    @Test
    fun `frontal offset colors torso axis`() {
        val session = session(
            metrics = listOf(
                Metric("frontal", "Ось корпуса", 14f, "%", good = false),
            ),
            view = CameraView.FRONT,
        )

        val links = TechniqueHighlights.forSession(session).toSet()

        assertTrue(links.any { it.from == 11 && it.to == 23 })
        assertTrue(links.any { it.from == 12 && it.to == 24 })
        assertEquals(Severity.MAJOR, links.first { it.from == 11 && it.to == 23 }.severity)
    }
}

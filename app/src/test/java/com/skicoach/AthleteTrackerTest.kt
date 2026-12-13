package com.skicoach

import com.skicoach.analysis.Appearance
import com.skicoach.analysis.AthleteSeed
import com.skicoach.analysis.AthleteTracker
import com.skicoach.analysis.BBox
import com.skicoach.analysis.CandidateFrame
import com.skicoach.analysis.PoseCandidate
import com.skicoach.data.Landmark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AthleteTrackerTest {

    private fun candidate(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        visibility: Float = 0.9f,
        appearance: Appearance? = null,
    ): PoseCandidate {
        val landmarks = MutableList(33) { Landmark(x, y, 0f, 1f) }
        return PoseCandidate(landmarks, BBox(x, y, x + width, y + height), visibility, appearance)
    }

    private fun appearance(vararg bins: Int): Appearance {
        val values = FloatArray(64)
        bins.forEach { values[it] = 1f }
        return Appearance.fromBins(values)
    }

    @Test
    fun `keeps the same athlete when detections change order`() {
        val frames = (0 until 10).map { index ->
            val target = candidate(0.10f + index * 0.02f, 0.20f, 0.28f, 0.60f)
            val other = candidate(0.70f - index * 0.01f, 0.25f, 0.18f, 0.45f)
            CandidateFrame(
                tMs = index * 100L,
                candidates = if (index % 2 == 0) listOf(target, other) else listOf(other, target),
            )
        }

        val result = AthleteTracker().track(frames)

        assertTrue(result.frames.all { it.landmarks.isNotEmpty() })
        assertEquals(2, result.info.peopleMax)
        assertEquals(2, result.info.tracks)
        // Выбран крупный спортсмен, который шёл слева.
        assertTrue(result.frames.first().landmarks.first().x < 0.2f)
        assertTrue(result.frames.last().landmarks.first().x > 0.25f)
        assertTrue(result.info.coverage > 0.95f)
    }

    @Test
    fun `survives short occlusion gaps`() {
        val frames = (0 until 10).map { index ->
            val targetVisible = index !in 4..5
            val candidates = mutableListOf(candidate(0.72f, 0.25f, 0.15f, 0.40f))
            if (targetVisible) {
                candidates.add(candidate(0.10f + index * 0.015f, 0.20f, 0.30f, 0.60f))
            }
            CandidateFrame(index * 100L, candidates)
        }

        val result = AthleteTracker().track(frames)

        assertEquals(0.8f, result.info.coverage, 0.05f)
        assertTrue(result.frames[4].landmarks.isNotEmpty())
        assertTrue(result.frames[4].landmarks.first().visibility < 0.9f)
        assertTrue(result.frames[6].landmarks.isNotEmpty())
    }

    @Test
    fun `manual seed picks the tapped athlete even if another is larger`() {
        val frames = (0 until 10).map { index ->
            val big = candidate(0.05f + index * 0.01f, 0.20f, 0.40f, 0.70f)
            val small = candidate(0.70f, 0.30f, 0.12f, 0.30f)
            CandidateFrame(
                tMs = index * 100L,
                candidates = if (index % 2 == 0) listOf(big, small) else listOf(small, big),
            )
        }
        val seed = AthleteSeed(tMs = 500L, bbox = BBox(0.70f, 0.30f, 0.82f, 0.60f))

        val result = AthleteTracker().track(frames, seed)

        assertTrue(result.frames.first().landmarks.first().x > 0.6f)
        assertTrue(result.info.message.contains("вручную"))
    }

    @Test
    fun `appearance keeps identity when athletes cross`() {
        val red = appearance(0)
        val blue = appearance(63)
        val frames = (0 until 14).map { index ->
            val target = candidate(
                x = 0.08f + index * 0.035f,
                y = 0.20f,
                width = 0.18f,
                height = 0.45f,
                appearance = red,
            )
            val other = candidate(
                x = 0.72f - index * 0.035f,
                y = 0.22f,
                width = 0.18f,
                height = 0.45f,
                appearance = blue,
            )
            CandidateFrame(
                tMs = index * 100L,
                candidates = if (index % 2 == 0) listOf(target, other) else listOf(other, target),
            )
        }
        val seed = AthleteSeed(
            tMs = 0L,
            bbox = BBox(0.08f, 0.20f, 0.26f, 0.65f),
            appearance = red,
        )

        val result = AthleteTracker().track(frames, seed)

        // Цель ушла вправо, чужой — влево; после пересечения трек не должен
        // перескочить на синего.
        assertTrue(result.frames.last().landmarks.first().x > 0.5f)
        assertTrue(result.info.message.contains("внешнему виду"))
    }

    @Test
    fun `empty frames produce zero coverage`() {
        val frames = (0 until 5).map { CandidateFrame(it * 100L, emptyList()) }
        val result = AthleteTracker().track(frames)
        assertEquals(0f, result.info.coverage, 0.001f)
        assertEquals(0, result.info.tracks)
    }
}

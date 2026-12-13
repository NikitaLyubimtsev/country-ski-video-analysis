package com.skicoach

import com.skicoach.analysis.BBox
import com.skicoach.analysis.PoseCandidate
import com.skicoach.analysis.deduplicatePoses
import com.skicoach.data.Landmark
import org.junit.Assert.assertEquals
import org.junit.Test

class PoseDedupTest {

    private fun candidate(left: Float, top: Float, width: Float, height: Float): PoseCandidate {
        val points = List(33) { Landmark(left, top, 0f, 1f) }
        return PoseCandidate(points, BBox(left, top, left + width, top + height), 0.9f)
    }

    @Test
    fun `duplicate pose of the same person is merged`() {
        val big = candidate(0.2f, 0.2f, 0.3f, 0.6f)
        val duplicate = candidate(0.21f, 0.21f, 0.29f, 0.58f)
        val other = candidate(0.7f, 0.25f, 0.2f, 0.5f)

        val result = deduplicatePoses(listOf(duplicate, other, big))

        assertEquals(2, result.size)
        assertEquals(0.3f, result[0].bbox.width, 0.001f)
    }

    @Test
    fun `separate athletes are kept`() {
        val first = candidate(0.1f, 0.2f, 0.2f, 0.5f)
        val second = candidate(0.6f, 0.2f, 0.2f, 0.5f)

        assertEquals(2, deduplicatePoses(listOf(first, second)).size)
    }
}

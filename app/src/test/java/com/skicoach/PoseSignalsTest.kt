package com.skicoach

import com.skicoach.analysis.PoseSignals
import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseSignalsTest {

    @Test
    fun `straight leg gives 180 degrees`() {
        val landmarks = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0f) }
        landmarks[PoseIndex.LEFT_HIP] = Landmark(0.5f, 0.4f, 0f, 1f)
        landmarks[PoseIndex.LEFT_KNEE] = Landmark(0.5f, 0.6f, 0f, 1f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(0.5f, 0.8f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(0.55f, 0.4f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_KNEE] = Landmark(0.55f, 0.6f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(0.55f, 0.8f, 0f, 1f)

        val angle = PoseSignals.kneeAngle(landmarks, com.skicoach.analysis.Side.LEFT, 1000, 1000)
        assertEquals(180f, angle!!, 0.5f)
    }

    @Test
    fun `signals produce one point per frame`() {
        val landmarks = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0f) }
        landmarks[PoseIndex.NOSE] = Landmark(0.5f, 0.1f, 0f, 1f)
        landmarks[PoseIndex.LEFT_HIP] = Landmark(0.5f, 0.4f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_HIP] = Landmark(0.55f, 0.4f, 0f, 1f)
        landmarks[PoseIndex.LEFT_SHOULDER] = Landmark(0.45f, 0.2f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_SHOULDER] = Landmark(0.55f, 0.2f, 0f, 1f)
        landmarks[PoseIndex.LEFT_KNEE] = Landmark(0.45f, 0.6f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_KNEE] = Landmark(0.55f, 0.6f, 0f, 1f)
        landmarks[PoseIndex.LEFT_ANKLE] = Landmark(0.45f, 0.8f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_ANKLE] = Landmark(0.55f, 0.8f, 0f, 1f)
        landmarks[PoseIndex.LEFT_WRIST] = Landmark(0.4f, 0.35f, 0f, 1f)
        landmarks[PoseIndex.RIGHT_WRIST] = Landmark(0.6f, 0.35f, 0f, 1f)

        val frames = (0 until 5).map { PoseFrame(it * 100L, landmarks) }
        val signals = PoseSignals.compute(frames, 1000, 1000)

        assertEquals(5, signals.knee.size)
        assertEquals(5, signals.hipHeight.size)
        assertEquals(5, signals.wrist.size)
        assertEquals(5, signals.lean.size)
        assertTrue(signals.knee.all { it.left != null && it.right != null })
    }
}

package com.skicoach

import com.skicoach.analysis.PhaseDetector
import com.skicoach.data.Technique
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PhaseDetectorTest {

    private val detector = PhaseDetector()

    @Test
    fun `cadence is estimated from alternating knee extension peaks`() {
        val fps = 10f
        val stepMs = 100L
        val count = 100
        val times = LongArray(count) { it * stepMs }
        val periodMs = 1400f
        val kneeL = FloatArray(count) { index ->
            val phase = 2f * PI.toFloat() * (times[index] % periodMs.toLong()) / periodMs
            (130f + 40f * sin(phase))
        }
        val kneeR = FloatArray(count) { index ->
            val phase = 2f * PI.toFloat() * (times[index] % periodMs.toLong()) / periodMs + PI.toFloat()
            (130f + 40f * sin(phase))
        }
        val flat = FloatArray(count) { 0f }

        val result = detector.detectFromSignals(
            times = times,
            kneeL = kneeL,
            kneeR = kneeR,
            ankleL = flat,
            ankleR = flat,
            wristL = flat,
            wristR = flat,
            fps = fps,
            technique = Technique.CLASSIC_DIAGONAL,
        )

        assertNotNull(result.cadenceCpm)
        assertEquals(42.8f, result.cadenceCpm!!, 6f)
    }

    @Test
    fun `double poling cadence is estimated from wrist strokes`() {
        val fps = 10f
        val count = 100
        val times = LongArray(count) { it * 100L }
        val periodMs = 1000f
        val wristL = FloatArray(count) { index ->
            (100f + 40f * sin(2f * PI.toFloat() * (times[index] % periodMs.toLong()) / periodMs))
        }
        val wristR = wristL.copyOf()
        val flat = FloatArray(count) { 0f }

        val result = detector.detectFromSignals(
            times = times,
            kneeL = flat,
            kneeR = flat,
            ankleL = flat,
            ankleR = flat,
            wristL = wristL,
            wristR = wristR,
            fps = fps,
            technique = Technique.CLASSIC_DOUBLE_POLE,
        )

        assertNotNull(result.cadenceCpm)
        assertEquals(60f, result.cadenceCpm!!, 8f)
    }

    @Test
    fun `noisy static signal gives no cadence`() {
        val count = 50
        val times = LongArray(count) { it * 100L }
        val random = java.util.Random(42)
        val signal = FloatArray(count) { 150f + random.nextFloat() }
        val result = detector.detectFromSignals(
            times = times,
            kneeL = signal,
            kneeR = signal,
            ankleL = signal,
            ankleR = signal,
            wristL = signal,
            wristR = signal,
            fps = 10f,
            technique = Technique.CLASSIC_DIAGONAL,
        )
        assertNull(result.cadenceCpm)
    }
}

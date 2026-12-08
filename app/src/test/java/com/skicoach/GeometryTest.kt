package com.skicoach

import com.skicoach.analysis.Geometry
import com.skicoach.analysis.Pt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {

    @Test
    fun `angle at straight knee is 180`() {
        val angle = Geometry.angle(Pt(0f, 0f), Pt(0f, 10f), Pt(0f, 20f))
        assertEquals(180f, angle, 0.5f)
    }

    @Test
    fun `angle at right bend is 90`() {
        val angle = Geometry.angle(Pt(0f, 0f), Pt(0f, 10f), Pt(10f, 10f))
        assertEquals(90f, angle, 0.5f)
    }

    @Test
    fun `torso lean is zero when upright`() {
        assertEquals(0f, Geometry.torsoLeanDeg(Pt(0f, 100f), Pt(0f, 50f)), 0.5f)
    }

    @Test
    fun `torso lean is positive when shoulders ahead`() {
        val lean = Geometry.torsoLeanDeg(Pt(0f, 100f), Pt(20f, 60f))
        assertTrue(lean > 0f)
    }

    @Test
    fun `find peaks detects periodic maxima`() {
        val signal = FloatArray(100) { i -> (10 * kotlin.math.sin(i * 0.5)).toFloat() }
        val peaks = Geometry.findPeaks(signal, minProminence = 2f, minDistance = 5)
        assertTrue(peaks.size >= 5)
        assertTrue(peaks.all { signal[it] > 8f })
    }

    @Test
    fun `find peaks respects minimal distance`() {
        val signal = FloatArray(100) { i -> if (i % 10 == 0) 10f else 0f }
        val peaks = Geometry.findPeaks(signal, minProminence = 1f, minDistance = 6)
        val distances = peaks.zipWithNext { a, b -> b - a }
        assertTrue(distances.all { it >= 6 })
    }
}

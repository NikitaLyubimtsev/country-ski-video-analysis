package com.skicoach

import com.skicoach.analysis.fillCenterTransform
import org.junit.Assert.assertEquals
import org.junit.Test

class PoseProjectionTest {

    @Test
    fun `center of frame maps to center of view`() {
        val transform = fillCenterTransform(
            viewWidth = 1080f,
            viewHeight = 2400f,
            frameWidth = 480,
            frameHeight = 640,
        )
        assertEquals(3.75f, transform.scale, 0.001f)
        assertEquals(540f, transform.mapX(240f), 0.5f)
        assertEquals(1200f, transform.mapY(320f), 0.5f)
    }

    @Test
    fun `matching aspect ratio has no offsets`() {
        val transform = fillCenterTransform(1080f, 1920f, 480, 853)
        assertEquals(540f, transform.mapX(240f), 1f)
        assertEquals(960f, transform.mapY(426.5f), 1f)
    }

    @Test
    fun `invalid frame returns identity`() {
        val transform = fillCenterTransform(1080f, 2400f, 0, 0)
        assertEquals(1f, transform.scale, 0.001f)
        assertEquals(10f, transform.mapX(10f), 0.001f)
    }
}

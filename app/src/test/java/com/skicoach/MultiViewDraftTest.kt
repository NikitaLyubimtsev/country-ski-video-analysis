package com.skicoach

import com.skicoach.data.CameraView
import com.skicoach.data.MultiViewCapture
import com.skicoach.data.MultiViewDraft
import com.skicoach.data.Technique
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiViewDraftTest {

    @Test
    fun `draft is complete only when all views captured`() {
        val draft = MultiViewDraft(
            technique = Technique.CLASSIC_DIAGONAL,
            views = listOf(CameraView.SIDE, CameraView.FRONT),
        )
        assertFalse(draft.isComplete())

        draft.put(MultiViewCapture(CameraView.SIDE, "side.mp4", null))
        assertEquals(1, draft.capturedCount())
        assertFalse(draft.isComplete())

        draft.put(MultiViewCapture(CameraView.FRONT, "front.mp4", null))
        assertTrue(draft.isComplete())

        draft.remove(CameraView.FRONT)
        assertFalse(draft.isComplete())
        assertEquals(1, draft.capturedCount())
    }
}

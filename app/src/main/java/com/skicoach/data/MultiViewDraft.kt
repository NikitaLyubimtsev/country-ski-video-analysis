package com.skicoach.data

import com.skicoach.analysis.AthleteSeed

data class MultiViewCapture(
    val view: CameraView,
    val videoPath: String,
    val seed: AthleteSeed?,
)

/**
 * Черновик мультиракурсного разбора: один ход, 2–3 ракурса и по одному
 * видео на каждый. Живёт в памяти до завершения анализа.
 */
class MultiViewDraft(
    val technique: Technique,
    val views: List<CameraView>,
) {
    private val captures = LinkedHashMap<CameraView, MultiViewCapture>()

    fun captureFor(view: CameraView): MultiViewCapture? = captures[view]

    fun put(capture: MultiViewCapture) {
        captures[capture.view] = capture
    }

    fun remove(view: CameraView) {
        captures.remove(view)
    }

    fun isComplete(): Boolean = views.all { captures.containsKey(it) }

    fun capturedCount(): Int = views.count { captures.containsKey(it) }
}

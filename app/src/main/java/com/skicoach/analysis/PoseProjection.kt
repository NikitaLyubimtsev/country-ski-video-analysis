package com.skicoach.analysis

import kotlin.math.max

/** Пересчёт координат кадра в координаты вью с центрированным кропом (FILL_CENTER). */
data class FitTransform(val scale: Float, val dx: Float, val dy: Float) {
    fun mapX(frameX: Float): Float = dx + frameX * scale
    fun mapY(frameY: Float): Float = dy + frameY * scale
}

fun fillCenterTransform(
    viewWidth: Float,
    viewHeight: Float,
    frameWidth: Int,
    frameHeight: Int,
): FitTransform {
    if (viewWidth <= 0f || viewHeight <= 0f || frameWidth <= 0 || frameHeight <= 0) {
        return FitTransform(1f, 0f, 0f)
    }
    val scale = max(viewWidth / frameWidth, viewHeight / frameHeight)
    return FitTransform(
        scale = scale,
        dx = (viewWidth - frameWidth * scale) / 2f,
        dy = (viewHeight - frameHeight * scale) / 2f,
    )
}

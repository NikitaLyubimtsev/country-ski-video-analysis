package com.skicoach.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.skicoach.analysis.LivePose
import com.skicoach.analysis.fillCenterTransform
import com.skicoach.data.POSE_CONNECTIONS
import com.skicoach.ui.theme.Lime

private val JOINTS = setOf(0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32)

/**
 * Рисует живой скелет поверх превью камеры. Превью растягивается с
 * центрированным кропом (FILL_CENTER), поэтому координаты кадра
 * пересчитываются тем же масштабом max(w/fw, h/fh).
 */
@Composable
fun LivePoseOverlay(
    pose: LivePose?,
    modifier: Modifier = Modifier,
    color: Color = Lime,
) {
    Canvas(modifier = modifier) {
        if (pose == null || pose.landmarks.size < 33 || pose.frameWidth <= 0 || pose.frameHeight <= 0) {
            return@Canvas
        }
        val frameW = pose.frameWidth.toFloat()
        val frameH = pose.frameHeight.toFloat()
        val transform = fillCenterTransform(size.width, size.height, pose.frameWidth, pose.frameHeight)

        fun point(index: Int): Offset? {
            val lm = pose.landmarks.getOrNull(index) ?: return null
            if (lm.visibility < 0.4f) return null
            return Offset(
                transform.mapX(lm.x * frameW),
                transform.mapY(lm.y * frameH),
            )
        }

        POSE_CONNECTIONS.forEach { (a, b) ->
            val start = point(a) ?: return@forEach
            val end = point(b) ?: return@forEach
            drawLine(
                color = color.copy(alpha = 0.9f),
                start = start,
                end = end,
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        JOINTS.forEach { index ->
            point(index)?.let { offset ->
                drawCircle(color = color, radius = 4.dp.toPx(), center = offset)
            }
        }
    }
}

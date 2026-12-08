package com.skicoach.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import com.skicoach.data.POSE_CONNECTIONS
import com.skicoach.data.PoseFrame
import com.skicoach.ui.theme.Lime
import kotlin.math.min

private val JOINT_INDICES = setOf(
    0, 11, 12, 13, 14, 15, 16, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32,
)

/**
 * Рисует скелет поверх кадра. Координаты точек нормализованы (0..1)
 * и соответствуют повёрнутому кадру, поэтому пересчитываются в пиксели
 * с учётом вписывания видео в контейнер.
 */
@Composable
fun PoseOverlay(
    frame: PoseFrame?,
    videoWidth: Int,
    videoHeight: Int,
    modifier: Modifier = Modifier,
    color: Color = Lime,
) {
    Canvas(modifier = modifier) {
        if (frame == null || frame.landmarks.size < 33 || videoWidth <= 0 || videoHeight <= 0) return@Canvas

        val scale = min(size.width / videoWidth, size.height / videoHeight)
        val dx = (size.width - videoWidth * scale) / 2f
        val dy = (size.height - videoHeight * scale) / 2f

        fun point(index: Int): Offset? {
            val lm = frame.landmarks.getOrNull(index) ?: return null
            if (lm.visibility < 0.35f) return null
            return Offset(dx + lm.x * videoWidth * scale, dy + lm.y * videoHeight * scale)
        }

        val stroke = 3.dp.toPx()
        POSE_CONNECTIONS.forEach { (a, b) ->
            val start = point(a) ?: return@forEach
            val end = point(b) ?: return@forEach
            drawLine(
                color = color.copy(alpha = 0.9f),
                start = start,
                end = end,
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        JOINT_INDICES.forEach { index ->
            point(index)?.let { offset ->
                drawCircle(color = color, radius = 3.5.dp.toPx(), center = offset)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.35f),
                    radius = 5.5.dp.toPx(),
                    center = offset,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                )
            }
        }
    }
}

package com.skicoach.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skicoach.data.BiomechComponent
import com.skicoach.ui.theme.Lime
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Радар биомеханических компонентов (0..100). Пять осей, сетка 25/50/75/100.
 */
@Composable
fun BiomechRadar(
    components: List<BiomechComponent>,
    modifier: Modifier = Modifier,
    color: Color = Lime,
) {
    Canvas(modifier = modifier) {
        if (components.size < 3) return@Canvas
        val count = components.size
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = min(size.width, size.height) * 0.30f
        val step = (Math.PI * 2 / count).toFloat()
        val start = -Math.PI.toFloat() / 2f

        fun point(index: Int, fraction: Float): Offset {
            val angle = start + step * index
            return Offset(
                center.x + cos(angle) * radius * fraction,
                center.y + sin(angle) * radius * fraction,
            )
        }

        val gridColor = Color(0xFF2C3743)
        for (ring in 1..4) {
            val path = Path()
            for (index in 0 until count) {
                val p = point(index, ring / 4f)
                if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
            drawPath(path, color = gridColor, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
        for (index in 0 until count) {
            drawLine(
                color = gridColor,
                start = center,
                end = point(index, 1f),
                strokeWidth = 1.dp.toPx(),
            )
        }

        val dataPath = Path()
        components.forEachIndexed { index, component ->
            val fraction = (component.score / 100f).coerceIn(0f, 1f)
            val p = point(index, fraction)
            if (index == 0) dataPath.moveTo(p.x, p.y) else dataPath.lineTo(p.x, p.y)
        }
        dataPath.close()
        drawPath(dataPath, color = color.copy(alpha = 0.18f))
        drawPath(
            dataPath,
            color = color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()),
        )
        components.forEachIndexed { index, component ->
            val fraction = (component.score / 100f).coerceIn(0f, 1f)
            drawCircle(color = color, radius = 3.dp.toPx(), center = point(index, fraction))
        }

        val paint = Paint().apply {
            isAntiAlias = true
            textSize = 10.sp.toPx()
            this.color = Color(0xFF9AA7B4).toArgb()
            textAlign = Paint.Align.CENTER
        }
        val labelRadius = radius + 16.dp.toPx()
        components.forEachIndexed { index, component ->
            val angle = start + step * index
            val x = center.x + cos(angle) * labelRadius
            val y = center.y + sin(angle) * labelRadius + paint.textSize / 3f
            drawContext.canvas.nativeCanvas.drawText(component.label, x, y, paint)
        }
    }
}

package com.skicoach.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skicoach.analysis.PoseSignals
import com.skicoach.analysis.SignalPoint
import com.skicoach.data.Session
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Ice
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import com.skicoach.ui.theme.Warn
import com.skicoach.util.formatMetric
import kotlin.math.abs

private enum class ChartSignal(val label: String, val unit: String) {
    KNEES("Колени", "°"),
    HIP("Таз", "% роста"),
    WRISTS("Кисти", "% роста"),
    LEAN("Корпус", "°"),
}

/**
 * Графики динамики: углы коленей, высота таза, ход кистей, наклон корпуса.
 * Вертикальные штрихи — моменты толчков ногами.
 */
@Composable
fun MetricChartCard(session: Session) {
    var signal by rememberSaveable(session.id) { mutableStateOf(ChartSignal.KNEES) }
    val width = session.videoWidth.takeIf { it > 0 } ?: 1000
    val height = session.videoHeight.takeIf { it > 0 } ?: 1000
    val signals = remember(session.id, width, height) {
        PoseSignals.compute(session.pose, width, height)
    }
    val duration = signals.durationMs.takeIf { it > 0 } ?: session.durationMs

    Card(
        colors = CardDefaults.cardColors(
            containerColor = CardBg,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text("Графики метрик", style = MaterialTheme.typography.titleMedium)
            Text(
                "Динамика по кадрам; штрихи — моменты толчков",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChartSignal.entries.forEach { item ->
                    FilterChip(
                        selected = signal == item,
                        onClick = { signal = item },
                        label = { Text(item.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Lime.copy(alpha = 0.18f),
                            selectedLabelColor = Lime,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (session.pose.isEmpty()) {
                Text(
                    "Для этого разбора нет данных позы — графики недоступны.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 18.dp),
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp),
                ) {
                    val series = when (signal) {
                        ChartSignal.KNEES -> listOf(
                            Series(signals.knee, Ice, "L"),
                            Series(signals.knee, Warn, "R", right = true),
                        )
                        ChartSignal.HIP -> listOf(Series(signals.hipHeight, Lime, "таз"))
                        ChartSignal.WRISTS -> listOf(
                            Series(signals.wrist, Ice, "L"),
                            Series(signals.wrist, Warn, "R", right = true),
                        )
                        ChartSignal.LEAN -> listOf(Series(signals.lean, Lime, "наклон"))
                    }
                    drawChart(
                        series = series,
                        durationMs = duration.coerceAtLeast(1L),
                        pushEvents = session.pushEvents,
                        unit = signal.unit,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (signal) {
                        ChartSignal.KNEES, ChartSignal.WRISTS -> {
                            LegendDot(Ice, "левая")
                            LegendDot(Warn, "правая")
                        }
                        else -> LegendDot(Lime, "значение")
                    }
                    Text(
                        "норма — на карточках метрик",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }
            }
        }
    }
}

private data class Series(
    val points: List<SignalPoint>,
    val color: Color,
    val label: String,
    val right: Boolean = false,
)

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChart(
    series: List<Series>,
    durationMs: Long,
    pushEvents: List<Long>,
    unit: String,
) {
    val values = buildList {
        series.forEach { item ->
            item.points.forEach { point ->
                val value = if (item.right) point.right else point.left
                if (value != null) add(value)
            }
        }
    }
    if (values.isEmpty()) return
    var minValue = values.min()
    var maxValue = values.max()
    if (abs(maxValue - minValue) < 0.5f) {
        minValue -= 1f
        maxValue += 1f
    }
    val margin = (maxValue - minValue) * 0.12f
    minValue -= margin
    maxValue += margin

    val leftPad = 34.dp.toPx()
    val bottomPad = 20.dp.toPx()
    val topPad = 10.dp.toPx()
    val chartWidth = size.width - leftPad - 8.dp.toPx()
    val chartHeight = size.height - bottomPad - topPad

    val gridPaint = Paint().apply {
        isAntiAlias = true
        textSize = 9.sp.toPx()
        color = Color(0xFF7E8B99).toArgb()
        textAlign = Paint.Align.RIGHT
    }
    val axisPaint = Paint().apply {
        isAntiAlias = true
        textSize = 9.sp.toPx()
        color = Color(0xFF7E8B99).toArgb()
        textAlign = Paint.Align.CENTER
    }

    for (step in 0..2) {
        val y = topPad + chartHeight * step / 2f
        drawLine(
            color = Color(0xFF2A333D),
            start = Offset(leftPad, y),
            end = Offset(size.width - 8.dp.toPx(), y),
            strokeWidth = 1.dp.toPx(),
        )
        val value = maxValue - (maxValue - minValue) * step / 2f
        drawContext.canvas.nativeCanvas.drawText(
            formatMetric(value),
            leftPad - 6.dp.toPx(),
            y + 3.dp.toPx(),
            gridPaint,
        )
    }

    val timeLabels = listOf(0f, durationMs / 2f, durationMs.toFloat())
    timeLabels.forEach { time ->
        val x = leftPad + chartWidth * (time / durationMs).coerceIn(0f, 1f)
        val text = when {
            time >= durationMs -> "${(time / 1000f).toInt()} с"
            time <= 0f -> "0"
            else -> "${(time / 1000f).toInt()} с"
        }
        drawContext.canvas.nativeCanvas.drawText(text, x, size.height - 4.dp.toPx(), axisPaint)
    }

    pushEvents.forEach { t ->
        val x = leftPad + chartWidth * (t.toFloat() / durationMs).coerceIn(0f, 1f)
        drawLine(
            color = Color(0xFF8FB3FF).copy(alpha = 0.35f),
            start = Offset(x, topPad),
            end = Offset(x, topPad + chartHeight),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
        )
    }

    series.forEach { item ->
        var previous: Offset? = null
        item.points.forEach { point ->
            val value = if (item.right) point.right else point.left
            if (value == null) {
                previous = null
                return@forEach
            }
            val x = leftPad + chartWidth * (point.tMs.toFloat() / durationMs).coerceIn(0f, 1f)
            val y = topPad + chartHeight * (1f - (value - minValue) / (maxValue - minValue))
            val current = Offset(x, y)
            previous?.let { start ->
                drawLine(item.color, start, current, strokeWidth = 2.dp.toPx())
            }
            previous = current
        }
    }

    drawContext.canvas.nativeCanvas.drawText(
        unit,
        leftPad,
        topPad - 2.dp.toPx(),
        gridPaint.apply { textAlign = Paint.Align.LEFT },
    )
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(color, CircleShape),
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}

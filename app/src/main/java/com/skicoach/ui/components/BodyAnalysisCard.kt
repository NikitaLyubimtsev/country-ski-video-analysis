package com.skicoach.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.skicoach.analysis.LinkHighlight
import com.skicoach.analysis.PoseSignals
import com.skicoach.analysis.TechniqueHighlights
import com.skicoach.data.CameraView
import com.skicoach.data.Landmark
import com.skicoach.data.POSE_CONNECTIONS
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex
import com.skicoach.data.Session
import com.skicoach.data.Severity
import com.skicoach.ui.theme.CardBg
import com.skicoach.ui.theme.Danger
import com.skicoach.ui.theme.Ice
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.Success
import com.skicoach.ui.theme.TextMuted
import com.skicoach.ui.theme.Warn
import com.skicoach.util.formatMetric
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private enum class AnalysisGroup(val label: String, val hint: String) {
    LEGS("Ноги", "Разгибание, сгибание и подсед: колено и тазобедренный сустав"),
    ARMS("Руки", "Проводка палки, амплитуда и синхронность постановки"),
    TORSO("Корпус", "Наклон от бедра и угол корпус–бедро в толчке"),
    SYMMETRY("Симметрия", "Сравнение левой и правой стороны по углам и таймингу"),
    RHYTHM("Ритм", "Частота, длительность цикла и стабильность темпа"),
}

private val LEG_CONNECTIONS = listOf(
    23 to 25, 25 to 27, 27 to 31,
    24 to 26, 26 to 28, 28 to 32,
)
private val LEFT_LEG = listOf(23 to 25, 25 to 27, 27 to 31)
private val RIGHT_LEG = listOf(24 to 26, 26 to 28, 28 to 32)
private val ARM_CONNECTIONS = listOf(11 to 13, 13 to 15, 12 to 14, 14 to 16)
private val TORSO_CONNECTIONS = listOf(11 to 12, 11 to 23, 12 to 24, 23 to 24)

/**
 * «Карта анализа»: скелет из реального кадра с подсветкой звеньев,
 * по которым считаются выбранные показатели, и подписями углов.
 */
@Composable
fun BodyAnalysisCard(session: Session) {
    var group by rememberSaveable(session.id) { mutableStateOf(AnalysisGroup.LEGS) }
    var is3D by rememberSaveable(session.id) { mutableStateOf(false) }
    var showIdeal by rememberSaveable(session.id) { mutableStateOf(false) }
    val frame = remember(session.id) { representativeFrame(session) }
    val linkHighlights = remember(session.id) { TechniqueHighlights.forSession(session) }
    val landmarks = frame?.landmarks ?: canonicalLandmarks()
    val hasPose = frame != null && session.pose.isNotEmpty()
    val width = session.videoWidth.takeIf { it > 0 } ?: 1000
    val height = session.videoHeight.takeIf { it > 0 } ?: 1000

    Card(
        colors = CardDefaults.cardColors(
            containerColor = CardBg,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text("Карта анализа", style = MaterialTheme.typography.titleMedium)
            Text(
                "Тонкий серый скелет — ориентир; цветом — звенья, где метрики вышли за норму",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AnalysisGroup.entries.forEach { item ->
                    FilterChip(
                        selected = group == item,
                        onClick = { group = item },
                        label = { Text(item.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Lime.copy(alpha = 0.18f),
                            selectedLabelColor = Lime,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !is3D,
                    onClick = { is3D = false },
                    label = { Text("2D") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Lime.copy(alpha = 0.18f),
                        selectedLabelColor = Lime,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                )
                FilterChip(
                    selected = is3D,
                    onClick = { is3D = true },
                    label = { Text("3D") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Lime.copy(alpha = 0.18f),
                        selectedLabelColor = Lime,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                )
                Spacer(Modifier.weight(1f))
                FilterChip(
                    selected = showIdeal,
                    onClick = { showIdeal = !showIdeal },
                    label = { Text("Эталон") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Ice.copy(alpha = 0.18f),
                        selectedLabelColor = Ice,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                )
            }
            Spacer(Modifier.height(6.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
            ) {
                drawBodyMap(
                    landmarks = landmarks,
                    width = width,
                    height = height,
                    group = group,
                    hasPose = hasPose,
                    metrics = session.metrics.associateBy { it.key },
                    pushEvents = session.pushEvents,
                    durationMs = session.durationMs,
                    is3D = is3D,
                    showIdeal = showIdeal,
                    view = session.view,
                    highlights = linkHighlights,
                )
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LegendDot(Lime, "норма")
                LegendDot(Warn, "пограничное")
                LegendDot(Danger, "нарушение")
            }
            Text(
                group.hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showIdeal) {
                val norms = metricsForGroup(session, group)
                    .filter { it.ideal != null }
                    .joinToString(" · ") { "${it.label}: ${it.ideal}" }
                Text(
                    if (norms.isNotBlank()) {
                        "Пунктиром — оптимальная поза. Ориентиры: $norms"
                    } else {
                        "Пунктиром — оптимальная поза для выбранного звена."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Ice,
                )
            }
            Spacer(Modifier.height(8.dp))
            metricsForGroup(session, group).forEach { metric ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        metric.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${formatMetric(metric.value)} ${metric.unit}".trim(),
                        style = MaterialTheme.typography.titleMedium,
                        color = when (metric.good) {
                            true -> Success
                            false -> Warn
                            null -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawBodyMap(
    landmarks: List<Landmark>,
    width: Int,
    height: Int,
    group: AnalysisGroup,
    hasPose: Boolean,
    metrics: Map<String, com.skicoach.data.Metric>,
    pushEvents: List<Long>,
    durationMs: Long,
    is3D: Boolean,
    showIdeal: Boolean,
    view: com.skicoach.data.CameraView,
    highlights: List<LinkHighlight>,
) {
    val yaw = if (is3D) Math.toRadians(-28.0).toFloat() else 0f
    val cosYaw = kotlin.math.cos(yaw)
    val sinYaw = kotlin.math.sin(yaw)

    fun projected(lm: Landmark): Pair<Float, Float> {
        if (!is3D) return lm.x to lm.y
        val dx = lm.x - 0.5f
        val dz = (lm.z * 0.6f).coerceIn(-0.5f, 0.5f)
        val rx = dx * cosYaw - dz * sinYaw
        return (rx + 0.5f) to lm.y
    }

    val projectedPoints = landmarks.map { projected(it) }
    val visible = projectedPoints.filterIndexed { index, _ ->
        landmarks[index].visibility >= 0.3f
    }
    if (visible.isEmpty()) return
    val minX = visible.minOf { it.first }
    val maxX = visible.maxOf { it.first }
    val minY = visible.minOf { it.second }
    val maxY = visible.maxOf { it.second }
    val pad = 18.dp.toPx()
    val scale = min(
        (size.width - pad * 2) / (maxX - minX).coerceAtLeast(0.1f),
        (size.height - pad * 2 - 24.dp.toPx()) / (maxY - minY).coerceAtLeast(0.1f),
    )
    val offsetX = (size.width - (maxX - minX) * scale) / 2f - minX * scale
    val offsetY = (size.height - 24.dp.toPx() - (maxY - minY) * scale) / 2f - minY * scale

    fun point(index: Int): Offset? {
        val lm = landmarks.getOrNull(index) ?: return null
        if (lm.visibility < 0.3f) return null
        val projected = projectedPoints[index]
        return Offset(offsetX + projected.first * scale, offsetY + projected.second * scale)
    }

    if (showIdeal) {
        val ideal = idealLandmarks(view).map { projected(it) }
        val idealVisible = ideal
        val idealMinX = idealVisible.minOf { it.first }
        val idealMaxX = idealVisible.maxOf { it.first }
        val idealMinY = idealVisible.minOf { it.second }
        val idealMaxY = idealVisible.maxOf { it.second }
        val idealScale = min(
            (size.width - pad * 2) / (idealMaxX - idealMinX).coerceAtLeast(0.1f),
            (size.height - pad * 2 - 24.dp.toPx()) / (idealMaxY - idealMinY).coerceAtLeast(0.1f),
        )
        val idealOffsetX = (size.width - (idealMaxX - idealMinX) * idealScale) / 2f - idealMinX * idealScale
        val idealOffsetY = (size.height - 24.dp.toPx() - (idealMaxY - idealMinY) * idealScale) / 2f - idealMinY * idealScale
        val idealPoints = ideal.map { Offset(idealOffsetX + it.first * idealScale, idealOffsetY + it.second * idealScale) }
        val dash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx()))
        POSE_CONNECTIONS.forEach { (a, b) ->
            drawLine(
                color = Ice.copy(alpha = 0.45f),
                start = idealPoints[a],
                end = idealPoints[b],
                strokeWidth = 2.dp.toPx(),
                pathEffect = dash,
            )
        }
    }

    // Базовый скелет — приглушённый.
    POSE_CONNECTIONS.forEach { (a, b) ->
        val start = point(a) ?: return@forEach
        val end = point(b) ?: return@forEach
        drawLine(
            color = Color(0xFF3A4552),
            start = start,
            end = end,
            strokeWidth = 1.4.dp.toPx(),
        )
    }
    landmarks.forEachIndexed { index, _ ->
        point(index)?.let { drawCircle(Color(0xFF2A333D), radius = 2.dp.toPx(), center = it) }
    }

    // Нарушения подсвечиваем на всём скелете, независимо от выбранной группы.
    highlights.forEach { issue ->
        val start = point(issue.from) ?: return@forEach
        val end = point(issue.to) ?: return@forEach
        val issueColor = when (issue.severity) {
            Severity.CRITICAL -> Danger
            Severity.MAJOR -> Warn
            else -> Lime
        }
        drawLine(
            color = issueColor.copy(alpha = 0.22f),
            start = start,
            end = end,
            strokeWidth = 6.dp.toPx(),
        )
        drawLine(
            color = issueColor,
            start = start,
            end = end,
            strokeWidth = 2.8.dp.toPx(),
        )
    }

    val activeColor = Lime
    val connections: List<Pair<Int, Int>>
    when (group) {
        AnalysisGroup.LEGS -> connections = LEG_CONNECTIONS
        AnalysisGroup.ARMS -> connections = ARM_CONNECTIONS
        AnalysisGroup.TORSO -> connections = TORSO_CONNECTIONS
        AnalysisGroup.SYMMETRY -> connections = LEG_CONNECTIONS
        AnalysisGroup.RHYTHM -> connections = POSE_CONNECTIONS
    }

    val issueMap = highlights.associate { (it.from to it.to) to it.severity }
    fun severityColor(a: Int, b: Int, fallback: Color): Color = when (issueMap[a to b]) {
        Severity.CRITICAL -> Danger
        Severity.MAJOR -> Warn
        else -> fallback
    }

    if (group == AnalysisGroup.SYMMETRY) {
        LEFT_LEG.forEach { (a, b) ->
            val start = point(a) ?: return@forEach
            val end = point(b) ?: return@forEach
            drawLine(severityColor(a, b, Ice), start, end, strokeWidth = 3.dp.toPx())
        }
        RIGHT_LEG.forEach { (a, b) ->
            val start = point(a) ?: return@forEach
            val end = point(b) ?: return@forEach
            drawLine(severityColor(a, b, Warn), start, end, strokeWidth = 3.dp.toPx())
        }
    } else {
        connections.forEach { (a, b) ->
            val start = point(a) ?: return@forEach
            val end = point(b) ?: return@forEach
            val issue = issueMap[a to b]
            if (issue != null) {
                drawLine(
                    color = severityColor(a, b, activeColor).copy(alpha = 0.25f),
                    start = start,
                    end = end,
                    strokeWidth = 7.dp.toPx(),
                )
            }
            drawLine(
                color = severityColor(a, b, activeColor),
                start = start,
                end = end,
                strokeWidth = if (issue != null) 3.5.dp.toPx() else 2.4.dp.toPx(),
            )
        }
    }

    // Точки в суставах активной группы.
    val joints = when (group) {
        AnalysisGroup.LEGS, AnalysisGroup.SYMMETRY -> setOf(23, 25, 27, 31, 24, 26, 28, 32)
        AnalysisGroup.ARMS -> setOf(11, 13, 15, 12, 14, 16)
        AnalysisGroup.TORSO -> setOf(11, 12, 23, 24)
        AnalysisGroup.RHYTHM -> setOf(11, 12, 23, 24, 25, 26, 27, 28)
    }
    joints.forEach { index ->
        point(index)?.let {
            drawCircle(activeColor, radius = 3.2.dp.toPx(), center = it)
            drawCircle(Color.Black.copy(alpha = 0.35f), radius = 4.5.dp.toPx(), center = it, style = androidx.compose.ui.graphics.drawscope.Stroke(0.8.dp.toPx()))
        }
    }

    val paint = Paint().apply {
        isAntiAlias = true
        textSize = 11.sp.toPx()
        color = Color(0xFFE9EFF6).toArgb()
        textAlign = Paint.Align.CENTER
    }
    val accentPaint = Paint().apply {
        isAntiAlias = true
        textSize = 11.sp.toPx()
        color = Lime.toArgb()
        textAlign = Paint.Align.CENTER
    }
    fun label(text: String, x: Float, y: Float, accent: Boolean = true) {
        drawContext.canvas.nativeCanvas.drawText(text, x, y, if (accent) accentPaint else paint)
    }

    val kneeLeft = if (hasPose) {
        PoseSignals.kneeAngle(landmarks, com.skicoach.analysis.Side.LEFT, width, height)
    } else null
    val kneeRight = if (hasPose) {
        PoseSignals.kneeAngle(landmarks, com.skicoach.analysis.Side.RIGHT, width, height)
    } else null
    val kneeValue = metrics["knee_ext"]?.value

    when (group) {
        AnalysisGroup.LEGS -> {
            point(25)?.let { knee ->
                val text = (kneeLeft ?: kneeValue)?.let { "${it.roundToInt()}°" } ?: "—"
                label(text, knee.x - 24.dp.toPx(), knee.y)
            }
            point(26)?.let { knee ->
                val text = (kneeRight ?: kneeValue)?.let { "${it.roundToInt()}°" } ?: "—"
                label(text, knee.x + 24.dp.toPx(), knee.y)
            }
            point(23)?.let { hip ->
                metrics["hip_angle"]?.let { label("таз ${it.value.roundToInt()}°", hip.x, hip.y - 12.dp.toPx()) }
            }
        }

        AnalysisGroup.TORSO -> {
            val hip = point(23)
            val shoulder = point(11)
            if (hip != null && shoulder != null) {
                val top = Offset(hip.x, hip.y - abs(hip.y - shoulder.y) * 1.25f)
                drawLine(
                    color = Color(0xFF8FB3FF).copy(alpha = 0.7f),
                    start = hip,
                    end = top,
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
                )
                metrics["torso"]?.let {
                    label("наклон ${it.value.roundToInt()}°", shoulder.x + 20.dp.toPx(), shoulder.y)
                }
                metrics["hip_angle"]?.let {
                    label("бедро ${it.value.roundToInt()}°", hip.x, hip.y + 16.dp.toPx())
                }
            }
        }

        AnalysisGroup.ARMS -> {
            metrics["arm_amp"]?.let {
                label("амплитуда ${it.value.roundToInt()}%", size.width / 2f, size.height - 6.dp.toPx())
            }
            point(15)?.let { wrist -> label("L", wrist.x, wrist.y - 8.dp.toPx()) }
            point(16)?.let { wrist -> label("R", wrist.x, wrist.y - 8.dp.toPx()) }
        }

        AnalysisGroup.SYMMETRY -> {
            metrics["symmetry"]?.let {
                label("симметрия ${it.value.roundToInt()}%", size.width / 2f, size.height - 6.dp.toPx())
            }
            label("L", size.width * 0.18f, size.height * 0.5f)
            label("R", size.width * 0.82f, size.height * 0.5f)
        }

        AnalysisGroup.RHYTHM -> {
            metrics["cadence"]?.let {
                label("${it.value.roundToInt()} цикл/мин", size.width / 2f, size.height - 6.dp.toPx())
            }
            if (pushEvents.isNotEmpty() && durationMs > 0) {
                val y = size.height - 18.dp.toPx()
                pushEvents.forEach { time ->
                    val x = (time.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
                    drawLine(
                        color = Lime.copy(alpha = 0.5f),
                        start = Offset(x, y),
                        end = Offset(x, y + 10.dp.toPx()),
                        strokeWidth = 2.dp.toPx(),
                    )
                }
            }
        }
    }
}

private fun representativeFrame(session: Session): PoseFrame? {
    val frames = session.pose.filter { it.landmarks.size >= PoseIndex.COUNT }
    if (frames.isEmpty()) return null
    val push = session.pushEvents.firstOrNull()
    if (push != null) {
        return frames.minByOrNull { abs(it.tMs - push) }
    }
    return frames.maxByOrNull { frame -> frame.landmarks.count { it.visibility > 0.4f } }
}

private fun metricsForGroup(session: Session, group: AnalysisGroup): List<com.skicoach.data.Metric> {
    val keys = when (group) {
        AnalysisGroup.LEGS -> listOf("knee_ext", "knee_flex", "hip_angle")
        AnalysisGroup.ARMS -> listOf("arm_amp", "plant_lag", "pole_sync", "elbow")
        AnalysisGroup.TORSO -> listOf("torso", "hip_angle")
        AnalysisGroup.SYMMETRY -> listOf("symmetry")
        AnalysisGroup.RHYTHM -> listOf("cadence", "cycle")
    }
    return session.metrics.filter { it.key in keys }
}

/** Идеальная поза для наложения «Эталон»: сбоку или симметричная спереди/сзади. */
private fun idealLandmarks(view: CameraView): List<Landmark> {
    val landmarks = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0f) }
    fun set(index: Int, x: Float, y: Float) {
        landmarks[index] = Landmark(x, y, 0f, 1f)
    }
    if (view == CameraView.SIDE) {
        set(PoseIndex.NOSE, 0.50f, 0.12f)
        set(PoseIndex.LEFT_SHOULDER, 0.42f, 0.28f)
        set(PoseIndex.RIGHT_SHOULDER, 0.56f, 0.28f)
        set(PoseIndex.LEFT_ELBOW, 0.36f, 0.42f)
        set(PoseIndex.RIGHT_ELBOW, 0.62f, 0.40f)
        set(PoseIndex.LEFT_WRIST, 0.32f, 0.58f)
        set(PoseIndex.RIGHT_WRIST, 0.68f, 0.56f)
        set(PoseIndex.LEFT_HIP, 0.46f, 0.52f)
        set(PoseIndex.RIGHT_HIP, 0.54f, 0.52f)
        set(PoseIndex.LEFT_KNEE, 0.45f, 0.72f)
        set(PoseIndex.RIGHT_KNEE, 0.55f, 0.72f)
        set(PoseIndex.LEFT_ANKLE, 0.45f, 0.90f)
        set(PoseIndex.RIGHT_ANKLE, 0.55f, 0.90f)
        set(PoseIndex.LEFT_HEEL, 0.43f, 0.93f)
        set(PoseIndex.RIGHT_HEEL, 0.57f, 0.93f)
        set(PoseIndex.LEFT_FOOT, 0.42f, 0.94f)
        set(PoseIndex.RIGHT_FOOT, 0.58f, 0.94f)
    } else {
        set(PoseIndex.NOSE, 0.50f, 0.10f)
        set(PoseIndex.LEFT_SHOULDER, 0.38f, 0.26f)
        set(PoseIndex.RIGHT_SHOULDER, 0.62f, 0.26f)
        set(PoseIndex.LEFT_ELBOW, 0.32f, 0.40f)
        set(PoseIndex.RIGHT_ELBOW, 0.68f, 0.40f)
        set(PoseIndex.LEFT_WRIST, 0.28f, 0.55f)
        set(PoseIndex.RIGHT_WRIST, 0.72f, 0.55f)
        set(PoseIndex.LEFT_HIP, 0.44f, 0.52f)
        set(PoseIndex.RIGHT_HIP, 0.56f, 0.52f)
        set(PoseIndex.LEFT_KNEE, 0.44f, 0.70f)
        set(PoseIndex.RIGHT_KNEE, 0.56f, 0.70f)
        set(PoseIndex.LEFT_ANKLE, 0.44f, 0.90f)
        set(PoseIndex.RIGHT_ANKLE, 0.56f, 0.90f)
        set(PoseIndex.LEFT_HEEL, 0.41f, 0.93f)
        set(PoseIndex.RIGHT_HEEL, 0.59f, 0.93f)
        set(PoseIndex.LEFT_FOOT, 0.40f, 0.94f)
        set(PoseIndex.RIGHT_FOOT, 0.60f, 0.94f)
    }
    return landmarks
}

private fun canonicalLandmarks(): List<Landmark> {
    val landmarks = MutableList(33) { Landmark(0.5f, 0.5f, 0f, 0f) }
    fun set(index: Int, x: Float, y: Float) {
        landmarks[index] = Landmark(x, y, 0f, 1f)
    }
    set(PoseIndex.NOSE, 0.50f, 0.08f)
    set(PoseIndex.LEFT_SHOULDER, 0.42f, 0.22f)
    set(PoseIndex.RIGHT_SHOULDER, 0.55f, 0.22f)
    set(PoseIndex.LEFT_ELBOW, 0.36f, 0.36f)
    set(PoseIndex.RIGHT_ELBOW, 0.62f, 0.34f)
    set(PoseIndex.LEFT_WRIST, 0.30f, 0.52f)
    set(PoseIndex.RIGHT_WRIST, 0.68f, 0.50f)
    set(PoseIndex.LEFT_HIP, 0.45f, 0.46f)
    set(PoseIndex.RIGHT_HIP, 0.55f, 0.46f)
    set(PoseIndex.LEFT_KNEE, 0.43f, 0.65f)
    set(PoseIndex.RIGHT_KNEE, 0.57f, 0.64f)
    set(PoseIndex.LEFT_ANKLE, 0.40f, 0.84f)
    set(PoseIndex.RIGHT_ANKLE, 0.60f, 0.83f)
    set(PoseIndex.LEFT_HEEL, 0.38f, 0.88f)
    set(PoseIndex.RIGHT_HEEL, 0.58f, 0.87f)
    set(PoseIndex.LEFT_FOOT, 0.37f, 0.89f)
    set(PoseIndex.RIGHT_FOOT, 0.63f, 0.88f)
    return landmarks
}


@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

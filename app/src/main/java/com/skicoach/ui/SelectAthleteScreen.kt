package com.skicoach.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.skicoach.analysis.AthleteSeed
import com.skicoach.analysis.BBox
import com.skicoach.analysis.PickerFrame
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import kotlin.math.min

private data class ImageRect(val left: Float, val top: Float, val width: Float, val height: Float)

private fun fitRect(box: IntSize, frameWidth: Int, frameHeight: Int): ImageRect {
    if (box.width <= 0 || box.height <= 0 || frameWidth <= 0 || frameHeight <= 0) {
        return ImageRect(0f, 0f, 0f, 0f)
    }
    val scale = min(box.width.toFloat() / frameWidth, box.height.toFloat() / frameHeight)
    val width = frameWidth * scale
    val height = frameHeight * scale
    return ImageRect(
        left = (box.width - width) / 2f,
        top = (box.height - height) / 2f,
        width = width,
        height = height,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectAthleteScreen(
    videoPath: String,
    technique: Technique,
    view: CameraView = CameraView.SIDE,
    onBack: () -> Unit,
    onSelected: (AthleteSeed) -> Unit,
    onSkip: () -> Unit,
) {
    val viewModel = appViewModel(key = "select-$videoPath") {
        SelectAthleteViewModel(it, videoPath)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(state.positionMs, state.durationMs) {
        if (state.durationMs > 0L) {
            dragFraction = state.positionMs.toFloat() / state.durationMs
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Кого разбираем?") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp),
        ) {
            Text(
                "${technique.label} · ${view.short}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "Тапните по спортсмену, которого нужно разобрать. Дальше приложение удерживает его " +
                    "по внешнему виду и траектории. Если его не видно — подвиньте ползунок.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black, RoundedCornerShape(20.dp))
                    .onSizeChanged { boxSize = it }
                    .pointerInput(state.frame, boxSize) {
                        detectTapGestures { offset ->
                            val frame = state.frame ?: return@detectTapGestures
                            val rect = fitRect(boxSize, frame.frameWidth, frame.frameHeight)
                            if (rect.width <= 0f) return@detectTapGestures
                            val nx = (offset.x - rect.left) / rect.width
                            val ny = (offset.y - rect.top) / rect.height
                            if (nx !in 0f..1f || ny !in 0f..1f) return@detectTapGestures
                            val inside = frame.candidates.indices.filter { index ->
                                frame.candidates[index].bbox.contains(nx, ny)
                            }
                            val index = inside.minByOrNull { frame.candidates[it].bbox.area }
                                ?: nearestCandidate(frame, nx, ny)
                            index?.let(viewModel::select)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                state.frame?.let { frame ->
                    Image(
                        bitmap = frame.bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    CandidateOverlay(
                        frame = frame,
                        selectedIndex = state.selectedIndex,
                        boxSize = boxSize,
                    )
                }
                if (state.loading) {
                    CircularProgressIndicator(color = Lime)
                }
                if (!state.loading && state.frame != null && state.frame!!.candidates.isEmpty()) {
                    Text(
                        "В этом кадре никого не нашли — подвиньте ползунок.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFE7EDF3),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = when {
                    state.error != null -> state.error.orEmpty()
                    state.frame == null -> " "
                    state.frame!!.candidates.isEmpty() -> "Люди не найдены"
                    else -> "Найдено ${state.frame!!.candidates.size} — выберите нужного"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = dragFraction,
                onValueChange = { dragFraction = it },
                onValueChangeFinished = { viewModel.seekTo(dragFraction) },
                enabled = state.durationMs > 0,
                colors = SliderDefaults.colors(
                    thumbColor = Lime,
                    activeTrackColor = Lime,
                ),
            )
            Text(
                "Кадр ${formatSeconds(state.positionMs)} из ${formatSeconds(state.durationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val frame = state.frame ?: return@Button
                    val index = state.selectedIndex ?: return@Button
                    onSelected(
                        AthleteSeed(
                            tMs = frame.tMs,
                            bbox = frame.candidates[index].bbox,
                            appearance = frame.candidates[index].appearance,
                        )
                    )
                },
                enabled = state.frame != null && state.selectedIndex != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Lime,
                    contentColor = Color(0xFF14200A),
                ),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("Разобрать выбранного")
            }
            TextButton(
                onClick = onSkip,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Выбрать автоматически", color = TextMuted)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun CandidateOverlay(
    frame: PickerFrame,
    selectedIndex: Int?,
    boxSize: IntSize,
) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val rect = fitRect(boxSize, frame.frameWidth, frame.frameHeight)
        if (rect.width <= 0f) return@Canvas
        frame.candidates.forEachIndexed { index, candidate ->
            val left = rect.left + candidate.bbox.left * rect.width
            val top = rect.top + candidate.bbox.top * rect.height
            val width = candidate.bbox.width * rect.width
            val height = candidate.bbox.height * rect.height
            val selected = index == selectedIndex
            drawRect(
                color = if (selected) Lime else Color.White.copy(alpha = 0.75f),
                topLeft = Offset(left, top),
                size = Size(width, height),
                style = Stroke(width = if (selected) 3.dp.toPx() else 2.dp.toPx()),
            )
            val badgeCenter = Offset(
                left + 16.dp.toPx(),
                top + 16.dp.toPx(),
            )
            drawCircle(
                color = if (selected) Lime else Color(0xCC05070A),
                radius = 13.dp.toPx(),
                center = badgeCenter,
            )
            val paint = Paint().apply {
                isAntiAlias = true
                textSize = 12.sp.toPx()
                textAlign = Paint.Align.CENTER
                color = if (selected) Color(0xFF14200A).toArgb() else Color.White.toArgb()
            }
            drawContext.canvas.nativeCanvas.drawText(
                "${index + 1}",
                badgeCenter.x,
                badgeCenter.y + 4.dp.toPx(),
                paint,
            )
        }
    }
}

private fun BBox.contains(x: Float, y: Float): Boolean =
    x in left..right && y in top..bottom

private fun nearestCandidate(frame: PickerFrame, x: Float, y: Float): Int? {
    var bestIndex: Int? = null
    var bestDistance = 0.10f * 0.10f
    frame.candidates.forEachIndexed { index, candidate ->
        val dx = candidate.bbox.centerX - x
        val dy = candidate.bbox.centerY - y
        val distance = dx * dx + dy * dy
        if (distance < bestDistance) {
            bestDistance = distance
            bestIndex = index
        }
    }
    return bestIndex
}

private fun formatSeconds(ms: Long): String {
    val seconds = (ms / 1000f)
    return String.format(java.util.Locale.US, "%.1f с", seconds)
}

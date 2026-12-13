package com.skicoach.ui

import android.net.Uri
import android.util.Log
import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.skicoach.R
import com.skicoach.data.CameraView
import com.skicoach.data.Technique
import com.skicoach.ui.theme.Danger
import com.skicoach.ui.theme.Lime
import com.skicoach.ui.theme.TextMuted
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrimScreen(
    videoPath: String,
    technique: Technique,
    view: CameraView,
    onBack: () -> Unit,
    onReady: (String) -> Unit,
) {
    val viewModel = appViewModel(key = "trim-$videoPath") { TrimViewModel(it, videoPath) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var unappliedRotation by remember { mutableIntStateOf(0) }

    val exoPlayer = remember(videoPath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(videoPath))))
            prepare()
            playWhenReady = false
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                unappliedRotation = videoSize.unappliedRotationDegrees
                Log.i(
                    "Rotation",
                    "player video=${videoSize.width}x${videoSize.height} " +
                        "unapplied=${videoSize.unappliedRotationDegrees}",
                )
            }
        }
        exoPlayer.addListener(listener)
        val current = exoPlayer.videoSize
        unappliedRotation = current.unappliedRotationDegrees
        Log.i(
            "Rotation",
            "current video=${current.width}x${current.height} " +
                "unapplied=${current.unappliedRotationDegrees}",
        )
        onDispose { exoPlayer.removeListener(listener) }
    }

    LaunchedEffect(state.outputPath) {
        state.outputPath?.let(onReady)
    }

    // Превью играет только выбранный фрагмент и зацикливается на нём.
    LaunchedEffect(exoPlayer, state.startMs, state.endMs) {
        while (true) {
            if (exoPlayer.isPlaying) {
                val position = exoPlayer.currentPosition
                if (position >= state.endMs) {
                    exoPlayer.seekTo(state.startMs)
                } else if (position < state.startMs - 100L) {
                    exoPlayer.seekTo(state.startMs)
                }
            }
            delay(80)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Обрезка видео") },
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
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                Text(
                    "${technique.label} · ${view.short}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "Оставьте только эпизод, где спортсмен хорошо виден: до 30 секунд. " +
                        "Так анализ не будет ругаться на пропуски.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val effectiveRotation = (unappliedRotation + state.rotationAdjustment) % 360
                        val quarterTurn = effectiveRotation == 90 || effectiveRotation == 270
                        val viewWidth = if (quarterTurn) maxHeight else maxWidth
                        val viewHeight = if (quarterTurn) maxWidth else maxHeight
                        AndroidView(
                            factory = { ctx ->
                                LayoutInflater.from(ctx).inflate(R.layout.view_player, null) as PlayerView
                            },
                            update = { playerView ->
                                playerView.player = exoPlayer
                                playerView.useController = true
                            },
                            modifier = Modifier
                                .size(viewWidth, viewHeight)
                                .graphicsLayer {
                                    rotationZ = effectiveRotation.toFloat()
                                },
                        )
                    }
                    if (state.durationMs <= 0L && state.error == null) {
                        CircularProgressIndicator(color = Lime)
                    }
                }

                Spacer(Modifier.height(12.dp))
                if (state.durationMs > 0L) {
                    RangeSlider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        value = state.startMs.toFloat()..state.endMs.toFloat(),
                        onValueChange = { range ->
                            viewModel.setRange(range.start.toLong(), range.endInclusive.toLong())
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(state.startMs)
                            exoPlayer.playWhenReady = true
                        },
                        valueRange = 0f..state.durationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = Lime,
                            activeTrackColor = Lime,
                        ),
                    )
                    Text(
                        "${formatTime(state.startMs)} — ${formatTime(state.endMs)} · " +
                            "${formatDuration((state.endMs - state.startMs).coerceAtLeast(0L))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (state.sourceRotation != 0) {
                            "Превью может быть повёрнуто. При обрезке видео нормализуется в H.264 960p " +
                                "с правильной ориентацией; звук не сохраняется."
                        } else {
                            "Превью повторяет выбранный фрагмент. Обрезка сохраняет ориентацию исходного видео."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "Если превью повёрнуто — поправьте его:",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                        TextButton(onClick = { viewModel.rotateBy90() }) {
                            Text(
                                "Повернуть превью +90° (сейчас ${(unappliedRotation + state.rotationAdjustment) % 360}°)",
                                color = Lime,
                            )
                        }
                    }
                }

                state.error?.let { message ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = Danger,
                    )
                }

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        exoPlayer.pause()
                        viewModel.trim()
                    },
                    enabled = state.durationMs > 0L && !state.trimming,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Lime,
                        contentColor = Color(0xFF14200A),
                    ),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("Обрезать и продолжить")
                }
                TextButton(
                    onClick = {
                        if (state.sourceRotation != 0) {
                            // Даже без обрезки повёрнутое видео нужно
                            // нормализовать, иначе анализ снова получит
                            // неверную систему координат.
                            viewModel.trim()
                        } else {
                            onReady(videoPath)
                        }
                    },
                    enabled = !state.trimming,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (state.sourceRotation != 0) "Нормализовать без обрезки" else "Без обрезки",
                        color = TextMuted,
                    )
                }
                Spacer(Modifier.height(12.dp))
            }

            if (state.trimming) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            color = Lime,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Обрезаем… ${(state.progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val tenths = ((ms % 1000L) / 100L)
    return String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths)
}

private fun formatDuration(ms: Long): String {
    val seconds = ms / 1000f
    return String.format(Locale.US, "%.1f с", seconds)
}

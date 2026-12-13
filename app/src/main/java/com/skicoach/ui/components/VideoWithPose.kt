package com.skicoach.ui.components

import android.net.Uri
import android.view.LayoutInflater
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.skicoach.R
import com.skicoach.analysis.LinkHighlight
import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

/**
 * Видео + скелет поверх него. Плеер построен на TextureView, чтобы
 * Compose-оверлей корректно рисовался над видео на всех устройствах.
 */
@Composable
fun VideoWithPose(
    videoPath: String,
    pose: List<PoseFrame>,
    videoWidth: Int,
    videoHeight: Int,
    seekTo: Long?,
    showSkeleton: Boolean,
    onSeekConsumed: () -> Unit,
    highlights: List<LinkHighlight> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val exoPlayer = remember(videoPath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(videoPath))))
            prepare()
            playWhenReady = false
            repeatMode = ExoPlayer.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    var positionMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            delay(50)
        }
    }

    LaunchedEffect(seekTo) {
        if (seekTo != null) {
            exoPlayer.seekTo(seekTo)
            exoPlayer.playWhenReady = true
            onSeekConsumed()
        }
    }

    // Позы извлекаются с частотой 8–10 fps; для быстрого лыжника этого мало,
    // поэтому между соседними кадрами интерполируем скелет.
    val currentFrame = remember(positionMs, pose) {
        // Небольшая компенсация задержки рендера плеера: currentPosition
        // обычно чуть впереди реально показанного кадра.
        frameAtPosition(pose, (positionMs - 35L).coerceAtLeast(0L))
    }

    Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                LayoutInflater.from(ctx).inflate(R.layout.view_player, null) as PlayerView
            },
            update = { view ->
                view.player = exoPlayer
                view.useController = true
                view.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (showSkeleton) {
            PoseOverlay(
                frame = currentFrame,
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                highlights = highlights,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/**
 * Линейная интерполяция скелета между двумя соседними кадрами позы.
 * Так оверлей совпадает с видео не только в моменты кадров анализа.
 */
private fun frameAtPosition(pose: List<PoseFrame>, positionMs: Long): PoseFrame? {
    if (pose.isEmpty()) return null
    val sorted = pose.sortedBy { it.tMs }
    val afterIndex = sorted.indexOfFirst { it.tMs >= positionMs }
    if (afterIndex < 0) {
        return sorted.last().takeIf { abs(it.tMs - positionMs) <= 300 }
    }
    if (afterIndex == 0) {
        return sorted.first().takeIf { abs(it.tMs - positionMs) <= 300 }
    }
    val before = sorted[afterIndex - 1]
    val after = sorted[afterIndex]
    if (before.landmarks.size != after.landmarks.size || before.landmarks.isEmpty()) {
        return sorted.minByOrNull { abs(it.tMs - positionMs) }
            ?.takeIf { abs(it.tMs - positionMs) <= 260 }
    }
    val span = (after.tMs - before.tMs).toFloat()
    if (span <= 0f || span > 500f) {
        return sorted.minByOrNull { abs(it.tMs - positionMs) }
            ?.takeIf { abs(it.tMs - positionMs) <= 260 }
    }
    val fraction = ((positionMs - before.tMs) / span).coerceIn(0f, 1f)
    val landmarks = before.landmarks.mapIndexed { index, start ->
        val end = after.landmarks[index]
        Landmark(
            x = start.x + (end.x - start.x) * fraction,
            y = start.y + (end.y - start.y) * fraction,
            z = start.z + (end.z - start.z) * fraction,
            visibility = minOf(start.visibility, end.visibility),
        )
    }
    return PoseFrame(positionMs, landmarks)
}

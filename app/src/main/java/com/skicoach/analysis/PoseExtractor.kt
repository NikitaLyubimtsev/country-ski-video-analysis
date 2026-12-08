package com.skicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker.PoseLandmarkerOptions
import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

class NoPoseDetectedException(message: String) : Exception(message)

data class PoseExtraction(
    val frames: List<PoseFrame>,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fps: Float,
    val analyzedMs: Long,
)

/**
 * Извлекает точки тела из видео на устройстве:
 * MediaMetadataRetriever даёт кадры, MediaPipe PoseLandmarker — 33 точки.
 *
 * Кадры поворачиваются согласно метаданным, чтобы координаты совпадали
 * с тем, как видео показывает плеер (и как рисуется оверлей).
 */
class PoseExtractor(
    private val context: Context,
    private val useGpu: Boolean = false,
) {

    companion object {
        private const val MAX_ANALYSIS_MS = 30_000L
        private const val MAX_FRAME_SIDE = 640
    }

    suspend fun extract(
        videoPath: String,
        fps: Float,
        onProgress: (Float) -> Unit,
    ): PoseExtraction = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        var landmarker: PoseLandmarker? = null
        try {
            retriever.setDataSource(videoPath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durationMs <= 0L) throw IllegalStateException("Не удалось определить длительность видео.")
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (rawWidth <= 0 || rawHeight <= 0) throw IllegalStateException("Не удалось прочитать размеры видео.")

            val rotated = rotation == 90 || rotation == 270
            val displayWidth = if (rotated) rawHeight else rawWidth
            val displayHeight = if (rotated) rawWidth else rawHeight

            val analyzedMs = minOf(durationMs, MAX_ANALYSIS_MS)
            val safeFps = fps.coerceIn(2f, 15f)
            val frameCount = (analyzedMs / 1000f * safeFps).roundToInt().coerceAtLeast(2)
            val frameIntervalMs = analyzedMs / frameCount

            landmarker = createLandmarker()

            val frames = ArrayList<PoseFrame>(frameCount)
            var withPose = 0
            for (index in 0 until frameCount) {
                coroutineContext.ensureActive()
                val tMs = index * frameIntervalMs
                val bitmap = decodeFrame(retriever, tMs * 1000L, rawWidth, rawHeight, rotation)
                if (bitmap == null) {
                    frames += PoseFrame(tMs, emptyList())
                } else {
                    val landmarks = detect(landmarker, bitmap)
                    bitmap.recycle()
                    if (landmarks != null) withPose++
                    frames += PoseFrame(tMs, landmarks ?: emptyList())
                }
                onProgress((index + 1).toFloat() / frameCount)
            }

            if (withPose < max(2, (frameCount * 0.2f).toInt())) {
                throw NoPoseDetectedException(
                    "На видео не удалось уверенно найти человека. Снимите лыжника целиком, " +
                        "сбоку, чтобы он занимал большую часть кадра."
                )
            }

            PoseExtraction(
                frames = frames,
                width = displayWidth,
                height = displayHeight,
                durationMs = durationMs,
                fps = safeFps,
                analyzedMs = analyzedMs,
            )
        } finally {
            landmarker?.close()
            runCatching { retriever.release() }
        }
    }

    private fun createLandmarker(): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_lite.task")
            .setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU)
            .build()

        val options = PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(1)
            .setMinPoseDetectionConfidence(0.4f)
            .setMinPosePresenceConfidence(0.4f)
            .setMinTrackingConfidence(0.4f)
            .setOutputSegmentationMasks(false)
            .build()

        return PoseLandmarker.createFromOptions(context, options)
    }

    private fun detect(landmarker: PoseLandmarker, bitmap: Bitmap): List<Landmark>? {
        val mpImage = BitmapImageBuilder(bitmap).build()
        val result = landmarker.detect(mpImage)
        val pose = result.landmarks().firstOrNull() ?: return null
        return pose.map { lm ->
            Landmark(
                x = lm.x(),
                y = lm.y(),
                z = lm.z(),
                visibility = lm.visibility().orElse(1f),
            )
        }
    }

    private fun decodeFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        rawWidth: Int,
        rawHeight: Int,
        rotation: Int,
    ): Bitmap? {
        val maxSide = max(rawWidth, rawHeight).toFloat()
        val scale = (MAX_FRAME_SIDE / maxSide).coerceAtMost(1f)
        val targetWidth = (rawWidth * scale).roundToInt().coerceAtLeast(2)
        val targetHeight = (rawHeight * scale).roundToInt().coerceAtLeast(2)

        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetWidth, targetHeight)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?.let { Bitmap.createScaledBitmap(it, targetWidth, targetHeight, true) }
        } ?: return null

        return if (rotation == 0) {
            frame
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotatedBitmap = Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
            if (rotatedBitmap !== frame) frame.recycle()
            rotatedBitmap
        }
    }
}

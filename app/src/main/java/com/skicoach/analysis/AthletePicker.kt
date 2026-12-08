package com.skicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker.PoseLandmarkerOptions
import com.skicoach.data.Landmark
import kotlin.math.max
import kotlin.math.roundToInt

/** Кадр для ручного выбора спортсмена: картинка, размеры и найденные люди. */
data class PickerFrame(
    val tMs: Long,
    val bitmap: Bitmap,
    val frameWidth: Int,
    val frameHeight: Int,
    val candidates: List<PoseCandidate>,
)

/**
 * Достаёт кадр из видео и находит в нём до 5 человек, чтобы пользователь
 * мог тапнуть по нужному спортсмену. Используется до запуска анализа.
 */
class AthletePicker(context: Context) : AutoCloseable {

    private val appContext = context.applicationContext
    private var retriever: MediaMetadataRetriever? = null
    private var landmarker: PoseLandmarker? = null
    private var rotation = 0
    private var rawWidth = 0
    private var rawHeight = 0

    var durationMs: Long = 0L
        private set
    var displayWidth: Int = 0
        private set
    var displayHeight: Int = 0
        private set

    fun open(videoPath: String): Boolean {
        close()
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoPath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (duration <= 0L || width <= 0 || height <= 0) {
                retriever.release()
                return false
            }
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            rawWidth = width
            rawHeight = height
            durationMs = duration
            val rotated = rotation == 90 || rotation == 270
            displayWidth = if (rotated) height else width
            displayHeight = if (rotated) width else height
            this.retriever = retriever
            landmarker = createLandmarker()
            true
        } catch (e: Exception) {
            retriever.release()
            false
        }
    }

    fun grab(tMs: Long): PickerFrame? {
        val retriever = retriever ?: return null
        val landmarker = landmarker ?: return null
        val bitmap = decodeFrame(retriever, tMs * 1000L) ?: return null
        return try {
            // MPImage при close() освобождает исходный Bitmap, поэтому для UI
            // держим независимую копию.
            val display = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            val mpImage = BitmapImageBuilder(bitmap).build()
            val result = try {
                landmarker.detect(mpImage)
            } finally {
                mpImage.close()
            }
            val candidates = result.landmarks()
                .mapNotNull { pose -> toCandidate(pose) }
                .filter { it.bbox.area >= 0.003f }
                .sortedBy { it.bbox.left }
                .take(5)
            PickerFrame(
                tMs = tMs,
                bitmap = display,
                frameWidth = display.width,
                frameHeight = display.height,
                candidates = candidates,
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun close() {
        runCatching { landmarker?.close() }
        landmarker = null
        runCatching { retriever?.release() }
        retriever = null
    }

    private fun createLandmarker(): PoseLandmarker {
        val options = PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .setDelegate(Delegate.CPU)
                    .build()
            )
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(5)
            .setMinPoseDetectionConfidence(0.3f)
            .setMinPosePresenceConfidence(0.3f)
            .setMinTrackingConfidence(0.3f)
            .setOutputSegmentationMasks(false)
            .build()
        return PoseLandmarker.createFromOptions(appContext, options)
    }

    private fun toCandidate(pose: List<NormalizedLandmark>): PoseCandidate? {
        val landmarks = pose.map { lm ->
            Landmark(
                x = lm.x(),
                y = lm.y(),
                z = lm.z(),
                visibility = lm.visibility().orElse(1f),
            )
        }
        val visible = landmarks.filter { it.visibility >= 0.3f }
        if (visible.size < 8) return null
        val bbox = BBox(
            left = (visible.minOf { it.x } - 0.005f).coerceIn(0f, 1f),
            top = (visible.minOf { it.y } - 0.005f).coerceIn(0f, 1f),
            right = (visible.maxOf { it.x } + 0.005f).coerceIn(0f, 1f),
            bottom = (visible.maxOf { it.y } + 0.005f).coerceIn(0f, 1f),
        )
        val keyIndices = listOf(11, 12, 23, 24, 25, 26, 27, 28)
        val visibility = keyIndices
            .mapNotNull { landmarks.getOrNull(it)?.visibility }
            .average()
            .toFloat()
        return PoseCandidate(landmarks, bbox, visibility)
    }

    private fun decodeFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        val maxSide = max(rawWidth, rawHeight).toFloat()
        val scale = (MAX_FRAME_SIDE / maxSide).coerceAtMost(1f)
        val targetWidth = (rawWidth * scale).roundToInt().coerceAtLeast(2)
        val targetHeight = (rawHeight * scale).roundToInt().coerceAtLeast(2)
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST,
                targetWidth,
                targetHeight,
            )
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?.let { Bitmap.createScaledBitmap(it, targetWidth, targetHeight, true) }
        } ?: return null
        if (rotation == 0) return frame
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(frame, 0, 0, frame.width, frame.height, matrix, true)
    }

    companion object {
        private const val MAX_FRAME_SIDE = 720f
    }
}

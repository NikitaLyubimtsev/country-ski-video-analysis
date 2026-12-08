package com.skicoach.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker.PoseLandmarkerOptions
import com.skicoach.data.Landmark
import kotlin.math.max
import kotlin.math.roundToInt

/** Поза, найденная в живом кадре камеры. Координаты — в системе повёрнутого кадра. */
data class LivePose(
    val landmarks: List<Landmark>,
    val frameWidth: Int,
    val frameHeight: Int,
)

/**
 * Трекер позы для видоискателя: MediaPipe в IMAGE-режиме на каждом N-м кадре
 * ImageAnalysis. Намеренно не использует LIVE_STREAM: для скелета поверх
 * превью достаточно покадрового детекта, а код проще и предсказуемее.
 */
class LivePoseTracker(
    context: Context,
    useGpu: Boolean = false,
) : AutoCloseable {

    private val landmarker: PoseLandmarker = PoseLandmarker.createFromOptions(
        context,
        PoseLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU)
                    .build()
            )
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(3)
            .setMinPoseDetectionConfidence(0.35f)
            .setMinPosePresenceConfidence(0.35f)
            .setMinTrackingConfidence(0.35f)
            .setOutputSegmentationMasks(false)
            .build(),
    )

    private var previous: List<Landmark>? = null
    private var previousBox: BBox? = null
    private val lock = Any()

    /** Возвращает сглаженную позу или null, если человека нет в кадре. */
    fun process(proxy: ImageProxy): LivePose? = synchronized(lock) {
        val rotation = proxy.imageInfo.rotationDegrees
        var bitmap = proxy.toUprightBitmap(rotation) ?: return null
        try {
            bitmap = downscale(bitmap)
            val mpImage = BitmapImageBuilder(bitmap).build()
            val result = try {
                landmarker.detect(mpImage)
            } finally {
                mpImage.close()
            }
            val candidates = result.landmarks().mapNotNull { pose -> toCandidate(pose) }
            val chosen = choose(candidates) ?: run {
                previous = null
                previousBox = null
                return null
            }
            previousBox = chosen.bbox
            val smoothed = smooth(chosen.landmarks)
            previous = smoothed
            return LivePose(smoothed, bitmap.width, bitmap.height)
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Если в кадре несколько людей, выбираем того, кто ближе всего к предыдущему
     * положению; при первом кадре — самого крупного.
     */
    private fun choose(candidates: List<PoseCandidate>): PoseCandidate? {
        if (candidates.isEmpty()) return null
        val previous = previousBox
        if (previous == null) {
            return candidates.maxByOrNull { it.bbox.area * it.visibility }
        }
        return candidates.maxByOrNull { candidate ->
            val iou = previous.iou(candidate.bbox)
            val distance = previous.centerDistance(candidate.bbox)
            iou * 2f + (1f - distance.coerceIn(0f, 1f)) + 0.5f * candidate.visibility
        }
    }

    private fun toCandidate(pose: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>): PoseCandidate? {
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

    private fun smooth(current: List<Landmark>): List<Landmark> {
        val prev = previous ?: return current
        if (prev.size != current.size) return current
        return current.mapIndexed { index, lm ->
            val old = prev[index]
            Landmark(
                x = old.x * 0.45f + lm.x * 0.55f,
                y = old.y * 0.45f + lm.y * 0.55f,
                z = old.z * 0.45f + lm.z * 0.55f,
                visibility = max(old.visibility, lm.visibility),
            )
        }
    }

    private fun downscale(bitmap: Bitmap): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= MAX_SIDE) return bitmap
        val scale = MAX_SIDE.toFloat() / maxSide
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).roundToInt().coerceAtLeast(2),
            (bitmap.height * scale).roundToInt().coerceAtLeast(2),
            true,
        )
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    override fun close() {
        synchronized(lock) {
            landmarker.close()
            previous = null
            previousBox = null
        }
    }

    companion object {
        private const val MAX_SIDE = 480
    }
}

/**
 * RGBA_8888 ImageProxy → Bitmap с учётом поворота кадра.
 * Возвращает bitmap в той же ориентации, в которой превью показывает камеру.
 */
private fun ImageProxy.toUprightBitmap(rotationDegrees: Int): Bitmap? {
    val plane = planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    buffer.rewind()
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    if (rowStride <= 0 || pixelStride <= 0) return null

    val paddedWidth = rowStride / pixelStride
    val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
    padded.copyPixelsFromBuffer(buffer)
    val cropped = if (paddedWidth == width) {
        padded
    } else {
        Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
    }

    if (rotationDegrees == 0) return cropped
    val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
    val rotated = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
    if (rotated !== cropped) cropped.recycle()
    return rotated
}

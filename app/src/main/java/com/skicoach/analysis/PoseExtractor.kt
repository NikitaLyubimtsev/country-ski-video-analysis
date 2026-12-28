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
import com.skicoach.data.PoseFrame
import com.skicoach.data.TrackingInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import java.io.File
import kotlin.math.abs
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
    val tracking: TrackingInfo,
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
        seed: AthleteSeed? = null,
        onProgress: (Float) -> Unit,
    ): PoseExtraction = withContext(Dispatchers.Default) {
        val retriever = MediaMetadataRetriever()
        var landmarker: PoseLandmarker? = null
        try {
            retriever.setDataSource(videoPath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            if (durationMs <= 0L) throw IllegalStateException("Не удалось определить длительность видео.")
            val metadataRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            // OnePlus/Oppo HEVC+Dolby Vision иногда не отдают rotation через
            // MediaMetadataRetriever — читаем матрицу tkhd из контейнера.
            val tkhdRotation = Mp4Rotation.displayRotation(File(videoPath))
            val rotation = if (tkhdRotation != 0) tkhdRotation else metadataRotation
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (rawWidth <= 0 || rawHeight <= 0) throw IllegalStateException("Не удалось прочитать размеры видео.")

            val analyzedMs = minOf(durationMs, MAX_ANALYSIS_MS)
            val safeFps = fps.coerceIn(2f, 15f)
            val frameCount = (analyzedMs / 1000f * safeFps).roundToInt().coerceAtLeast(2)
            val frameIntervalMs = analyzedMs / frameCount

            val createdLandmarker = createLandmarker()
            landmarker = createdLandmarker
            // Метаданные поворота после перекодирования/обрезки могут врать
            // (например, пиксели уже повёрнуты, а rotation=0). Проверяем несколько
            // ориентаций на пробных кадрах и выбираем ту, где скелет увереннее и стоит ровно.
            // Доверяем метаданным/матрице. Pose-детекция на кадре с несколькими
            // людьми ошибалась и превращала корректный landscape в portrait.
            val effectiveRotation = rotation
            // Размеры берём с реального повёрнутого кадра: часть устройств
            // возвращает уже повёрнутый Bitmap, и raw-размеры могут не совпадать.
            val probe = decodeFrame(
                retriever,
                (analyzedMs / 2).coerceAtLeast(0L) * 1000L,
                rawWidth,
                rawHeight,
                effectiveRotation,
            )
            val rotated = effectiveRotation == 90 || effectiveRotation == 270
            val displayWidth = probe?.width ?: if (rotated) rawHeight else rawWidth
            val displayHeight = probe?.height ?: if (rotated) rawWidth else rawHeight
            probe?.recycle()

            val candidateFrames = ArrayList<CandidateFrame>(frameCount)
            for (index in 0 until frameCount) {
                coroutineContext.ensureActive()
                val tMs = index * frameIntervalMs
                val bitmap = decodeFrame(retriever, tMs * 1000L, rawWidth, rawHeight, effectiveRotation)
                val candidates = if (bitmap == null) {
                    emptyList()
                } else {
                    // MPImage.close() освобождает исходный Bitmap, поэтому для
                    // гистограммы внешнего вида держим независимую копию.
                    val appearanceSource = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    val detected = detect(landmarker, bitmap)
                    val enriched = detected.map { candidate ->
                        candidate.copy(
                            appearance = appearanceSource?.let {
                                Appearance.fromBitmap(it, candidate.bbox)
                            }
                        )
                    }
                    appearanceSource?.recycle()
                    bitmap.recycle()
                    enriched
                }
                candidateFrames += CandidateFrame(tMs, candidates)
                onProgress((index + 1).toFloat() / frameCount)
            }

            // Рамка выбранного спортсмена приходит из навигации без гистограммы
            // внешнего вида. Берём её с ближайшего кадра анализа, чтобы трекер
            // мог отличать выбранного от других людей по одежде.
            val resolvedSeed = seed?.let { original ->
                if (original.appearance != null) {
                    original
                } else {
                    val seedFrameIndex = candidateFrames.indices.minByOrNull {
                        abs(candidateFrames[it].tMs - original.tMs)
                    }
                    val seedCandidate = seedFrameIndex?.let { index ->
                        candidateFrames[index].candidates.maxByOrNull {
                            original.bbox.iou(it.bbox)
                        }
                    }
                    if (seedCandidate != null && original.bbox.iou(seedCandidate.bbox) >= 0.05f) {
                        var appearance = seedCandidate.appearance
                        if (appearance == null) {
                            // Гистограмма могла не посчитаться на маленьком bbox —
                            // пробуем взять кадр выбора и построить её ещё раз.
                            val seedFrame = decodeFrame(
                                retriever,
                                original.tMs * 1000L,
                                rawWidth,
                                rawHeight,
                                effectiveRotation,
                            )
                            if (seedFrame != null) {
                                appearance = Appearance.fromBitmap(seedFrame, seedCandidate.bbox)
                                seedFrame.recycle()
                            }
                        }
                        original.copy(appearance = appearance)
                    } else {
                        original
                    }
                }
            }
            val tracked = AthleteTracker().track(candidateFrames, resolvedSeed)
            // Если спортсмена выбрали вручную, не отбрасываем ролик из-за малого
            // покрытия: лучше отдать разбор с пометкой о низкой уверенности.
            val minCoverage = if (resolvedSeed != null) 0.02f else 0.08f
            if (tracked.info.coverage < minCoverage) {
                throw NoPoseDetectedException(
                    if (resolvedSeed != null) {
                        "Выбранного спортсмена почти не видно (меньше 2% кадров). Выберите кадр, " +
                            "где он крупнее, или снимите ближе и по центру."
                    } else {
                        "На видео не удалось уверенно найти одного спортсмена. Снимите лыжника " +
                            "целиком, сбоку, чтобы он занимал большую часть кадра."
                    }
                )
            }

            PoseExtraction(
                frames = tracked.frames,
                width = displayWidth,
                height = displayHeight,
                durationMs = durationMs,
                fps = safeFps,
                analyzedMs = analyzedMs,
                tracking = tracked.info,
            )
        } finally {
            landmarker?.close()
            runCatching { retriever.release() }
        }
    }

    private fun detectOrientation(
        retriever: MediaMetadataRetriever,
        metadataRotation: Int,
        analyzedMs: Long,
        rawWidth: Int,
        rawHeight: Int,
        landmarker: PoseLandmarker,
    ): Int {
        val candidates = listOf(
            metadataRotation,
            (metadataRotation + 90) % 360,
            (metadataRotation + 180) % 360,
            (metadataRotation + 270) % 360,
        ).distinct()
        val probeTimes = listOf(0.2f, 0.5f, 0.8f)
            .map { (analyzedMs * it).toLong().coerceAtLeast(0L) }

        var bestRotation = metadataRotation
        var bestScore = -1f
        candidates.forEach { candidate ->
            var score = 0f
            probeTimes.forEach { tMs ->
                val bitmap = decodeFrame(retriever, tMs * 1000L, rawWidth, rawHeight, candidate)
                if (bitmap != null) {
                    val poses = detect(landmarker, bitmap)
                    bitmap.recycle()
                    score += orientationScore(poses)
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestRotation = candidate
            }
        }
        return bestRotation
    }

    /** Уверенность позы + бонус за вертикальное положение (голова выше таза). */
    private fun orientationScore(poses: List<PoseCandidate>): Float {
        val best = poses.maxByOrNull { it.bbox.area * it.visibility } ?: return 0f
        val keyIndices = listOf(11, 12, 23, 24, 25, 26, 27, 28)
        val visibility = keyIndices
            .mapNotNull { best.landmarks.getOrNull(it)?.visibility }
            .average()
            .toFloat()
        val nose = best.landmarks.getOrNull(0)
        val hipsY = listOfNotNull(
            best.landmarks.getOrNull(23)?.y,
            best.landmarks.getOrNull(24)?.y,
        ).average().toFloat()
        val upright = if (nose != null && nose.y < hipsY) 0.4f else 0f
        return visibility + upright + best.bbox.area.coerceAtMost(0.5f)
    }

    private fun createLandmarker(): PoseLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath("pose_landmarker_lite.task")
            .setDelegate(if (useGpu) Delegate.GPU else Delegate.CPU)
            .build()

        val options = PoseLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumPoses(3)
            .setMinPoseDetectionConfidence(0.3f)
            .setMinPosePresenceConfidence(0.3f)
            .setMinTrackingConfidence(0.3f)
            .setOutputSegmentationMasks(false)
            .build()

        return PoseLandmarker.createFromOptions(context, options)
    }

    private fun detect(landmarker: PoseLandmarker, bitmap: Bitmap): List<PoseCandidate> {
        val mpImage = BitmapImageBuilder(bitmap).build()
        val result = try {
            landmarker.detect(mpImage)
        } finally {
            mpImage.close()
        }
        return deduplicatePoses(result.landmarks().mapNotNull { pose -> toCandidate(pose) })
    }

    /**
     * До трёх человек на кадр: трекер потом выберет одного по непрерывности.
     * Слишком маленькие/неуверенные детекции отбрасываем, чтобы фон не плодил траектории.
     */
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
        val left = visible.minOf { it.x }
        val right = visible.maxOf { it.x }
        val top = visible.minOf { it.y }
        val bottom = visible.maxOf { it.y }
        val bbox = BBox(
            left = (left - 0.005f).coerceIn(0f, 1f),
            top = (top - 0.005f).coerceIn(0f, 1f),
            right = (right + 0.005f).coerceIn(0f, 1f),
            bottom = (bottom + 0.005f).coerceIn(0f, 1f),
        )
        val keyIndices = listOf(11, 12, 23, 24, 25, 26, 27, 28)
        val visibility = keyIndices
            .mapNotNull { landmarks.getOrNull(it)?.visibility }
            .average()
            .toFloat()
        return PoseCandidate(landmarks, bbox, visibility)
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

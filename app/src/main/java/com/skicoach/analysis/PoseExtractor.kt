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

            // Если спортсмен уже выбран вручную, ведём динамическое ROI:
            // рамка следует за ним по скорости, а не остаётся на месте.
            val seedRoi = if (seed != null) {
                trackSeedWithRoi(
                    retriever = retriever,
                    landmarker = createdLandmarker,
                    seed = seed,
                    rotation = effectiveRotation,
                    rawWidth = rawWidth,
                    rawHeight = rawHeight,
                    frameCount = frameCount,
                    frameIntervalMs = frameIntervalMs,
                    analyzedMs = analyzedMs,
                    onProgress = onProgress,
                )
            } else null
            if (seedRoi != null) {
                return@withContext PoseExtraction(
                    frames = seedRoi.frames,
                    width = displayWidth,
                    height = displayHeight,
                    durationMs = durationMs,
                    fps = safeFps,
                    analyzedMs = analyzedMs,
                    tracking = seedRoi.info,
                )
            }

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

    private data class RoiResult(
        val frames: List<PoseFrame>,
        val info: TrackingInfo,
    )

    /**
     * Динамический ROI: каждый кадр ищем не по всему кадру, а в окне вокруг
     * предсказанной позиции выбранного спортсмена. Окно двигается по скорости,
     * увеличивается при промахе; другие лыжники вне окна отсекаются.
     */
    private fun trackSeedWithRoi(
        retriever: MediaMetadataRetriever,
        landmarker: PoseLandmarker,
        seed: AthleteSeed,
        rotation: Int,
        rawWidth: Int,
        rawHeight: Int,
        frameCount: Int,
        frameIntervalMs: Long,
        analyzedMs: Long,
        onProgress: (Float) -> Unit,
    ): RoiResult? {
        val times = LongArray(frameCount) { it * frameIntervalMs }
        val seedIndex = times.indices.minByOrNull { abs(times[it] - seed.tMs) } ?: return null
        if (seedIndex !in times.indices) return null

        val seedFrame = decodeFrame(retriever, times[seedIndex] * 1000L, rawWidth, rawHeight, rotation)
        val seedAppearance = seedFrame?.let { Appearance.fromBitmap(it, seed.bbox) }
        seedFrame?.recycle()

        val points = HashMap<Int, List<Landmark>>()
        val boxes = HashMap<Int, BBox>()
        val appearances = HashMap<Int, Appearance?>()

        var lastBox = seed.bbox
        var lastIndex = seedIndex
        var velocityX = 0f
        var velocityY = 0f
        var appearance = seedAppearance

        fun process(index: Int) {
            val dt = (index - lastIndex)
            val predicted = lastBox.shift(velocityX * dt, velocityY * dt)
            if (index !in 0 until frameCount) return
            val bitmap = decodeFrame(retriever, times[index] * 1000L, rawWidth, rawHeight, rotation)
            if (bitmap == null) {
                onProgress(index.toFloat() / frameCount)
                return
            }
            val crop = expandedRoi(predicted)
            val cropBitmap = runCatching {
                val left = (crop.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 2)
                val top = (crop.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 2)
                val right = (crop.right * bitmap.width).toInt().coerceIn(left + 2, bitmap.width)
                val bottom = (crop.bottom * bitmap.height).toInt().coerceIn(top + 2, bitmap.height)
                val cut = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                val scaled = if (cut.width < 360 && cut.height < 480) {
                    val factor = minOf(640f / cut.width, 640f / cut.height).coerceAtLeast(1f)
                    Bitmap.createScaledBitmap(
                        cut, (cut.width * factor).toInt(), (cut.height * factor).toInt(), true,
                    ).also { if (it !== cut) cut.recycle() }
                } else cut
                scaled
            }.getOrNull()

            val candidates = if (cropBitmap != null) {
                val raw = detect(landmarker, cropBitmap)
                cropBitmap.recycle()
                raw.map { candidate ->
                    val mappedLandmarks = candidate.landmarks.map { lm ->
                        Landmark(
                            x = (crop.left + lm.x * crop.width).coerceIn(0f, 1f),
                            y = (crop.top + lm.y * crop.height).coerceIn(0f, 1f),
                            z = lm.z,
                            visibility = lm.visibility,
                        )
                    }
                    val mappedBox = BBox(
                        left = (crop.left + candidate.bbox.left * crop.width).coerceIn(0f, 1f),
                        top = (crop.top + candidate.bbox.top * crop.height).coerceIn(0f, 1f),
                        right = (crop.left + candidate.bbox.right * crop.width).coerceIn(0f, 1f),
                        bottom = (crop.top + candidate.bbox.bottom * crop.height).coerceIn(0f, 1f),
                    )
                    candidate.copy(
                        landmarks = mappedLandmarks,
                        bbox = mappedBox,
                        appearance = Appearance.fromBitmap(bitmap, mappedBox),
                    )
                }
            } else emptyList()
            bitmap.recycle()

            val chosen = candidates
                .map { candidate ->
                    val iou = predicted.iou(candidate.bbox)
                    val distance = predicted.centerDistance(candidate.bbox)
                    val size = predicted.sizeRatio(candidate.bbox)
                    val app = appearance?.similarity(candidate.appearance) ?: 0.5f
                    val score = iou * 2.5f + app * 2.2f + (1f - distance.coerceIn(0f, 1f)) * 1.2f + size * 0.3f
                    candidate to (score to app)
                }
                .filter { (candidate, score) ->
                    val iou = predicted.iou(candidate.bbox)
                    val distance = predicted.centerDistance(candidate.bbox)
                    iou >= 0.03f || distance <= 0.32f || score.second >= 0.62f
                }
                .maxByOrNull { it.second.first }
                ?.first
                ?.takeIf { candidate ->
                    if (index == seedIndex) return@takeIf true
                    // Если человек уходит за край кадра, MediaPipe может вернуть
                    // обрезанный «огрызок»: рамка резко уменьшается. Не считаем
                    // его той же позой и не рисуем скелет-обрубок.
                    val heightRatio = candidate.bbox.height /
                        lastBox.height.coerceAtLeast(0.05f)
                    val widthRatio = candidate.bbox.width /
                        lastBox.width.coerceAtLeast(0.03f)
                    heightRatio in 0.6f..1.75f && widthRatio in 0.5f..2.0f
                }

            if (chosen != null) {
                val dtSafe = (index - lastIndex).coerceAtLeast(1)
                val vx = (chosen.bbox.centerX - lastBox.centerX) / dtSafe
                val vy = (chosen.bbox.centerY - lastBox.centerY) / dtSafe
                velocityX = velocityX * 0.55f + vx * 0.45f
                velocityY = velocityY * 0.55f + vy * 0.45f
                appearance = appearance?.blended(chosen.appearance, 0.25f) ?: chosen.appearance
                lastBox = chosen.bbox
                lastIndex = index
                points[index] = chosen.landmarks
                boxes[index] = chosen.bbox
                appearances[index] = chosen.appearance
            }
            onProgress((index + 1).toFloat() / frameCount)
        }

        process(seedIndex)
        for (index in seedIndex + 1 until frameCount) process(index)

        lastBox = boxes[seedIndex] ?: seed.bbox
        lastIndex = seedIndex
        velocityX = 0f
        velocityY = 0f
        appearance = appearances[seedIndex] ?: seedAppearance
        for (index in seedIndex - 1 downTo 0) process(index)

        if (points.isEmpty()) return null

        val coverage = points.size.toFloat() / frameCount.coerceAtLeast(1)
        val interpolated = interpolateGapsRoi(points, frameCount)
        val frames = times.mapIndexed { index, tMs ->
            PoseFrame(tMs, interpolated[index] ?: emptyList())
        }
        val message = if (coverage >= 0.5f) {
            "Спортсмен выбран вручную; ROI-трекинг ведёт его по кадрам (${(coverage * 100).toInt()}% кадров)."
        } else {
            "Спортсмен выбран вручную, но ROI-трекинг видит его только ${(coverage * 100).toInt()}% кадров — " +
                "выберите кадр, где он лучше виден."
        }
        return RoiResult(
            frames = frames,
            info = TrackingInfo(
                peopleMax = 1,
                tracks = 1,
                coverage = coverage,
                message = message,
            ),
        )
    }

    private fun expandedRoi(box: BBox): BBox {
        val width = maxOf(box.width * 2.1f, 0.10f).coerceAtMost(1f)
        val height = maxOf(box.height * 2.1f, 0.14f).coerceAtMost(1f)
        val left = (box.centerX - width / 2f).coerceIn(0f, 1f - width)
        val top = (box.centerY - height / 2f).coerceIn(0f, 1f - height)
        return BBox(left, top, (left + width).coerceAtMost(1f), (top + height).coerceAtMost(1f))
    }

    private fun interpolateGapsRoi(points: Map<Int, List<Landmark>>, total: Int): Map<Int, List<Landmark>> {
        if (points.size < 2) return points
        val result = HashMap(points)
        val known = points.keys.sorted()
        for (i in 0 until known.size - 1) {
            val from = known[i]
            val to = known[i + 1]
            if (to - from !in 2..5) continue
            val a = points[from] ?: continue
            val b = points[to] ?: continue
            if (a.size != b.size) continue
            for (frame in from + 1 until to) {
                val t = (frame - from).toFloat() / (to - from)
                result[frame] = a.mapIndexed { index, landmark ->
                    val target = b[index]
                    Landmark(
                        x = landmark.x + (target.x - landmark.x) * t,
                        y = landmark.y + (target.y - landmark.y) * t,
                        z = landmark.z + (target.z - landmark.z) * t,
                        visibility = minOf(landmark.visibility, target.visibility) * 0.8f,
                    )
                }
            }
        }
        return result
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

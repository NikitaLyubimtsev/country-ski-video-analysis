package com.skicoach.analysis

import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import com.skicoach.data.TrackingInfo
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class BBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val area: Float get() = width * height
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun iou(other: BBox): Float {
        val interLeft = max(left, other.left)
        val interTop = max(top, other.top)
        val interRight = min(right, other.right)
        val interBottom = min(bottom, other.bottom)
        val interWidth = (interRight - interLeft).coerceAtLeast(0f)
        val interHeight = (interBottom - interTop).coerceAtLeast(0f)
        val intersection = interWidth * interHeight
        val union = area + other.area - intersection
        return if (union > 0f) intersection / union else 0f
    }

    fun centerDistance(other: BBox): Float {
        val dx = centerX - other.centerX
        val dy = centerY - other.centerY
        return sqrt(dx * dx + dy * dy)
    }

    fun sizeRatio(other: BBox): Float {
        val a = max(area, 0.000001f)
        val b = max(other.area, 0.000001f)
        return min(a, b) / max(a, b)
    }
}

data class PoseCandidate(
    val landmarks: List<Landmark>,
    val bbox: BBox,
    val visibility: Float,
)

data class CandidateFrame(
    val tMs: Long,
    val candidates: List<PoseCandidate>,
)

/** Ручной выбор спортсмена: момент кадра и рамка выбранного человека. */
data class AthleteSeed(
    val tMs: Long,
    val bbox: BBox,
)

data class TrackingResult(
    val frames: List<PoseFrame>,
    val info: TrackingInfo,
)

/**
 * Выбирает одного спортсмена из нескольких людей в кадре.
 *
 * Работает офлайн по всем кадрам: строит траектории (IoU + смещение центра +
 * похожесть размера), затем берёт самую длинную и крупную траекторию.
 * Это устойчивее, чем «первая поза» или выбор по одному кадру: на массовых
 * стартах MediaPipe может менять порядок людей от кадра к кадру.
 */
class AthleteTracker(
    private val maxGapFrames: Int = 8,
    private val minArea: Float = 0.004f,
    private val minVisibility: Float = 0.25f,
    private val iouThreshold: Float = 0.10f,
    private val distanceThreshold: Float = 0.18f,
) {

    private data class Track(
        val id: Int,
        val firstIndex: Int,
        var lastIndex: Int,
        var lastBox: BBox,
        var count: Int = 0,
        var areaSum: Float = 0f,
        var visibilitySum: Float = 0f,
        val points: MutableMap<Int, List<Landmark>> = mutableMapOf(),
    )

    fun track(frames: List<CandidateFrame>, seed: AthleteSeed? = null): TrackingResult {
        val tracks = ArrayList<Track>()
        var nextId = 0
        var peopleMax = 0

        frames.forEachIndexed { index, frame ->
            val candidates = frame.candidates.filter {
                it.bbox.area >= minArea && it.visibility >= minVisibility
            }
            peopleMax = max(peopleMax, candidates.size)

            val pairs = ArrayList<Triple<Track, Int, Float>>()
            tracks.forEach { track ->
                if (index - track.lastIndex <= maxGapFrames) {
                    candidates.forEachIndexed { candidateIndex, candidate ->
                        val iou = track.lastBox.iou(candidate.bbox)
                        val distance = track.lastBox.centerDistance(candidate.bbox)
                        val sizeRatio = track.lastBox.sizeRatio(candidate.bbox)
                        val closeEnough = iou >= iouThreshold ||
                            (distance <= distanceThreshold && sizeRatio >= 0.35f)
                        if (closeEnough) {
                            val score = iou * 3f +
                                (1f - distance.coerceIn(0f, 1f)) +
                                (1f - abs(1f - sizeRatio)).coerceIn(0f, 1f) * 0.5f
                            pairs += Triple(track, candidateIndex, score)
                        }
                    }
                }
            }
            pairs.sortByDescending { it.third }

            val usedCandidates = HashSet<Int>()
            val updatedTracks = HashSet<Int>()
            pairs.forEach { (track, candidateIndex, _) ->
                if (track.id in updatedTracks || candidateIndex in usedCandidates) return@forEach
                val candidate = candidates[candidateIndex]
                track.lastIndex = index
                track.lastBox = candidate.bbox
                track.count++
                track.areaSum += candidate.bbox.area
                track.visibilitySum += candidate.visibility
                track.points[index] = candidate.landmarks
                usedCandidates += candidateIndex
                updatedTracks += track.id
            }

            candidates.forEachIndexed { candidateIndex, candidate ->
                if (candidateIndex in usedCandidates) return@forEachIndexed
                tracks += Track(
                    id = nextId++,
                    firstIndex = index,
                    lastIndex = index,
                    lastBox = candidate.bbox,
                    count = 1,
                    areaSum = candidate.bbox.area,
                    visibilitySum = candidate.visibility,
                    points = mutableMapOf(index to candidate.landmarks),
                )
            }
        }

        if (tracks.isEmpty()) {
            return TrackingResult(
                frames = frames.map { PoseFrame(it.tMs, emptyList()) },
                info = TrackingInfo(
                    peopleMax = peopleMax,
                    tracks = 0,
                    coverage = 0f,
                    message = "Спортсмен не найден в кадре.",
                ),
            )
        }

        val automatic = tracks.maxByOrNull { score(it, frames.size) }!!
        val seedTrack = if (seed != null) findSeedTrack(tracks, frames, seed) else null
        val best = seedTrack ?: automatic
        val coverage = best.count.toFloat() / frames.size.coerceAtLeast(1)
        // Короткие пропуски (до 5 кадров) линейно восстанавливаем: это сохраняет
        // непрерывность метрик, когда лыжник на секунду ушёл за спину/дерево.
        val points = interpolateShortGaps(best.points, frames.size)
        val filled = frames.mapIndexed { index, frame ->
            PoseFrame(frame.tMs, points[index] ?: emptyList())
        }
        val stableTracks = tracks.count { it.count >= 3 }
        val manualPrefix = if (seedTrack != null) "Спортсмен выбран вручную. " else ""

        val message = when {
            seedTrack != null && coverage < 0.5f ->
                "Спортсмен выбран вручную, но виден только ${(coverage * 100).toInt()}% кадров — " +
                    "выберите кадр, где он лучше виден."
            seedTrack != null -> "Спортсмен выбран вручную; трекинг удерживает его ${(coverage * 100).toInt()}% кадров."
            peopleMax <= 1 -> "В кадре один человек — захват стабилен."
            coverage >= 0.8f -> "В кадре до $peopleMax человек. Выбран самый крупный и стабильный спортсмен."
            coverage >= 0.5f -> "В кадре до $peopleMax человек. Спортсмен выбран, но иногда теряется из виду."
            else -> manualPrefix + "В кадре до $peopleMax человек. Выбранный спортсмен виден меньше половины кадров — переснимите ближе и по центру."
        }

        return TrackingResult(
            frames = filled,
            info = TrackingInfo(
                peopleMax = peopleMax,
                tracks = stableTracks,
                coverage = coverage,
                message = message,
            ),
        )
    }

    /**
     * Ищет траекторию, проходящую через рамку, которую пользователь выбрал тапом.
     * Сравниваем по IoU и расстоянию центров в кадре выбора.
     */
    private fun findSeedTrack(
        tracks: List<Track>,
        frames: List<CandidateFrame>,
        seed: AthleteSeed,
    ): Track? {
        val seedIndex = frames.indices.minByOrNull { abs(frames[it].tMs - seed.tMs) } ?: return null
        val matches = tracks.mapNotNull { track ->
            val point = track.points[seedIndex]
                ?: track.points[seedIndex - 1]
                ?: track.points[seedIndex + 1]
                ?: return@mapNotNull null
            val box = bboxOf(point) ?: return@mapNotNull null
            val iou = seed.bbox.iou(box)
            val distance = seed.bbox.centerDistance(box)
            if (iou < 0.05f && distance > 0.2f) return@mapNotNull null
            track to (iou * 2f + (1f - distance.coerceIn(0f, 1f)))
        }
        return matches.maxByOrNull { it.second }?.first
    }

    private fun bboxOf(landmarks: List<Landmark>): BBox? {
        val visible = landmarks.filter { it.visibility >= 0.3f }
        if (visible.size < 6) return null
        return BBox(
            left = visible.minOf { it.x },
            top = visible.minOf { it.y },
            right = visible.maxOf { it.x },
            bottom = visible.maxOf { it.y },
        )
    }

    private fun interpolateShortGaps(
        points: Map<Int, List<Landmark>>,
        totalFrames: Int,
    ): Map<Int, List<Landmark>> {
        if (points.size < 2) return points
        val result = HashMap(points)
        val known = points.keys.sorted()
        for (index in 0 until known.size - 1) {
            val from = known[index]
            val to = known[index + 1]
            val gap = to - from - 1
            if (gap !in 1..5) continue
            val start = points[from] ?: continue
            val end = points[to] ?: continue
            if (start.size != end.size) continue
            for (frame in from + 1 until to) {
                val fraction = (frame - from).toFloat() / (to - from)
                result[frame] = start.mapIndexed { landmarkIndex, landmark ->
                    val target = end[landmarkIndex]
                    Landmark(
                        x = landmark.x + (target.x - landmark.x) * fraction,
                        y = landmark.y + (target.y - landmark.y) * fraction,
                        z = landmark.z + (target.z - landmark.z) * fraction,
                        visibility = minOf(landmark.visibility, target.visibility) * 0.8f,
                    )
                }
            }
        }
        return result
    }

    private fun score(track: Track, totalFrames: Int): Float {
        val coverage = track.count.toFloat() / totalFrames.coerceAtLeast(1)
        val averageArea = track.areaSum / track.count.coerceAtLeast(1)
        val averageVisibility = track.visibilitySum / track.count.coerceAtLeast(1)
        // Крупный план важнее «случайного прохожего», который виден все кадры,
        // но занимает пару процентов площади: на соревнованиях цель — главный объект.
        val areaFactor = (averageArea / 0.3f).coerceIn(0f, 1f)
        return coverage * (0.35f + 0.5f * areaFactor + 0.15f * averageVisibility)
    }
}

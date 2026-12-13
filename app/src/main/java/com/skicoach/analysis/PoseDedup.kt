package com.skicoach.analysis

/**
 * MediaPipe иногда отдаёт одного человека двумя рамками (например, на фронтальном
 * ракурсе с приближающимся лыжником). Такие дубликаты склеиваем, иначе трекер
 * видит «двух спортсменов» и перескакивает между ними.
 */
fun deduplicatePoses(candidates: List<PoseCandidate>): List<PoseCandidate> {
    if (candidates.size < 2) return candidates
    val sorted = candidates.sortedByDescending { it.bbox.area * it.visibility }
    val result = ArrayList<PoseCandidate>(sorted.size)
    for (candidate in sorted) {
        val duplicate = result.any { kept ->
            val iou = kept.bbox.iou(candidate.bbox)
            val centerInside = candidate.bbox.centerX in kept.bbox.left..kept.bbox.right &&
                candidate.bbox.centerY in kept.bbox.top..kept.bbox.bottom
            val areaRatio = candidate.bbox.area / kept.bbox.area.coerceAtLeast(0.000001f)
            iou > 0.45f || (centerInside && areaRatio > 0.35f && areaRatio < 1.8f)
        }
        if (!duplicate) result += candidate
    }
    return result
}

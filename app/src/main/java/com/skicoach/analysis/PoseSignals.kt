package com.skicoach.analysis

import com.skicoach.data.Landmark
import com.skicoach.data.PoseFrame
import com.skicoach.data.PoseIndex

/** Одна точка временного ряда: tMs и значения для левой/правой стороны. */
data class SignalPoint(val tMs: Long, val left: Float?, val right: Float?)

/**
 * Временные ряды для графиков: углы коленей, высота таза, кисти, наклон.
 * Все величины в пикселях/процентах роста, чтобы не зависеть от разрешения.
 */
class PoseSignals(
    val knee: List<SignalPoint>,
    val hipHeight: List<SignalPoint>,
    val wrist: List<SignalPoint>,
    val lean: List<SignalPoint>,
    val durationMs: Long,
) {
    companion object {
        fun compute(frames: List<PoseFrame>, width: Int, height: Int): PoseSignals {
            val bodyScale = medianBodyScale(frames, width, height)
            val knee = frames.map { frame ->
                SignalPoint(
                    tMs = frame.tMs,
                    left = kneeAngle(frame.landmarks, Side.LEFT, width, height),
                    right = kneeAngle(frame.landmarks, Side.RIGHT, width, height),
                )
            }
            val hip = frames.map { frame ->
                val hipY = midY(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                val ankleY = midY(frame.landmarks, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, width, height)
                val scale = frameBodyScale(frame.landmarks, width, height) ?: bodyScale
                val value = if (hipY != null && ankleY != null) {
                    (hipY - ankleY) / scale * 100f
                } else null
                SignalPoint(frame.tMs, value, null)
            }
            val wrist = frames.map { frame ->
                val shoulderY = midY(
                    frame.landmarks,
                    PoseIndex.LEFT_SHOULDER,
                    PoseIndex.RIGHT_SHOULDER,
                    width,
                    height,
                )
                val scale = frameBodyScale(frame.landmarks, width, height) ?: bodyScale
                SignalPoint(
                    tMs = frame.tMs,
                    left = wristOffset(frame.landmarks, PoseIndex.LEFT_WRIST, shoulderY, scale, height),
                    right = wristOffset(frame.landmarks, PoseIndex.RIGHT_WRIST, shoulderY, scale, height),
                )
            }
            val lean = frames.map { frame ->
                val hipPoint = midPoint(frame.landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                val shoulderPoint = midPoint(
                    frame.landmarks,
                    PoseIndex.LEFT_SHOULDER,
                    PoseIndex.RIGHT_SHOULDER,
                    width,
                    height,
                )
                val value = if (hipPoint != null && shoulderPoint != null) {
                    Geometry.torsoLeanDeg(hipPoint, shoulderPoint)
                } else null
                SignalPoint(frame.tMs, value, null)
            }
            return PoseSignals(
                knee = smooth(knee),
                hipHeight = smooth(hip),
                wrist = smooth(wrist),
                lean = smooth(lean),
                durationMs = frames.lastOrNull()?.tMs ?: 0L,
            )
        }

        private fun smooth(points: List<SignalPoint>, window: Int = 3): List<SignalPoint> {
            if (points.size < window) return points
            fun smoothValues(selector: (SignalPoint) -> Float?): List<Float?> {
                val values = points.map(selector)
                return values.indices.map { index ->
                    var sum = 0f
                    var count = 0
                    for (offset in -window / 2..window / 2) {
                        val value = values.getOrNull(index + offset) ?: continue
                        sum += value
                        count++
                    }
                    if (count > 0) sum / count else null
                }
            }
            val left = smoothValues { it.left }
            val right = smoothValues { it.right }
            return points.mapIndexed { index, point ->
                point.copy(left = left[index], right = right[index])
            }
        }

        fun kneeAngle(landmarks: List<Landmark>, side: Side, width: Int, height: Int): Float? {
            val hipIndex = if (side == Side.LEFT) PoseIndex.LEFT_HIP else PoseIndex.RIGHT_HIP
            val kneeIndex = if (side == Side.LEFT) PoseIndex.LEFT_KNEE else PoseIndex.RIGHT_KNEE
            val ankleIndex = if (side == Side.LEFT) PoseIndex.LEFT_ANKLE else PoseIndex.RIGHT_ANKLE
            val hip = visiblePoint(landmarks, hipIndex, width, height) ?: return null
            val knee = visiblePoint(landmarks, kneeIndex, width, height) ?: return null
            val ankle = visiblePoint(landmarks, ankleIndex, width, height) ?: return null
            return Geometry.angle(hip, knee, ankle)
        }

        fun hipAngle(landmarks: List<Landmark>, width: Int, height: Int): Float? {
            val shoulder = midPoint(landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
                ?: return null
            val hip = midPoint(landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                ?: return null
            val knee = midPoint(landmarks, PoseIndex.LEFT_KNEE, PoseIndex.RIGHT_KNEE, width, height)
                ?: return null
            return Geometry.angle(shoulder, hip, knee)
        }

        fun torsoLean(landmarks: List<Landmark>, width: Int, height: Int): Float? {
            val shoulder = midPoint(landmarks, PoseIndex.LEFT_SHOULDER, PoseIndex.RIGHT_SHOULDER, width, height)
                ?: return null
            val hip = midPoint(landmarks, PoseIndex.LEFT_HIP, PoseIndex.RIGHT_HIP, width, height)
                ?: return null
            return Geometry.torsoLeanDeg(hip, shoulder)
        }

        private fun wristOffset(
            landmarks: List<Landmark>,
            wristIndex: Int,
            shoulderY: Float?,
            scale: Float,
            height: Int,
        ): Float? {
            if (shoulderY == null) return null
            val wrist = landmarks.getOrNull(wristIndex)?.takeIf { Geometry.visible(it) } ?: return null
            return (wrist.y * height - shoulderY) / scale * 100f
        }

        private fun midPoint(
            landmarks: List<Landmark>,
            first: Int,
            second: Int,
            width: Int,
            height: Int,
        ): Pt? {
            val a = visiblePoint(landmarks, first, width, height) ?: return null
            val b = visiblePoint(landmarks, second, width, height) ?: return null
            return Geometry.mid(a, b)
        }

        private fun visiblePoint(
            landmarks: List<Landmark>,
            index: Int,
            width: Int,
            height: Int,
        ): Pt? {
            val lm = landmarks.getOrNull(index)?.takeIf { Geometry.visible(it) } ?: return null
            return Geometry.point(lm, width, height)
        }

        private fun midY(
            landmarks: List<Landmark>,
            first: Int,
            second: Int,
            width: Int,
            height: Int,
        ): Float? {
            val a = visiblePoint(landmarks, first, width, height) ?: return null
            val b = visiblePoint(landmarks, second, width, height) ?: return null
            return (a.y + b.y) / 2f
        }

        private fun frameBodyScale(landmarks: List<Landmark>, width: Int, height: Int): Float? {
            val nose = visiblePoint(landmarks, PoseIndex.NOSE, width, height) ?: return null
            val ankleY = midY(landmarks, PoseIndex.LEFT_ANKLE, PoseIndex.RIGHT_ANKLE, width, height)
                ?: return null
            val ankleX = listOfNotNull(
                visiblePoint(landmarks, PoseIndex.LEFT_ANKLE, width, height)?.x,
                visiblePoint(landmarks, PoseIndex.RIGHT_ANKLE, width, height)?.x,
            ).average().toFloat()
            val dx = nose.x - ankleX
            val dy = nose.y - ankleY
            val length = kotlin.math.sqrt(dx * dx + dy * dy)
            return length.takeIf { it > 1f }
        }

        private fun medianBodyScale(frames: List<PoseFrame>, width: Int, height: Int): Float {
            val values = frames.mapNotNull { frameBodyScale(it.landmarks, width, height) }
            if (values.isEmpty()) return 1f
            return values.sorted()[values.size / 2].coerceAtLeast(1f)
        }
    }
}

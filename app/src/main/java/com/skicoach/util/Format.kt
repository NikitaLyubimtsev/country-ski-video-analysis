package com.skicoach.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val RU = Locale("ru", "RU")

fun formatDate(ms: Long): String =
    SimpleDateFormat("d MMMM, HH:mm", RU).format(Date(ms))

fun formatShortDate(ms: Long): String =
    SimpleDateFormat("d MMM, HH:mm", RU).format(Date(ms))

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

fun formatMetric(value: Float): String {
    val rounded = value.roundToInt().toFloat()
    return if (abs(value - rounded) < 0.05f) rounded.roundToInt().toString()
    else String.format(Locale.US, "%.1f", value)
}

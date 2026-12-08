package com.skicoach.analysis

import com.skicoach.data.AiMode
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/**
 * Тарифы DeepSeek Flash (на момент 0.4.0): вход $0.15/$0.30 за 1M токенов
 * (вне пик/пик, cache miss), cache hit $0.003/$0.006, выход $0.60/$1.20.
 * Пик: 01:00–04:00 и 06:00–10:00 UTC по будням.
 */
object DeepSeekPricing {

    private const val MISS_OFF = 0.15 / 1_000_000
    private const val MISS_PEAK = 0.30 / 1_000_000
    private const val HIT_OFF = 0.003 / 1_000_000
    private const val HIT_PEAK = 0.006 / 1_000_000
    private const val OUT_OFF = 0.60 / 1_000_000
    private const val OUT_PEAK = 1.20 / 1_000_000

    fun isPeak(now: Instant = Instant.now()): Boolean {
        val utc = now.atZone(ZoneOffset.UTC)
        val day = utc.dayOfWeek
        if (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY) return false
        val hour = utc.hour
        return hour in 1..3 || hour in 6..9
    }

    fun costUsd(
        promptTokens: Int,
        completionTokens: Int,
        cacheHitTokens: Int = 0,
        peak: Boolean = isPeak(),
    ): Float {
        val hit = cacheHitTokens.coerceIn(0, promptTokens)
        val miss = (promptTokens - hit).coerceAtLeast(0)
        val input = miss * (if (peak) MISS_PEAK else MISS_OFF) +
            hit * (if (peak) HIT_PEAK else HIT_OFF)
        val output = completionTokens * (if (peak) OUT_PEAK else OUT_OFF)
        return (input + output).toFloat()
    }

    data class Estimate(val lowUsd: Float, val highUsd: Float)

    /** Грубая оценка до запроса: 4/8 кадров, текст промпта и запас на ответ. */
    fun estimate(mode: AiMode): Estimate {
        val images = if (mode == AiMode.QUICK) 4 else 8
        val imageTokens = images * 400
        val textTokens = if (mode == AiMode.QUICK) 1_500 else 2_800
        // В глубоком режиме в output входят и reasoning-токены.
        val outputTokens = if (mode == AiMode.QUICK) 800 else 4_000
        return Estimate(
            lowUsd = costUsd(textTokens + imageTokens, outputTokens, 0, peak = false),
            highUsd = costUsd(textTokens + imageTokens, outputTokens, 0, peak = true),
        )
    }

    fun formatUsd(value: Float): String = when {
        value >= 0.1f -> String.format(Locale.US, "\$%.2f", value)
        value >= 0.01f -> String.format(Locale.US, "\$%.3f", value)
        value >= 0.001f -> String.format(Locale.US, "\$%.4f", value)
        else -> String.format(Locale.US, "\$%.5f", value)
    }

    fun estimateText(mode: AiMode): String {
        val estimate = estimate(mode)
        return "${formatUsd(estimate.lowUsd)}–${formatUsd(estimate.highUsd)} за разбор"
    }
}

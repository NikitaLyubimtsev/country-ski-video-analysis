package com.skicoach

import com.skicoach.analysis.DeepSeekPricing
import com.skicoach.data.AiMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DeepSeekPricingTest {

    @Test
    fun `peak hours are weekdays 01-04 and 06-10 UTC`() {
        // 2026-12-07 — понедельник.
        assertTrue(DeepSeekPricing.isPeak(Instant.parse("2026-12-07T02:00:00Z")))
        assertTrue(DeepSeekPricing.isPeak(Instant.parse("2026-12-07T06:00:00Z")))
        assertTrue(DeepSeekPricing.isPeak(Instant.parse("2026-12-07T09:59:00Z")))
        assertTrue(!DeepSeekPricing.isPeak(Instant.parse("2026-12-07T04:00:00Z")))
        assertTrue(!DeepSeekPricing.isPeak(Instant.parse("2026-12-07T10:00:00Z")))
        assertTrue(!DeepSeekPricing.isPeak(Instant.parse("2026-12-07T12:00:00Z")))
        // 2026-12-05 — суббота.
        assertTrue(!DeepSeekPricing.isPeak(Instant.parse("2026-12-05T02:00:00Z")))
    }

    @Test
    fun `cost uses peak and off-peak tariffs`() {
        val offPeakInput = DeepSeekPricing.costUsd(1_000_000, 0, peak = false)
        val peakInput = DeepSeekPricing.costUsd(1_000_000, 0, peak = true)
        assertEquals(0.15f, offPeakInput, 0.0001f)
        assertEquals(0.30f, peakInput, 0.0001f)

        val output = DeepSeekPricing.costUsd(0, 1_000_000, peak = false)
        assertEquals(0.60f, output, 0.0001f)
    }

    @Test
    fun `cache hits are much cheaper`() {
        val miss = DeepSeekPricing.costUsd(1_000_000, 0, cacheHitTokens = 0, peak = false)
        val hit = DeepSeekPricing.costUsd(1_000_000, 0, cacheHitTokens = 1_000_000, peak = false)
        assertTrue(hit < miss / 10f)
    }

    @Test
    fun `deep estimate is more expensive than quick`() {
        val quick = DeepSeekPricing.estimate(AiMode.QUICK)
        val deep = DeepSeekPricing.estimate(AiMode.DEEP)
        assertTrue(deep.lowUsd > quick.lowUsd)
        assertTrue(deep.highUsd > deep.lowUsd)
    }
}

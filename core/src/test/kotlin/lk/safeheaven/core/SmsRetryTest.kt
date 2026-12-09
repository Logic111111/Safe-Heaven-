package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmsRetryTest {
    private val t0 = 1_000_000L

    @Test
    fun `gaps grow and then stay at 10 minutes`() {
        assertEquals(listOf(30L, 60, 120, 240, 480, 600, 600, 600), (1..8).map { SmsRetry.backoffMs(it) / 1000 })
    }

    @Test
    fun `a failed text is retried after its gap`() {
        assertFalse(SmsRetry.due(true, false, 1, t0, t0, t0 + 20_000), "too soon")
        assertTrue(SmsRetry.due(true, false, 1, t0, t0, t0 + 30_000))
        assertTrue(SmsRetry.due(true, false, 3, t0, t0, t0 + 120_000))
    }

    @Test
    fun `signal coming back sends a failed text at once, but never a sent or in-flight one`() {
        assertTrue(SmsRetry.due(true, false, 5, t0, t0, t0 + 5_000, signalBack = true), "no 8 minute wait")
        assertFalse(SmsRetry.due(false, false, 1, t0, t0, t0 + 5_000, signalBack = true), "already sent")
        assertFalse(SmsRetry.due(false, true, 1, t0, t0, t0 + 5_000, signalBack = true), "the radio may still answer")
        assertFalse(SmsRetry.due(true, false, 8, t0, t0, t0 + 5_000, signalBack = true), "the cap still holds")
    }

    @Test
    fun `sent and delivered texts are never resent`() {
        assertFalse(SmsRetry.due(false, false, 1, t0, t0, t0 + 3_600_000))
    }

    @Test
    fun `a text stuck in sending for 3 minutes is resent`() {
        assertFalse(SmsRetry.due(false, true, 1, t0, t0, t0 + 60_000), "the radio may still answer")
        assertTrue(SmsRetry.due(false, true, 1, t0, t0, t0 + 181_000))
        assertFalse(SmsRetry.due(false, true, 2, t0, t0, t0 + 600_000), "but only once")
    }

    @Test
    fun `retries stop after 8 sends or 2 hours`() {
        assertFalse(SmsRetry.due(true, false, 8, t0, t0, t0 + 3_600_000))
        assertFalse(SmsRetry.due(true, false, 2, t0 + 7_000_000, t0, t0 + 7_300_000))
    }
}

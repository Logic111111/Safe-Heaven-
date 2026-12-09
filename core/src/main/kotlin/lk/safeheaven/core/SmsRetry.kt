package lk.safeheaven.core

/**
 * When to send a text again that did not go out. A signal blackspot (lift, basement, rural road) or a
 * busy radio must not leave her circle uninformed: failed texts are retried with growing gaps
 * (30 s, 1, 2, 4, 8, then every 10 min) up to [MAX_ATTEMPTS] sends, for at most [GIVE_UP_MS].
 */
object SmsRetry {
    const val MAX_ATTEMPTS = 8
    const val GIVE_UP_MS = 2 * 60 * 60_000L
    /** "Sending" this long with no result from the radio counts as lost. */
    const val STUCK_MS = 3 * 60_000L

    fun backoffMs(attempts: Int): Long = (30_000L shl (attempts - 1).coerceIn(0, 5)).coerceAtMost(10 * 60_000L)

    /**
     * [failed]: the radio reported a failure. [sending]: still waiting for the radio. [attempts]: sends so far.
     * [lastTryMs]: when the last send started. [firstMs]: when the alert was first texted.
     * [signalBack]: the phone just got mobile signal back, so a failed text goes now instead of after its wait.
     */
    fun due(
        failed: Boolean, sending: Boolean, attempts: Int, lastTryMs: Long, firstMs: Long, nowMs: Long,
        signalBack: Boolean = false,
    ): Boolean {
        if (attempts >= MAX_ATTEMPTS || nowMs - firstMs > GIVE_UP_MS) return false
        // Only once: a phone that never reports results must not send her circle the same text 8 times.
        val stuck = sending && attempts < 2 && nowMs - lastTryMs > STUCK_MS
        return (failed || stuck) && (signalBack || nowMs - lastTryMs >= backoffMs(attempts))
    }
}

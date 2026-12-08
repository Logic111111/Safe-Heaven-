package lk.safeheaven.core

/**
 * Drops GPS fixes that would put her somewhere she is not: a fix far vaguer than the last good one
 * (a cell-tower guess after a GPS fix), or a jump faster than any vehicle once both fixes' error
 * margins are allowed for. A fix arriving after [staleMs] of silence is always taken, so one bad
 * accepted fix can never lock out the real ones for long.
 */
class FixFilter(private val maxSpeedMps: Double = 70.0, private val staleMs: Long = 30_000) {
    private var last: Fix? = null

    fun accept(f: Fix): Boolean {
        val prev = last
        if (prev == null || f.timeMs - prev.timeMs > staleMs) {
            last = f
            return true
        }
        if (f.accuracyM > 100f && f.accuracyM > 3 * prev.accuracyM) return false
        val seconds = (f.timeMs - prev.timeMs).coerceAtLeast(1) / 1000.0
        val moved = Geo.distanceM(prev.lat, prev.lon, f.lat, f.lon) - prev.accuracyM - f.accuracyM
        if (moved > maxSpeedMps * seconds) return false
        last = f
        return true
    }
}

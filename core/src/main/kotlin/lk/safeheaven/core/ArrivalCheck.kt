package lk.safeheaven.core

/**
 * Manual "I've arrived": only accepted when a recent, accurate GPS fix puts her near the destination.
 * 150 m, like the automatic arrival, because geocoded addresses and dropped pins are often off by a building or two.
 */
object ArrivalCheck {
    const val RADIUS_M = 150.0
    const val MAX_ACCURACY_M = 100f
    const val MAX_AGE_MS = 60_000L

    sealed interface Result {
        data class Arrived(val distanceM: Double) : Result
        data class TooFar(val distanceM: Double) : Result
        data class Inaccurate(val accuracyM: Float) : Result
        data object NoFix : Result
    }

    fun verify(fix: Fix?, nowMs: Long, destination: LatLng): Result {
        if (fix == null || nowMs - fix.timeMs > MAX_AGE_MS) return Result.NoFix
        if (fix.accuracyM > MAX_ACCURACY_M) return Result.Inaccurate(fix.accuracyM)
        val d = Geo.distanceM(fix.lat, fix.lon, destination.lat, destination.lon)
        return if (d <= RADIUS_M) Result.Arrived(d) else Result.TooFar(d)
    }
}

package lk.safeheaven.core

import kotlin.math.cos
import kotlin.math.sqrt

/** One turn from the routing service: where it is and what to do there (OSRM type/modifier, road name). */
data class Maneuver(val at: LatLng, val type: String, val modifier: String, val road: String)

/**
 * Where she is along the planned route. [segment] is the route segment she was snapped to,
 * [next] the first turn still ahead and [toNextM] the road distance to it.
 */
data class RouteProgress(
    val remainingM: Double,
    val totalM: Double,
    val segment: Int,
    val offRouteM: Double,
    val next: Maneuver?,
    val toNextM: Double?,
) {
    val doneFraction: Double get() = if (totalM <= 0) 1.0 else (1 - remainingM / totalM).coerceIn(0.0, 1.0)
}

/** Live navigation along a planned route: snap the fix to the route, measure what is left, find the next turn. */
object Navigator {
    private const val AHEAD_M = 8.0 // a turn this close behind her counts as done

    fun progress(route: List<LatLng>, here: LatLng, maneuvers: List<Maneuver> = emptyList()): RouteProgress {
        if (route.size < 2) {
            val d = route.firstOrNull()?.let { Geo.distanceM(here, it) } ?: 0.0
            return RouteProgress(d, d, 0, 0.0, null, null)
        }
        val cum = DoubleArray(route.size)
        for (i in 1 until route.size) cum[i] = cum[i - 1] + Geo.distanceM(route[i - 1], route[i])
        val total = cum.last()
        val me = snap(route, cum, here)
        val next = maneuvers.asSequence()
            .filter { it.type != "depart" }
            .map { it to snap(route, cum, it.at).along }
            .firstOrNull { (_, along) -> along > me.along + AHEAD_M }
        return RouteProgress(
            remainingM = (total - me.along).coerceAtLeast(0.0),
            totalM = total,
            segment = me.segment,
            offRouteM = me.offM,
            next = next?.first,
            toNextM = next?.let { it.second - me.along },
        )
    }

    /** Seconds still to drive at the plan's average speed (OSRM duration over distance). */
    fun etaSeconds(p: RouteProgress, plannedSeconds: Long): Long =
        if (p.totalM <= 0) 0 else (p.remainingM / p.totalM * plannedSeconds).toLong()

    private class Snap(val segment: Int, val along: Double, val offM: Double)

    /** Closest point on the route, in a flat local frame (fine at city scale). */
    private fun snap(route: List<LatLng>, cum: DoubleArray, p: LatLng): Snap {
        val kx = 111_320.0 * cos(Math.toRadians(p.lat))
        val ky = 110_540.0
        var best = Snap(0, 0.0, Double.MAX_VALUE)
        for (i in 0 until route.size - 1) {
            val ax = (route[i].lon - p.lon) * kx; val ay = (route[i].lat - p.lat) * ky
            val bx = (route[i + 1].lon - p.lon) * kx; val by = (route[i + 1].lat - p.lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val cx = ax + t * dx; val cy = ay + t * dy
            val off = sqrt(cx * cx + cy * cy)
            if (off < best.offM) best = Snap(i, cum[i] + t * (cum[i + 1] - cum[i]), off)
        }
        return best
    }
}

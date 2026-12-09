package lk.safeheaven.core

/**
 * Steadies her position while she stands still: GPS wanders a few metres between fixes even when she does
 * not move. While the fixes of the last [windowMs] agree within their own error margins and she is not
 * moving, the position is their accuracy-weighted mean (sharper fixes count more). Any movement resets it,
 * so a moving position is never dragged behind. The reported accuracy is the best single fix's, never better.
 */
class FixSmoother(private val windowMs: Long = 20_000, private val stillMps: Float = 1.5f) {
    private val recent = ArrayDeque<Fix>()

    fun smooth(f: Fix): Fix {
        while (recent.isNotEmpty() && f.timeMs - recent.first().timeMs > windowMs) recent.removeFirst()
        val still = f.speedMps < stillMps &&
            recent.all { Geo.distanceM(it.lat, it.lon, f.lat, f.lon) <= it.accuracyM + f.accuracyM }
        if (!still) recent.clear()
        recent.addLast(f)
        if (recent.size == 1) return f
        var w = 0.0; var lat = 0.0; var lon = 0.0
        for (r in recent) {
            val a = r.accuracyM.coerceAtLeast(1f).toDouble()
            val k = 1.0 / (a * a)
            w += k; lat += k * r.lat; lon += k * r.lon
        }
        return f.copy(lat = lat / w, lon = lon / w, accuracyM = recent.minOf { it.accuracyM })
    }
}

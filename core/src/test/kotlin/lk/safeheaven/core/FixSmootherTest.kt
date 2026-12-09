package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FixSmootherTest {
    private val truth = LatLng(6.92760, 79.84510)
    private fun off(dLat: Double, dLon: Double) = LatLng(truth.lat + dLat, truth.lon + dLon)

    @Test
    fun `standing still, wandering fixes settle near the true spot`() {
        val s = FixSmoother()
        // ~6 m jitter around the true spot, 2 s apart.
        val wander = listOf(off(5e-5, 0.0), off(-5e-5, 2e-5), off(1e-5, -5e-5), off(-2e-5, 4e-5), off(3e-5, -3e-5))
        var last: Fix? = null
        wander.forEachIndexed { i, p -> last = s.smooth(Fix(p.lat, p.lon, i * 2_000L, 6f, 0.2f)) }
        val rawErr = Geo.distanceM(off(3e-5, -3e-5), truth)
        val smoothErr = Geo.distanceM(LatLng(last!!.lat, last!!.lon), truth)
        assertTrue(smoothErr < rawErr / 2, "smoothed $smoothErr m vs raw $rawErr m")
        assertEquals(6f, last!!.accuracyM)
    }

    @Test
    fun `sharper fixes count more`() {
        val s = FixSmoother()
        s.smooth(Fix(truth.lat, truth.lon, 0, 3f, 0f))
        val out = s.smooth(Fix(truth.lat + 1e-4, truth.lon, 2_000, 15f, 0f)) // ~11 m off but vague
        assertTrue(Geo.distanceM(LatLng(out.lat, out.lon), truth) < 1.0)
        assertEquals(3f, out.accuracyM)
    }

    @Test
    fun `moving positions are never averaged`() {
        val s = FixSmoother()
        s.smooth(Fix(truth.lat, truth.lon, 0, 5f, 0f))
        val moved = Fix(truth.lat + 9e-4, truth.lon, 5_000, 5f, 20f) // 100 m on, driving
        assertEquals(moved, s.smooth(moved))
    }

    @Test
    fun `old fixes drop out of the window`() {
        val s = FixSmoother(windowMs = 20_000)
        s.smooth(Fix(truth.lat + 5e-5, truth.lon, 0, 6f, 0f))
        val later = Fix(truth.lat, truth.lon, 30_000, 6f, 0f)
        assertEquals(later, s.smooth(later))
    }
}

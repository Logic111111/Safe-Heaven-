package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigatorTest {
    // An L-shaped route in Colombo: ~1.1 km north, then ~1.1 km east.
    private val a = LatLng(6.900, 79.850)
    private val b = LatLng(6.910, 79.850)
    private val c = LatLng(6.910, 79.860)
    private val route = listOf(a, b, c)
    private val turn = Maneuver(b, "turn", "right", "Galle Road")
    private val arrive = Maneuver(c, "arrive", "", "")
    private val total = Geo.distanceM(a, b) + Geo.distanceM(b, c)

    @Test
    fun `at the start everything is left and the turn is next`() {
        val p = Navigator.progress(route, a, listOf(Maneuver(a, "depart", "", ""), turn, arrive))
        assertEquals(total, p.remainingM, 1.0)
        assertEquals(turn, p.next)
        assertEquals(Geo.distanceM(a, b), p.toNextM!!, 1.0)
        assertEquals(0.0, p.doneFraction, 0.001)
    }

    @Test
    fun `halfway up the first leg`() {
        val mid = LatLng(6.905, 79.850)
        val p = Navigator.progress(route, mid, listOf(turn, arrive))
        assertEquals(total - Geo.distanceM(a, mid), p.remainingM, 2.0)
        assertEquals(0, p.segment)
        assertEquals(Geo.distanceM(mid, b), p.toNextM!!, 2.0)
    }

    @Test
    fun `after the turn the arrival is next`() {
        val p = Navigator.progress(route, LatLng(6.910, 79.855), listOf(turn, arrive))
        assertEquals(arrive, p.next)
        assertEquals(1, p.segment)
        assertTrue(p.doneFraction > 0.7)
    }

    @Test
    fun `a fix beside the road snaps to it and reports how far off it is`() {
        val beside = LatLng(6.905, 79.8505) // ~55 m east of the first leg
        val p = Navigator.progress(route, beside, emptyList())
        assertEquals(total - Geo.distanceM(a, LatLng(6.905, 79.850)), p.remainingM, 3.0)
        assertEquals(55.0, p.offRouteM, 5.0)
        assertNull(p.next)
    }

    @Test
    fun `eta scales the planned duration by what is left`() {
        val p = Navigator.progress(route, b, emptyList())
        assertEquals(300, Navigator.etaSeconds(p, 600).toInt(), 5)
    }

    @Test
    fun `no route falls back to the straight line`() {
        val p = Navigator.progress(listOf(c), a)
        assertEquals(Geo.distanceM(a, c), p.remainingM, 0.5)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue(kotlin.math.abs(expected - actual) <= tolerance, "expected $expected ± $tolerance, was $actual")
}

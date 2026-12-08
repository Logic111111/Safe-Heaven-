package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FixFilterTest {
    private fun fix(lat: Double, lon: Double, t: Long, acc: Float = 8f) = Fix(lat, lon, t, acc)

    @Test
    fun `normal driving fixes are all kept`() {
        val f = FixFilter()
        // ~80 m every 5 s is 16 m/s, a city drive.
        assertTrue(f.accept(fix(6.9000, 79.8500, 0)))
        assertTrue(f.accept(fix(6.9007, 79.8500, 5_000)))
        assertTrue(f.accept(fix(6.9014, 79.8500, 10_000)))
    }

    @Test
    fun `a jump of 2 km in 5 s is dropped`() {
        val f = FixFilter()
        assertTrue(f.accept(fix(6.9000, 79.8500, 0)))
        assertFalse(f.accept(fix(6.9180, 79.8500, 5_000)))
        assertTrue(f.accept(fix(6.9004, 79.8500, 10_000)), "the real position afterwards is still kept")
    }

    @Test
    fun `a vague cell-tower fix after a sharp GPS fix is dropped`() {
        val f = FixFilter()
        assertTrue(f.accept(fix(6.9000, 79.8500, 0, acc = 6f)))
        assertFalse(f.accept(fix(6.9010, 79.8510, 5_000, acc = 900f)))
    }

    @Test
    fun `a vague fix is kept when nothing better came before`() {
        val f = FixFilter()
        assertTrue(f.accept(fix(6.9000, 79.8500, 0, acc = 900f)))
        assertTrue(f.accept(fix(6.9050, 79.8500, 5_000, acc = 600f)), "error margins explain the move")
    }

    @Test
    fun `after a long silence any fix is taken`() {
        val f = FixFilter()
        assertTrue(f.accept(fix(6.9000, 79.8500, 0)))
        assertTrue(f.accept(fix(7.2906, 80.6337, 60_000)), "phone was off, then woke up in Kandy")
    }
}

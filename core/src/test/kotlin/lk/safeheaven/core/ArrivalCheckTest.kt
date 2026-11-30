package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ArrivalCheckTest {
    private val dest = LatLng(6.9271, 79.8612)
    private val now = 1_000_000L

    @Test fun `near the destination is arrived`() {
        val r = ArrivalCheck.verify(Fix(6.9275, 79.8612, now - 5_000, 10f), now, dest) // ~45 m
        assertIs<ArrivalCheck.Result.Arrived>(r)
        assertTrue(r.distanceM < 60)
    }

    @Test fun `far away is refused with the distance`() {
        val r = ArrivalCheck.verify(Fix(6.9371, 79.8612, now, 10f), now, dest) // ~1.1 km
        assertIs<ArrivalCheck.Result.TooFar>(r)
        assertEquals(1112.0, r.distanceM, 5.0)
    }

    @Test fun `no position is refused`() {
        assertEquals(ArrivalCheck.Result.NoFix, ArrivalCheck.verify(null, now, dest))
    }

    @Test fun `a stale position is refused`() {
        assertEquals(ArrivalCheck.Result.NoFix, ArrivalCheck.verify(Fix(6.9271, 79.8612, now - 61_000, 5f), now, dest))
    }

    @Test fun `an inaccurate position is refused even when it looks close`() {
        val r = ArrivalCheck.verify(Fix(6.9271, 79.8612, now, 150f), now, dest)
        assertEquals(ArrivalCheck.Result.Inaccurate(150f), r)
    }
}

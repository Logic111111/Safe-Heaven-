package lk.safeheaven.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PressPatternTest {
    @Test fun `three presses inside window fire`() {
        val p = PressPattern()
        assertFalse(p.onPress(0))
        assertFalse(p.onPress(900))
        assertTrue(p.onPress(1800))
    }

    @Test fun `two presses do not fire`() {
        val p = PressPattern()
        assertFalse(p.onPress(0))
        assertFalse(p.onPress(400))
    }

    @Test fun `spread presses do not fire`() {
        val p = PressPattern()
        assertEquals(listOf(false, false, false), listOf(0L, 2000L, 4000L).map(p::onPress))
    }

    @Test fun `needs fresh presses after firing`() {
        val p = PressPattern()
        p.onPress(0); p.onPress(500)
        assertTrue(p.onPress(1000))
        assertFalse(p.onPress(1200))
        assertFalse(p.onPress(1400))
        assertTrue(p.onPress(1600))
    }
}

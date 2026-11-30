package lk.safeheaven.core

/**
 * Power-button SOS: every screen on/off toggle is one press. Fires once when [presses] toggles land
 * inside [windowMs], then needs a fresh set, so normal screen use never triggers it.
 */
class PressPattern(private val presses: Int = 3, private val windowMs: Long = 3_000) {
    private val times = ArrayDeque<Long>()

    fun onPress(tMs: Long): Boolean {
        times.addLast(tMs)
        while (tMs - times.first() > windowMs) times.removeFirst()
        if (times.size < presses) return false
        times.clear()
        return true
    }
}

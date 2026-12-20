package app.foyer.tv.system

import app.foyer.protocol.model.KeyBinding

/**
 * Turns key down/up of a bound key into single, double or long press.
 * Single waits [doubleMs] only if the key also has a double press. Timer and launch are injected (tests).
 */
class KeyGesture(
    private val schedule: (delayMs: Long, action: () -> Unit) -> Unit,
    private val cancel: () -> Unit,
    private val launch: (packageName: String) -> Unit,
    private val doubleMs: Long = DOUBLE_MS,
    private val longMs: Long = LONG_MS,
) {
    private var key = -1
    private var binding: KeyBinding? = null
    private var taps = 0

    fun onDown(b: KeyBinding, repeatCount: Int) {
        if (repeatCount > 0) return
        if (key != b.keyCode) flush()
        cancel()
        key = b.keyCode
        binding = b
        val long = b.long
        if (long != null) schedule(longMs) { reset(); launch(long) }
    }

    fun onUp(b: KeyBinding) {
        if (key != b.keyCode) return // long press already fired
        cancel()
        taps++
        if (b.double != null && taps == 1) {
            schedule(doubleMs) { val s = b.single; reset(); if (s != null) launch(s) }
        } else {
            val target = if (taps >= 2) b.double else b.single
            reset()
            if (target != null) launch(target)
        }
    }

    /** Another bound key came in while one tap was waiting for its double: the waiting tap counts as single. */
    private fun flush() {
        val pending = binding?.single?.takeIf { key != -1 && taps == 1 }
        cancel()
        reset()
        if (pending != null) launch(pending)
    }

    private fun reset() {
        key = -1
        binding = null
        taps = 0
    }

    companion object {
        const val DOUBLE_MS = 300L
        const val LONG_MS = 600L
    }
}

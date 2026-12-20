package app.foyer.protocol.client

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coalesces (dx, dy) deltas and emits their sum at most [ratePerSecond] times per second.
 * No movement is lost, only merged. [emit] runs in [scope].
 */
internal class DeltaThrottle(
    private val scope: CoroutineScope,
    ratePerSecond: Int,
    private val emit: suspend (Float, Float) -> Unit,
) {
    private val intervalNs = 1_000_000_000L / ratePerSecond.coerceAtLeast(1)
    private val lock = Any()
    private var dx = 0f
    private var dy = 0f
    private var scheduled = false
    private var lastEmitNs = 0L

    fun add(deltaX: Float, deltaY: Float) {
        if (!deltaX.isFinite() || !deltaY.isFinite()) return
        synchronized(lock) {
            dx += deltaX
            dy += deltaY
            if (scheduled) return
            scheduled = true
        }
        scope.launch {
            val waitNs = synchronized(lock) { lastEmitNs + intervalNs - System.nanoTime() }
            if (waitNs > 0) delay((waitNs + 999_999) / 1_000_000)
            val x: Float
            val y: Float
            synchronized(lock) {
                x = dx
                y = dy
                dx = 0f
                dy = 0f
                scheduled = false
                lastEmitNs = System.nanoTime()
            }
            if (x != 0f || y != 0f) runCatching { emit(x, y) }
        }
    }
}

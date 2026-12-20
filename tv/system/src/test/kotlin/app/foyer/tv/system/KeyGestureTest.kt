package app.foyer.tv.system

import app.foyer.protocol.model.KeyBinding
import kotlin.test.Test
import kotlin.test.assertEquals

class KeyGestureTest {
    private var pending: (() -> Unit)? = null
    private val launched = mutableListOf<String>()
    private val g = KeyGesture({ _, a -> pending = a }, { pending = null }, { launched += it })
    private fun timeout() { val p = pending; pending = null; p?.invoke() }

    private val both = KeyBinding(199, single = "stremio", double = "youtube")
    private val singleOnly = KeyBinding(200, single = "arte")
    private val withLong = KeyBinding(201, single = "a", long = "b")

    @Test fun singleOnlyFiresAtOnce() {
        g.onDown(singleOnly, 0); g.onUp(singleOnly)
        assertEquals(listOf("arte"), launched)
    }

    @Test fun singleWithDoubleWaits() {
        g.onDown(both, 0); g.onUp(both)
        assertEquals(emptyList(), launched)
        timeout()
        assertEquals(listOf("stremio"), launched)
    }

    @Test fun doubleTap() {
        g.onDown(both, 0); g.onUp(both); g.onDown(both, 0); g.onUp(both)
        assertEquals(listOf("youtube"), launched)
    }

    @Test fun longPressFiresOnceAndUpIsIgnored() {
        g.onDown(withLong, 0); g.onDown(withLong, 1); timeout(); g.onUp(withLong)
        assertEquals(listOf("b"), launched)
    }

    @Test fun shortPressOnLongKeyIsSingle() {
        g.onDown(withLong, 0); g.onUp(withLong)
        assertEquals(listOf("a"), launched)
    }

    @Test fun otherKeyFlushesWaitingTap() {
        g.onDown(both, 0); g.onUp(both); g.onDown(singleOnly, 0); g.onUp(singleOnly)
        assertEquals(listOf("stremio", "arte"), launched)
    }
}

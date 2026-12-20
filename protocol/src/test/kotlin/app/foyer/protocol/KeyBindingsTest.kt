package app.foyer.protocol

import app.foyer.protocol.model.KeyBindings
import app.foyer.protocol.model.KeyPress
import app.foyer.protocol.model.LauncherConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyBindingsTest {
    private val button12 = 199

    @Test fun setSingleAndDouble() {
        var c = KeyBindings.set(LauncherConfig(), button12, KeyPress.SINGLE, "com.stremio.one")
        c = KeyBindings.set(c, button12, KeyPress.DOUBLE, "com.google.android.youtube.tv")
        val b = KeyBindings.find(c, button12)!!
        assertEquals("com.stremio.one", b.single)
        assertEquals("com.google.android.youtube.tv", b.double)
        assertEquals(1, c.keyBindings.size)
    }

    @Test fun clearingLastPressDropsBinding() {
        val c = KeyBindings.set(LauncherConfig(), button12, KeyPress.LONG, "a.b")
        assertNull(KeyBindings.find(KeyBindings.set(c, button12, KeyPress.LONG, null), button12))
    }

    @Test fun reservedKeysAreRefused() {
        val c = LauncherConfig()
        assertEquals(c, KeyBindings.set(c, 23, KeyPress.SINGLE, "a.b"))
        assertEquals(c, KeyBindings.set(c, 4, KeyPress.SINGLE, "a.b"))
    }

    @Test fun oldConfigWithoutFieldParses() {
        val json = """{"revision":3}"""
        assertEquals(emptyList(), EnvelopeCodec.json.decodeFromString(LauncherConfig.serializer(), json).keyBindings)
    }
}

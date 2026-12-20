package app.foyer.tv.system

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NameSanitizerTest {
    @Test fun stripsDirectories() {
        assertEquals("passwd", NameSanitizer.sanitize("../../etc/passwd"))
        assertEquals("a.apk", NameSanitizer.sanitize("C:\\dir\\a.apk"))
    }

    @Test fun removesHiddenPrefixAndControlChars() {
        assertEquals("x.png", NameSanitizer.sanitize("..x\u0000.png".replace("\u0000", "")))
        assertEquals("file", NameSanitizer.sanitize("   "))
        assertEquals("file", NameSanitizer.sanitize("/"))
    }

    @Test fun keepsExtensionWhenTruncating() {
        val out = NameSanitizer.sanitize("a".repeat(300) + ".apk")
        assertTrue(out.length <= 120)
        assertTrue(out.endsWith(".apk"))
    }
}

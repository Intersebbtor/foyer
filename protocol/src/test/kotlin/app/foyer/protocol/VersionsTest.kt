package app.foyer.protocol

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VersionsTest {
    @Test fun compares() {
        assertTrue(Versions.isNewer("1.1.0", "1.0.0"))
        assertTrue(Versions.isNewer("1.10.0", "1.9.3"))
        assertTrue(Versions.isNewer("1.0.0", ""))
        assertFalse(Versions.isNewer("1.0.0", "1.0.0"))
        assertFalse(Versions.isNewer("1.0", "1.0.0"))
        assertFalse(Versions.isNewer("0.9.0", "1.0.0"))
        assertFalse(Versions.isNewer("x", "1.0.0"))
    }
}

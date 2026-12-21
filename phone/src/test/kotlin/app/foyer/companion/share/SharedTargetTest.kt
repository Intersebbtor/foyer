package app.foyer.companion.share

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedTargetTest {
    @Test fun webLinks() {
        assertEquals(SharedTarget.Web("https://youtu.be/aqz-KE-bpKQ?si=abc"), SharedTarget.of("https://youtu.be/aqz-KE-bpKQ?si=abc"))
        assertEquals(
            SharedTarget.Web("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x"),
            SharedTarget.of("Hör dir das an: https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x."),
        )
    }

    @Test fun titlesStillGoToStremio() {
        assertEquals(SharedTarget.Stremio("https://www.imdb.com/title/tt0111161"), SharedTarget.of("https://www.imdb.com/title/tt0111161/?ref_=x"))
    }

    @Test fun rejects() {
        assertNull(SharedTarget.of("nur Text"))
        assertNull(SharedTarget.of(null))
        assertNull(SharedTarget.of("intent://x#Intent;end"))
        assertNull(SharedTarget.of("https://a.de/" + "x".repeat(3000)))
    }
}

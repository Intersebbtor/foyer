package app.foyer.companion.stremio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StremioShareParserTest {
    @Test fun extracts() {
        assertEquals("tt0111161", StremioShareParser.extractTarget("Den Film kennst du: tt0111161"))
        assertEquals("https://www.imdb.com/title/tt0111161", StremioShareParser.extractTarget("https://m.imdb.com/title/tt0111161/?ref_=x".replace("m.", "www.")))
        assertEquals("stremio:///detail/movie/tt0111161", StremioShareParser.extractTarget("stremio:///detail/movie/tt0111161"))
        assertEquals("https://web.stremio.com/#/detail/series/tt0903747/tt0903747:1:2",
            StremioShareParser.extractTarget("https://web.stremio.com/#/detail/series/tt0903747/tt0903747:1:2"))
    }
    @Test fun rejects() {
        assertNull(StremioShareParser.extractTarget("nur Text"))
        assertNull(StremioShareParser.extractTarget(null))
    }
}

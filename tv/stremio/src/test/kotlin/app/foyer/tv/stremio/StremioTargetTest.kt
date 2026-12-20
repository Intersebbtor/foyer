package app.foyer.tv.stremio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StremioTargetTest {
    private fun link(s: String, hint: String? = null) = StremioTargetParser.parse(s)?.toDeepLink(hint)

    @Test fun stremioLinkIsNormalized() {
        assertEquals("stremio:///detail/series/tt0903747/tt0903747:1:2", link("stremio://detail/series/tt0903747/tt0903747:1:2"))
        assertEquals("stremio:///detail/movie/tt0111161", link("stremio:///detail/movie/tt0111161"))
    }

    @Test fun webLink() {
        val t = StremioTargetParser.parse("https://web.stremio.com/#/detail/series/tt0903747/tt0903747%3A1%3A2")!!
        assertEquals("series", t.type); assertEquals("tt0903747", t.id); assertEquals("tt0903747:1:2", t.videoId)
        assertEquals("stremio:///detail/series/tt0903747/tt0903747%3A1%3A2", t.toDeepLink())
    }

    @Test fun imdbUrlAndIdUseHintOrSearch() {
        assertEquals("stremio:///search?search=tt0111161", link("https://www.imdb.com/title/tt0111161/?ref_=x"))
        assertEquals("stremio:///detail/movie/tt0111161", link("tt0111161", "movie"))
        assertEquals("stremio:///search?search=tt0111161", link("Schau mal: tt0111161 !"))
    }

    @Test fun rejectsGarbage() {
        assertNull(StremioTargetParser.parse("hello world"))
        assertNull(StremioTargetParser.parse(""))
        assertNull(StremioTargetParser.parse("https://example.com/tt123"))
        assertNull(StremioTargetParser.parse("xtt0111161x"))
    }
}

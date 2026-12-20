package app.foyer.tv.stremio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class StremioApiTest {
    private class Fake(val response: String) : StremioHttp {
        var lastMethod = ""; var lastBody = ""
        override fun post(method: String, body: String): String { lastMethod = method; lastBody = body; return response }
    }

    @Test fun loginOk() {
        val f = Fake("""{"result":{"authKey":"abc123","user":{"_id":"u1","email":"a@b.de","extra":1}}}""")
        val r = StremioApi(f).login("a@b.de", "pw")
        assertEquals("abc123", r.authKey); assertEquals("a@b.de", r.email)
        assertEquals("login", f.lastMethod)
        assertTrue("\"type\":\"Login\"" in f.lastBody && "\"facebook\":false" in f.lastBody)
    }

    @Test fun loginWrongPasswordIsGerman() {
        val f = Fake("""{"error":{"message":"Wrong passphrase","code":2}}""")
        val e = assertFailsWith<StremioException> { StremioApi(f).login("a@b.de", "secret-pw") }
        assertEquals("E-Mail oder Passwort falsch.", e.message)
        assertTrue("secret-pw" !in e.message!!)
    }

    @Test fun garbageResponse() {
        assertFailsWith<StremioException> { StremioApi(Fake("<html>")).libraryItems("k") }
        assertFailsWith<StremioException> { StremioApi(Fake("""{"foo":1}""")).libraryItems("k") }
    }

    @Test fun networkErrorMapped() {
        val http = object : StremioHttp { override fun post(method: String, body: String): String = throw java.io.IOException("x") }
        assertEquals(StremioApi.MSG_NETWORK, assertFailsWith<StremioException> { StremioApi(http).libraryItems("k") }.message)
    }

    private val sample = """{"result":[
      {"_id":"tt0903747","name":"Breaking Bad","type":"series","poster":"https://images.metahub.space/poster/small/tt0903747/img","posterShape":"poster",
       "removed":false,"temp":false,"_ctime":"2023-01-01T10:00:00.000Z","_mtime":"2024-05-01T10:00:00.000Z",
       "state":{"lastWatched":"2024-05-02T20:15:00.000Z","timeWatched":100,"timeOffset":1500000,"overallTimeWatched":5,"timesWatched":1,"flaggedWatched":0,"duration":3000000,"video_id":"tt0903747:1:2","watched":null,"noNotif":false},
       "behaviorHints":{"defaultVideoId":null,"newVideo":null}},
      {"_id":"tt0111161","name":"Die Verurteilten","type":"movie","poster":"","posterShape":"poster","removed":false,"temp":false,"_mtime":"2024-04-01T10:00:00.000Z",
       "state":{"lastWatched":"2024-04-01T10:00:00.000Z","timeOffset":0,"duration":8000000,"video_id":"tt0111161"}},
      {"_id":"tt0068646","name":"Der Pate","type":"movie","poster":"https://x/p.jpg","removed":true,"temp":false,"_mtime":"2024-03-01T10:00:00.000Z",
       "state":{"lastWatched":"2024-03-01T10:00:00.000Z","timeOffset":100,"duration":200}},
      {"_id":"tt0133093","name":"Matrix","type":"movie","removed":false,"temp":false,"_mtime":"2024-06-01T10:00:00.000Z",
       "state":{"lastWatched":null,"timeOffset":1000000,"duration":4000000,"video_id":"tt0133093"}},
      {"broken":true}, 42
    ]}"""

    @Test fun libraryParsesTolerantly() {
        val items = StremioApi(Fake(sample)).libraryItems("k")
        assertEquals(4, items.size)
        val bb = items[0]
        assertEquals("tt0903747:1:2", bb.videoId); assertEquals(1_500_000, bb.timeOffsetMs)
        assertEquals(java.time.Instant.parse("2024-05-02T20:15:00Z").toEpochMilli(), bb.lastWatchedMs)
        assertEquals(java.time.Instant.parse("2024-06-01T10:00:00Z").toEpochMilli(), items[3].lastWatchedMs) // falls back to mtime
    }

    @Test fun continueWatchingMapping() {
        val items = StremioMapping.accountItems(StremioApi(Fake(sample)).libraryItems("k"))
        assertEquals(listOf("Matrix", "Breaking Bad"), items.map { it.title }) // movie w/o progress and removed one dropped
        val bb = items[1]
        assertEquals("Staffel 1, Folge 2", bb.subtitle)
        assertEquals(0.5f, bb.progress)
        assertEquals("stremio:///detail/series/tt0903747/tt0903747%3A1%3A2", bb.intentUri)
        assertEquals("https://images.metahub.space/background/medium/tt0903747/img", bb.backdropUri)
        assertEquals(2f / 3f, bb.aspectRatio)
    }
}

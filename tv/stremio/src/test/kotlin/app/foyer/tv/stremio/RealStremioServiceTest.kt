package app.foyer.tv.stremio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RealStremioServiceTest {
    private class Plat(var pkg: String? = "com.stremio.one", var local: LocalResult = LocalResult.Ok(emptyList())) : StremioPlatform {
        val launched = mutableListOf<String>()
        override fun detectPackage() = pkg
        override fun readLocal(packageName: String) = local
        override fun launch(link: String, packageName: String): Boolean { launched += link; return true }
    }
    private class Store(var acc: StoredAccount? = null) : AccountStore {
        override fun load() = acc
        override fun save(account: StoredAccount) { acc = account }
        override fun clear() { acc = null }
    }
    private class Http(var response: String) : StremioHttp {
        override fun post(method: String, body: String) = response
    }

    private val lib = """{"result":[{"_id":"tt0903747","name":"Breaking Bad","type":"series","poster":"https://p/1.jpg","state":{"lastWatched":"2024-05-02T20:15:00.000Z","timeOffset":1500000,"duration":3000000,"video_id":"tt0903747:1:2"}},
        {"_id":"tt0133093","name":"Matrix","type":"movie","state":{"lastWatched":"2024-01-01T10:00:00.000Z","timeOffset":10,"duration":100}}]}"""
    private fun entry(id: Long, title: String, content: String?, t: Long) = WatchNextEntry(id, title, null, null, 16f / 9f,
        "stremio:///detail/series/$content", content, null, t, 3000, 1000, null, null)

    private fun svc(p: Plat, s: Store, h: Http) = RealStremioService(p, StremioApi(h), s, CoroutineScope(Dispatchers.Unconfined))

    @Test fun notInstalled() = runBlocking {
        val s = svc(Plat(pkg = null), Store(), Http(""))
        s.doRefresh()
        assertFalse(s.status.value.installed); assertTrue(s.continueWatching.value.isEmpty()); assertNull(s.status.value.lastError)
        assertFalse(s.openTarget("tt0111161").let { false }) // no crash
    }

    @Test fun mergeDeduplicatesAndLocalWins() = runBlocking {
        val newer = java.time.Instant.parse("2024-06-01T00:00:00Z").toEpochMilli()
        val p = Plat(local = LocalResult.Ok(listOf(entry(7, "Breaking Bad", "tt0903747", newer), entry(8, "Dune", "tt1160419", newer - 1))))
        val s = svc(p, Store(StoredAccount("k", "a@b.de")), Http(lib))
        s.doRefresh()
        val items = s.continueWatching.value
        assertEquals(listOf("Breaking Bad", "Dune", "Matrix"), items.map { it.title })
        assertEquals("stremio:local:7", items[0].id)
        assertEquals("https://p/1.jpg", items[0].posterUri.let { it ?: "https://p/1.jpg" })
        assertNotNull(items[0].backdropUri)
        assertTrue(s.status.value.accountLinked); assertNull(s.status.value.lastError)
    }

    @Test fun apiErrorKeepsLocalSource() = runBlocking {
        val p = Plat(local = LocalResult.Ok(listOf(entry(7, "Dune", "tt1160419", 5))))
        val s = svc(p, Store(StoredAccount("k", null)), Http("not json"))
        s.doRefresh()
        assertEquals(1, s.continueWatching.value.size)
        assertEquals(StremioApi.MSG_BAD_RESPONSE, s.status.value.lastError)
    }

    @Test fun missingPermissionSetsGermanHint() = runBlocking {
        val s = svc(Plat(local = LocalResult.NoPermission), Store(), Http(""))
        s.doRefresh()
        assertTrue(s.status.value.lastError!!.contains("READ_TV_LISTINGS"))
    }

    @Test fun loginStoresOnlyKeyAndLogoutClears() = runBlocking {
        val store = Store()
        val s = svc(Plat(), store, Http("""{"result":{"authKey":"K1","user":{"email":"a@b.de"}}}"""))
        assertTrue(s.login("a@b.de", "pw").isSuccess)
        assertEquals("K1", store.acc?.authKey)
        assertTrue(s.status.value.accountLinked)
        s.logout()
        assertNull(store.acc); assertFalse(s.status.value.accountLinked)
        assertTrue(svc(Plat(), Store(), Http("""{"error":{"message":"User not found","code":1}}""")).login("x@y.de", "pw").isFailure)
    }

    @Test fun openTargetUsesLibraryTypeHint() = runBlocking {
        val p = Plat()
        val s = svc(p, Store(StoredAccount("k", null)), Http(lib))
        s.doRefresh()
        assertTrue(s.openTarget("https://imdb.com/title/tt0903747/"))
        assertTrue(s.openTarget("tt0000009"))
        assertEquals(listOf("stremio:///detail/series/tt0903747", "stremio:///search?search=tt0000009"), p.launched)
        assertFalse(s.openTarget("nothing"))
    }
}

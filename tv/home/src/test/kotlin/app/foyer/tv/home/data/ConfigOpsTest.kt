package app.foyer.tv.home.data

import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.RowConfig
import app.foyer.tv.core.AppFeeds
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowKind
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigOpsTest {
    private fun app(pkg: String, label: String = pkg) = AppInfo(pkg, label, isTvApp = true, isSystem = false, hidden = false, hasBanner = true)

    @Test
    fun favoritesAddRemove() {
        var c = ConfigOps.addFavorite(LauncherConfig(), "a")
        c = ConfigOps.addFavorite(c, "b")
        c = ConfigOps.addFavorite(c, "a")
        assertEquals(listOf("a", "b"), c.rows.first { it.kind == RowKind.FAVORITES }.packages)
        c = ConfigOps.removeFavorite(c, "a")
        assertFalse(ConfigOps.isFavorite(c, "a"))
    }

    @Test
    fun appLivesInOneCategory() {
        var (c, first) = ConfigOps.createCategory(LauncherConfig())
        val pair = ConfigOps.createCategory(c)
        c = pair.first
        val second = pair.second
        c = ConfigOps.moveToCategory(c, "x", first)
        c = ConfigOps.moveToCategory(c, "x", second)
        assertEquals(second, ConfigOps.categoryOf(c, "x")?.id)
        assertEquals(listOf("Kategorie 1", "Kategorie 2"), c.rows.filter { it.kind == RowKind.CATEGORY }.map { it.title })
        // Categories go right in front of "all apps".
        val allIndex = c.rows.indexOfFirst { it.kind == RowKind.ALL_APPS }
        assertEquals(RowKind.CATEGORY, c.rows[allIndex - 1].kind)
    }

    @Test
    fun moveInRowSkipsInvisiblePackages() {
        var c = LauncherConfig()
        listOf("a", "gone", "b").forEach { c = ConfigOps.addFavorite(c, it) }
        c = ConfigOps.moveInRow(c, "favorites", "a", 1, shown = setOf("a", "b"))
        assertEquals(listOf("gone", "b", "a"), c.rows.first { it.id == "favorites" }.packages)
        c = ConfigOps.moveInRow(c, "favorites", "a", 1, shown = setOf("a", "b"))
        assertEquals(listOf("gone", "b", "a"), c.rows.first { it.id == "favorites" }.packages)
    }

    @Test
    fun rowsHideAndOrder() {
        var c = ConfigOps.moveRow(LauncherConfig(), "all", -1)
        assertEquals("all", c.rows.first().id)
        c = ConfigOps.setRowVisible(c, "all", false)
        assertFalse(c.rows.first().visible)
        c = ConfigOps.deleteRow(c, "all")
        assertEquals(3, c.rows.size, "built-in rows cannot be deleted")
    }

    @Test
    fun homeRowsPlaceAppsOnce() {
        var c = ConfigOps.addFavorite(LauncherConfig(), "fav")
        c = ConfigOps.setHidden(c, "hidden", true)
        val apps = listOf(app("fav"), app("hidden"), app("b", "Beta"), app("a", "alpha"))
        val content = listOf(
            ContentRow("watch_next", "", "Weiterschauen", listOf(ContentItem("1", "p", "T", null, null, 1.7f, null, null))),
            ContentRow("ch", "off", "Aus", listOf(ContentItem("2", "off", "T", null, null, 1.7f, null, null))),
        )
        c = ConfigOps.setContentShown(c, "off", false)
        val rows = buildHomeRows(c, apps, content, contentAvailable = true)
        assertEquals(listOf("favorites", "all", "content:watch_next"), rows.map { it.id })
        assertEquals(listOf("app:a", "app:b"), rows.first { it.id == "all" }.items.map { it.key })
        assertTrue(rows.first().reorderable)
        val noContent = buildHomeRows(c, apps, content, contentAvailable = false)
        assertEquals(listOf("favorites", "all"), noContent.map { it.id })
    }

    private fun item(id: String, pkg: String, link: String? = null) = ContentItem(id, pkg, "T", null, null, 0.7f, null, link)
    private fun ids(row: HomeRow) = row.items.map { (it as ContentEntry).item.id }

    /** Any app can get a row of its own, for any of its lists, and the titles then show only there. */
    @Test
    fun everyAppCanHaveItsOwnRow() {
        val published = listOf(
            ContentRow("ch:1", "video.a", "Continue Watching", listOf(item("a1", "video.a"))),
            ContentRow("ch:2", "video.a", "My list", listOf(item("a2", "video.a"))),
            ContentRow("ch:3", "music.b", "Music", listOf(item("b1", "music.b"))),
            ContentRow("wn:video.c", "video.c", "Weiterschauen", listOf(item("c1", "video.c"))),
        )
        val shared = listOf(ContentRow("watch_next", "", "Weiterschauen", listOf(item("c1", "video.c"), item("d1", "video.d")))) + published.take(3)
        val feeds = AppFeeds.of(published).map { AppFeed(it.packageName, it.key, it.packageName, it.title, it.items.size) }
        assertEquals(4, feeds.size)
        var c = ConfigOps.setContentShown(LauncherConfig(), "music.b", false) // off in the shared rows only
        c = feeds.filter { it.key != "My list" }.fold(c, ConfigOps::addFeedRow)
        val rows = buildHomeRows(c, emptyList(), shared, true, published).filter { it.kind == RowKind.CONTENT }
        assertEquals(listOf("a1"), ids(rows.first { it.id == AppFeed.rowId("video.a", AppFeed.CONTINUE) }))
        assertEquals(listOf("b1"), ids(rows.first { it.id == AppFeed.rowId("music.b", "Music") }))
        assertEquals(listOf("c1"), ids(rows.first { it.id == AppFeed.rowId("video.c", AppFeed.CONTINUE) }))
        assertEquals(listOf("content:watch_next", "content:ch:2"), rows.map { it.id }.filter { it.startsWith("content:") })
        assertEquals(listOf("d1"), ids(rows.first { it.id == "content:watch_next" }))
        assertEquals(rows.size, rows.map { it.id }.toSet().size)

        val off = buildHomeRows(c.copy(contentRows = c.contentRows.copy(enabled = false)), emptyList(), shared, true, published)
        assertTrue(off.none { it.kind == RowKind.CONTENT })
        assertTrue(ConfigOps.deleteRow(c, AppFeed.rowId("music.b", "Music")).rows.none { it.id == AppFeed.rowId("music.b", "Music") })
    }

    @Test
    fun renamedSingleChannelIsStillFound() {
        val feeds = AppFeeds.of(listOf(ContentRow("ch:3", "music.b", "Musik", listOf(item("b1", "music.b")))))
        assertEquals("Musik", AppFeeds.find(feeds, "music.b", "Music")?.key)
        assertEquals(null, AppFeeds.find(feeds, "music.b", AppFeed.CONTINUE))
    }

    @Test
    fun oldStremioRowBecomesNormalFeedRow() {
        val s = "com.stremio.one"
        val old = LauncherConfig(rows = listOf(RowConfig("stremio", "Mein Stremio", RowKind.STREMIO)) + LauncherConfig.defaultRows())
        val c = old.migrated()
        assertEquals(c, c.migrated())
        assertEquals(LauncherConfig.defaultRows(), old.migrated(stremioInstalled = false).rows)
        assertEquals("Mein Stremio", c.rows.first().title)
        val published = listOf(
            ContentRow("s1", s, "Weiterschauen", listOf(item("a", s, "stremio:///detail/movie/tt1234567"))),
            ContentRow("s2", s, "Bibliothek - Filme", listOf(item("b", s))),
        )
        val local = buildHomeRows(c, emptyList(), published, true, own = mapOf(s to emptyList()))
        assertEquals(listOf("a"), ids(local.first()))
        assertTrue((local.first().items.first() as ContentEntry).item.backdropUri!!.contains("tt1234567"))
        assertFalse(local.any { it.id == "content:s1" }, "not shown twice")
        assertTrue(local.any { it.id == "content:s2" })
        // Titles from the linked account win, also without the permission to read other apps.
        assertEquals(listOf("x"), ids(buildHomeRows(c, emptyList(), published, true, own = mapOf(s to listOf(item("x", s)))).first()))
        assertEquals(listOf("x"), ids(buildHomeRows(c, emptyList(), published, false, own = mapOf(s to listOf(item("x", s)))).first()))
        // Without a row of its own the account list joins the shared rows, once.
        val shared = buildHomeRows(LauncherConfig(), emptyList(), published, true, own = mapOf(s to listOf(item("x", s))))
        assertEquals(listOf("content:own:$s", "content:s2"), shared.map { it.id }.filter { it.startsWith("content:") })
    }
}

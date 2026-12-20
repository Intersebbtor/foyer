package app.foyer.tv.home.data

import app.foyer.protocol.model.AppInfo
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
        var c = ConfigOps.moveRow(LauncherConfig(), "all", -2)
        assertEquals("all", c.rows.first().id)
        c = ConfigOps.setRowVisible(c, "all", false)
        assertFalse(c.rows.first().visible)
        c = ConfigOps.deleteRow(c, "all")
        assertEquals(4, c.rows.size, "only categories can be deleted")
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

    @Test
    fun stremioRowFallsBackToStremioChannel() {
        val c = LauncherConfig()
        val item = { id: String -> ContentItem(id, "com.stremio.one", "T", null, null, 0.7f, null, null) }
        val content = listOf(
            ContentRow("s1", "com.stremio.one", "Weiterschauen", listOf(item("a"))),
            ContentRow("s2", "com.stremio.one", "Bibliothek - Filme", listOf(item("b"))),
        )
        val rows = buildHomeRows(c, emptyList(), content, contentAvailable = true, stremioPackage = "com.stremio.one")
        val stremio = rows.first { it.kind == RowKind.STREMIO }
        assertEquals(listOf("a"), stremio.items.map { (it as ContentEntry).item.id })
        assertFalse(rows.any { it.id == "content:s1" }, "channel is not shown twice")
        assertTrue(rows.any { it.id == "content:s2" })

        // Watch Next or account items win; the channel stays a normal content row.
        val own = buildHomeRows(c, emptyList(), content, true, listOf(item("x")), "com.stremio.one")
        assertEquals(listOf("x"), own.first { it.kind == RowKind.STREMIO }.items.map { (it as ContentEntry).item.id })
        assertTrue(own.any { it.id == "content:s1" })
    }
}

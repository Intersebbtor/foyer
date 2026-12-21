package app.foyer.companion

import app.foyer.companion.config.ConfigEditor
import app.foyer.companion.config.commitEdit
import app.foyer.companion.data.PairingLink
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.LinkException
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigEditorTest {
    private fun app(pkg: String, label: String = pkg) = AppInfo(pkg, label, true, false, false, false)

    private val base = LauncherConfig(
        revision = 4,
        rows = listOf(
            RowConfig("favorites", "Favoriten", RowKind.FAVORITES, listOf("a", "b", "c")),
            RowConfig("content", "Weiterschauen", RowKind.CONTENT),
            RowConfig("cat-3", "Streaming", RowKind.CATEGORY, listOf("d", "e")),
            RowConfig("all", "Alle Apps", RowKind.ALL_APPS),
        ),
    )

    private fun pkgs(c: LauncherConfig, id: String) = c.rows.first { it.id == id }.packages

    @Test fun addCategoryGoesBeforeAllApps() {
        val c = ConfigEditor.addCategory(base, "  Spiele ")
        assertEquals(listOf("favorites", "content", "cat-3", "cat-4", "all"), c.rows.map { it.id })
        assertEquals("Spiele", c.rows[3].title)
        assertEquals(4, c.revision)
    }

    @Test fun addCategoryIgnoresBlankAndKeepsIdsUnique() {
        assertEquals(base, ConfigEditor.addCategory(base, "   "))
        val twice = ConfigEditor.addCategory(ConfigEditor.addCategory(base, "A"), "B")
        assertEquals(twice.rows.size, twice.rows.map { it.id }.toSet().size)
    }

    @Test fun renameTrimsAndLimitsLength() {
        val c = ConfigEditor.renameRow(base, "cat-3", "x".repeat(80))
        assertEquals(ConfigEditor.MAX_TITLE_LENGTH, c.rows.first { it.id == "cat-3" }.title.length)
        assertEquals(base, ConfigEditor.renameRow(base, "cat-3", " "))
    }

    @Test fun onlyCategoriesCanBeDeleted() {
        assertEquals(base, ConfigEditor.deleteRow(base, "favorites"))
        assertEquals(base, ConfigEditor.deleteRow(base, "all"))
        val c = ConfigEditor.deleteRow(base, "cat-3")
        assertTrue(c.rows.none { it.id == "cat-3" })
    }

    @Test fun moveRowClampsAtBounds() {
        assertEquals(listOf("cat-3", "favorites", "content", "all"), ConfigEditor.moveRow(base, "cat-3", -5).rows.map { it.id })
        assertEquals(listOf("favorites", "content", "all", "cat-3"), ConfigEditor.moveRow(base, "cat-3", 1).rows.map { it.id })
        assertEquals(base, ConfigEditor.moveRow(base, "favorites", -1))
        assertEquals(base, ConfigEditor.moveRow(base, "unknown", 1))
    }

    @Test fun moveAppWithinRow() {
        // Move "a" behind "c": index counts after removal, so 2.
        assertEquals(listOf("b", "c", "a"), pkgs(ConfigEditor.placeApp(base, "a", "favorites", 2), "favorites"))
        assertEquals(listOf("c", "a", "b"), pkgs(ConfigEditor.placeApp(base, "c", "favorites", 0), "favorites"))
    }

    @Test fun moveAppBetweenRowsRemovesFromOld() {
        val c = ConfigEditor.placeApp(base, "b", "cat-3", 1)
        assertEquals(listOf("a", "c"), pkgs(c, "favorites"))
        assertEquals(listOf("d", "b", "e"), pkgs(c, "cat-3"))
    }

    @Test fun indexIsClamped() {
        assertEquals(listOf("d", "e", "z"), pkgs(ConfigEditor.placeApp(base, "z", "cat-3", 99), "cat-3"))
        assertEquals(listOf("z", "d", "e"), pkgs(ConfigEditor.placeApp(base, "z", "cat-3", -4), "cat-3"))
    }

    @Test fun dropOnAllAppsRemovesFromEveryRow() {
        val c = ConfigEditor.placeApp(base, "a", "all", 0)
        assertTrue(c.rows.none { "a" in it.packages })
    }

    @Test fun dropOnContentRowIsIgnored() {
        assertEquals(base, ConfigEditor.placeApp(base, "a", "content", 0))
    }

    @Test fun hideRemovesFromRowsAndUnhideKeepsItOut() {
        val hidden = ConfigEditor.hideApp(base, "a")
        assertEquals(setOf("a"), hidden.hiddenPackages)
        assertTrue(hidden.rows.none { "a" in it.packages })
        val back = ConfigEditor.unhideApp(hidden, "a")
        assertTrue(back.hiddenPackages.isEmpty())
        assertTrue(back.rows.none { "a" in it.packages })
    }

    @Test fun placingHiddenAppUnhidesIt() {
        val c = ConfigEditor.placeApp(ConfigEditor.hideApp(base, "a"), "a", "cat-3", 0)
        assertTrue("a" !in c.hiddenPackages)
        assertEquals(listOf("a", "d", "e"), pkgs(c, "cat-3"))
    }

    @Test fun allAppsRowShowsOnlyUnplacedVisibleApps() {
        val apps = listOf(app("a"), app("x", "Zeta"), app("y", "alpha"), app("h"))
        val c = ConfigEditor.hideApp(base, "h")
        val all = ConfigEditor.appsOfRow(c, c.rows.first { it.kind == RowKind.ALL_APPS }, apps)
        assertEquals(listOf("y", "x"), all.map { it.packageName })
        assertEquals(listOf("h"), ConfigEditor.hiddenApps(c, apps).map { it.packageName })
    }

    @Test fun categoryRowSkipsUninstalledPackages() {
        val apps = listOf(app("d"))
        assertEquals(listOf("d"), ConfigEditor.appsOfRow(base, base.rows[2], apps).map { it.packageName })
    }

    @Test fun accentMustBeHex() {
        assertEquals("#112233", ConfigEditor.setAccent(base, "#112233").accentColor)
        assertEquals("#AABBCC", ConfigEditor.setAccent(base, "#aabbcc").accentColor)
        assertEquals(base.accentColor, ConfigEditor.setAccent(base, "red").accentColor)
    }

    @Test fun contentRowPerAppToggle() {
        val off = ConfigEditor.setContentRowForApp(base, "a", false)
        assertTrue(!ConfigEditor.isContentRowShown(off, "a"))
        val on = ConfigEditor.setContentRowForApp(off, "a", true)
        assertTrue(ConfigEditor.isContentRowShown(on, "a"))
        assertTrue(on.contentRows.perApp.isEmpty())
    }

    // ---- conflict handling ------------------------------------------------------------------

    @Test fun commitSucceedsWithoutConflict() = runBlocking {
        val r = commitEdit(base, { ConfigEditor.setClock(it, false) }, load = { error("no load") }, store = { it.copy(revision = it.revision + 1) })
        assertEquals(0, r.conflicts)
        assertEquals(5, r.config.revision)
        assertTrue(!r.config.showClock)
    }

    @Test fun conflictReloadsAndReappliesEdit() = runBlocking {
        // TV moved on: revision 9 and a new category added elsewhere.
        val tvNow = ConfigEditor.addCategory(base, "Neu").copy(revision = 9)
        var stored: LauncherConfig? = null
        val r = commitEdit(
            base,
            edit = { ConfigEditor.placeApp(it, "a", "cat-3", 0) },
            load = { tvNow },
            store = {
                if (it.revision != tvNow.revision) throw LinkException(ErrorCode.conflict, "stale")
                stored = it.copy(revision = it.revision + 1)
                stored!!
            },
        )
        assertEquals(1, r.conflicts)
        assertEquals(10, r.config.revision)
        assertNotNull(r.config.rows.firstOrNull { it.title == "Neu" }, "TV-side change must survive")
        assertEquals(listOf("a", "d", "e"), pkgs(r.config, "cat-3"))
        assertNull(pkgs(r.config, "favorites").firstOrNull { it == "a" })
    }

    @Test fun conflictGivesUpAfterLimit() {
        var loads = 0
        assertFailsWith<LinkException> {
            runBlocking {
                commitEdit(base, { it }, load = { loads++; base }, store = { throw LinkException(ErrorCode.conflict, "x") }, maxConflicts = 2)
            }
        }
        assertEquals(2, loads)
    }

    @Test fun otherErrorsAreNotRetried() {
        var stores = 0
        val e = assertFailsWith<LinkException> {
            runBlocking { commitEdit(base, { it }, load = { base }, store = { stores++; throw LinkException(ErrorCode.denied, "no") }) }
        }
        assertEquals(ErrorCode.denied, e.code)
        assertEquals(1, stores)
    }

    // ---- pairing link -----------------------------------------------------------------------

    @Test fun parsesPairingLink() {
        val p = PairingLink.parse("foyer://pair?v=1&n=Wohn%20zimmer&h=10.0.2.2&p=47555&fp=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8&s=AAECAwQFBgcICQoLDA0ODw")
        assertNotNull(p)
        assertEquals("Wohn zimmer", p.tvName)
        assertEquals("10.0.2.2", p.host)
        assertEquals(47555, p.port)
        assertEquals("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8", p.fingerprint)
        assertEquals("AAECAwQFBgcICQoLDA0ODw", p.secret)
    }

    @Test fun rejectsBrokenPairingLinks() {
        assertNull(PairingLink.parse("https://example.com"))
        assertNull(PairingLink.parse("foyer://pair?v=2&h=1.1.1.1&p=1&fp=a&s=b"))
        assertNull(PairingLink.parse("foyer://pair?v=1&h=1.1.1.1&p=99999&fp=a&s=b"))
        assertNull(PairingLink.parse("foyer://pair?v=1&h=1.1.1.1&p=1&fp=a"))
        assertNull(PairingLink.parse("foyer://pair"))
    }

    @Test
    fun feedRowsCanBeAddedOnceAndDeleted() {
        val feed = app.foyer.protocol.model.AppFeed("video.a", "My list", "Video A", "My list", 3)
        val c = ConfigEditor.addFeedRow(LauncherConfig(), feed)
        val row = c.rows.first { it.id == feed.rowId }
        assertEquals("Video A · My list", row.title)
        assertEquals("video.a" to "My list", app.foyer.protocol.model.AppFeed.parse(row.id))
        assertEquals(c, ConfigEditor.addFeedRow(c, feed))
        assertEquals(LauncherConfig(), ConfigEditor.deleteRow(c, feed.rowId))
    }
}

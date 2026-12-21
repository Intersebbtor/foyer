package app.foyer.tv.home.data

import app.foyer.protocol.tr

import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.isFeedRow
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import java.util.UUID

/** Pure edits on [LauncherConfig]. The store bumps the revision; these never touch it. */
object ConfigOps {

    fun isFavorite(c: LauncherConfig, pkg: String): Boolean =
        c.rows.any { it.kind == RowKind.FAVORITES && pkg in it.packages }

    fun addFavorite(c: LauncherConfig, pkg: String): LauncherConfig {
        val fav = c.rows.firstOrNull { it.kind == RowKind.FAVORITES }
        if (fav == null) {
            val row = RowConfig(id = "favorites", title = tr("Favoriten", "Favorites"), kind = RowKind.FAVORITES, packages = listOf(pkg))
            return c.copy(rows = listOf(row) + c.rows)
        }
        if (pkg in fav.packages) return c
        return c.mapRow(fav.id) { it.copy(packages = it.packages + pkg, visible = true) }
    }

    fun removeFavorite(c: LauncherConfig, pkg: String): LauncherConfig =
        c.copy(rows = c.rows.map { if (it.kind == RowKind.FAVORITES) it.copy(packages = it.packages - pkg) else it })

    fun categoryOf(c: LauncherConfig, pkg: String): RowConfig? =
        c.rows.firstOrNull { it.kind == RowKind.CATEGORY && pkg in it.packages }

    /** An app lives in at most one category. Favorites are independent of categories. */
    fun moveToCategory(c: LauncherConfig, pkg: String, rowId: String): LauncherConfig =
        c.copy(rows = c.rows.map { row ->
            when {
                row.kind != RowKind.CATEGORY -> row
                row.id == rowId -> if (pkg in row.packages) row else row.copy(packages = row.packages + pkg)
                else -> row.copy(packages = row.packages - pkg)
            }
        })

    fun removeFromRow(c: LauncherConfig, rowId: String, pkg: String): LauncherConfig =
        c.mapRow(rowId) { it.copy(packages = it.packages - pkg) }

    fun nextCategoryTitle(c: LauncherConfig): String {
        val titles = c.rows.map { it.title }.toSet()
        var n = 1
        while (tr("Kategorie $n", "Category $n") in titles) n++
        return tr("Kategorie $n", "Category $n")
    }

    /** Adds a category in front of "all apps". Returns the new config and the row id. */
    fun createCategory(c: LauncherConfig, title: String = nextCategoryTitle(c)): Pair<LauncherConfig, String> {
        val id = "cat-" + UUID.randomUUID().toString().take(8)
        val row = RowConfig(id = id, title = title, kind = RowKind.CATEGORY)
        val allIndex = c.rows.indexOfFirst { it.kind == RowKind.ALL_APPS }
        val rows = c.rows.toMutableList().apply { if (allIndex >= 0) add(allIndex, row) else add(row) }
        return c.copy(rows = rows) to id
    }

    /**
     * Moves [pkg] one step within the row, skipping packages that are not shown ([shown] = currently
     * visible packages of this row). Without the skip a swap with an uninstalled app would look like no-op.
     */
    fun moveInRow(c: LauncherConfig, rowId: String, pkg: String, delta: Int, shown: Set<String>): LauncherConfig =
        c.mapRow(rowId) { row ->
            val list = row.packages.toMutableList()
            val from = list.indexOf(pkg)
            if (from < 0 || delta == 0) return@mapRow row
            val step = if (delta > 0) 1 else -1
            var to = from + step
            while (to in list.indices && list[to] !in shown) to += step
            if (to !in list.indices) return@mapRow row
            list.removeAt(from)
            list.add(to, pkg)
            row.copy(packages = list)
        }

    fun setHidden(c: LauncherConfig, pkg: String, hidden: Boolean): LauncherConfig =
        c.copy(hiddenPackages = if (hidden) c.hiddenPackages + pkg else c.hiddenPackages - pkg)

    fun renameRow(c: LauncherConfig, rowId: String, title: String): LauncherConfig {
        val clean = title.trim().take(40)
        if (clean.isEmpty()) return c
        return c.mapRow(rowId) { it.copy(title = clean) }
    }

    /** Apps worth having as favorites out of the box, in this order (first match per entry). */
    val STARTER_FAVORITES = listOf(
        "com.stremio.one", "com.google.android.youtube.tv", "com.netflix.ninja", "com.amazon.amazonvideo.livingroom",
        "com.disney.disneyplus", "com.spotify.tv.android", "de.swr.avp.ard.tv", "com.zdf.android.mediathek",
        "com.plexapp.android", "org.jellyfin.androidtv", "org.xbmc.kodi",
    )

    /**
     * First-run layout (v2): favorites first, then "Alle Apps", content rows last.
     * Empty favorites get up to 6 known apps that are installed, else the first 6 apps.
     */
    fun applyStarterLayout(c: LauncherConfig, installed: List<String>): LauncherConfig {
        val order = listOf(RowKind.FAVORITES, RowKind.ALL_APPS)
        val front = order.flatMap { kind -> c.rows.filter { it.kind == kind } }
        val rows = front + c.rows.filter { it !in front }
        var out = c.copy(rows = rows)
        val fav = out.rows.firstOrNull { it.kind == RowKind.FAVORITES }
        if (fav == null || fav.packages.isEmpty()) {
            val known = STARTER_FAVORITES.filter { it in installed }
            val picks = (known + installed.filter { it !in known }).take(6)
            picks.forEach { out = addFavorite(out, it) }
        }
        return out
    }

    fun moveRow(c: LauncherConfig, rowId: String, delta: Int): LauncherConfig {
        val from = c.rows.indexOfFirst { it.id == rowId }
        val to = from + delta
        if (from < 0 || to !in c.rows.indices) return c
        val rows = c.rows.toMutableList()
        val row = rows.removeAt(from)
        rows.add(to, row)
        return c.copy(rows = rows)
    }

    /**
     * Moves a row past the next row that is actually on screen ([shown] config row ids), so every press
     * visibly changes the order. Hidden or empty rows in between are skipped over.
     */
    fun moveRowAmong(c: LauncherConfig, rowId: String, delta: Int, shown: Set<String>): LauncherConfig {
        val ids = c.rows.map { it.id }
        val from = ids.indexOf(rowId)
        if (from < 0 || delta == 0) return c
        var to = from + delta
        while (to in ids.indices && ids[to] !in shown) to += delta
        if (to !in ids.indices) return c
        val rows = c.rows.toMutableList()
        rows.add(to, rows.removeAt(from))
        return c.copy(rows = rows)
    }

    /** Puts the rows back into [order] (row ids); rows not in it keep their relative order at the end. */
    fun restoreRowOrder(c: LauncherConfig, order: List<String>): LauncherConfig {
        val pos = order.withIndex().associate { it.value to it.index }
        return c.copy(rows = c.rows.sortedBy { pos[it.id] ?: Int.MAX_VALUE })
    }

    fun setRowVisible(c: LauncherConfig, rowId: String, visible: Boolean): LauncherConfig =
        c.mapRow(rowId) { it.copy(visible = visible) }

    /** Gives one feed of one app its own row, in front of "all apps". Shows it again if it exists already. */
    fun addFeedRow(c: LauncherConfig, feed: AppFeed): LauncherConfig {
        if (c.rows.any { it.id == feed.rowId }) return setRowVisible(c, feed.rowId, true)
        val row = RowConfig(id = feed.rowId, title = feed.rowTitle.take(40), kind = RowKind.CONTENT)
        val allIndex = c.rows.indexOfFirst { it.kind == RowKind.ALL_APPS }
        return c.copy(rows = c.rows.toMutableList().apply { if (allIndex >= 0) add(allIndex, row) else add(row) })
    }

    /** Categories (their apps fall back to "all apps") and feed rows can be deleted. */
    fun deleteRow(c: LauncherConfig, rowId: String): LauncherConfig =
        c.copy(rows = c.rows.filterNot { it.id == rowId && (it.kind == RowKind.CATEGORY || it.isFeedRow) })

    fun setContentShown(c: LauncherConfig, pkg: String, shown: Boolean): LauncherConfig =
        c.copy(contentRows = c.contentRows.copy(perApp = c.contentRows.perApp + (pkg to shown)))

    private inline fun LauncherConfig.mapRow(rowId: String, f: (RowConfig) -> RowConfig): LauncherConfig =
        copy(rows = rows.map { if (it.id == rowId) f(it) else it })
}

package app.foyer.companion.config

import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.isFeedRow
import app.foyer.protocol.model.RedditSource
import app.foyer.protocol.model.WallpaperThemes
import app.foyer.protocol.model.WallpaperConfig
import app.foyer.protocol.model.WallpaperKind

/**
 * Pure editing functions for [LauncherConfig]. Every function returns a new config and never touches
 * the revision, so the result can be sent to the TV with the base revision unchanged.
 *
 * Model rule: an app lives in at most one FAVORITES/CATEGORY row. Apps in no row show in ALL_APPS
 * unless hidden. Moving an app removes it from its old row.
 */
object ConfigEditor {
    const val MAX_TITLE_LENGTH = 30

    val WALLPAPER_PRESETS = listOf("dusk", "ember", "ocean", "graphite")

    // ---- rows -------------------------------------------------------------------------------

    fun addCategory(config: LauncherConfig, title: String): LauncherConfig {
        val clean = cleanTitle(title) ?: return config
        val row = RowConfig(id = freshRowId(config), title = clean, kind = RowKind.CATEGORY)
        val allAppsIndex = config.rows.indexOfFirst { it.kind == RowKind.ALL_APPS }
        val at = if (allAppsIndex >= 0) allAppsIndex else config.rows.size
        return config.copy(rows = config.rows.toMutableList().apply { add(at, row) })
    }

    /** Gives one feed of one app its own row above "all apps". Shows it again if it exists already. */
    fun addFeedRow(config: LauncherConfig, feed: AppFeed): LauncherConfig {
        if (config.rows.any { it.id == feed.rowId }) return setRowVisible(config, feed.rowId, true)
        val row = RowConfig(id = feed.rowId, title = feed.rowTitle.take(40), kind = RowKind.CONTENT)
        val allAppsIndex = config.rows.indexOfFirst { it.kind == RowKind.ALL_APPS }
        val at = if (allAppsIndex >= 0) allAppsIndex else config.rows.size
        return config.copy(rows = config.rows.toMutableList().apply { add(at, row) })
    }

    fun renameRow(config: LauncherConfig, rowId: String, title: String): LauncherConfig {
        val clean = cleanTitle(title) ?: return config
        return mapRow(config, rowId) { it.copy(title = clean) }
    }

    /** User categories (their apps fall back to ALL_APPS) and feed rows can be deleted. */
    fun deleteRow(config: LauncherConfig, rowId: String): LauncherConfig {
        val row = config.rows.firstOrNull { it.id == rowId } ?: return config
        if (row.kind != RowKind.CATEGORY && !row.isFeedRow) return config
        return config.copy(rows = config.rows.filterNot { it.id == rowId })
    }

    /** Moves a row by [delta] positions (negative = up). Clamped to the list bounds. */
    fun moveRow(config: LauncherConfig, rowId: String, delta: Int): LauncherConfig {
        val from = config.rows.indexOfFirst { it.id == rowId }
        if (from < 0) return config
        return moveRowTo(config, from, from + delta)
    }

    fun moveRowTo(config: LauncherConfig, from: Int, to: Int): LauncherConfig {
        if (from !in config.rows.indices) return config
        val target = to.coerceIn(0, config.rows.lastIndex)
        if (target == from) return config
        val list = config.rows.toMutableList()
        list.add(target, list.removeAt(from))
        return config.copy(rows = list)
    }

    fun setRowVisible(config: LauncherConfig, rowId: String, visible: Boolean): LauncherConfig =
        mapRow(config, rowId) { it.copy(visible = visible) }

    // ---- apps -------------------------------------------------------------------------------

    /**
     * Puts [packageName] into [rowId] at [index] (counted in the row's list after the app was
     * removed from it). Dropping on ALL_APPS removes the app from every row. CONTENT rows ignore drops.
     * A hidden app becomes visible again.
     */
    fun placeApp(config: LauncherConfig, packageName: String, rowId: String, index: Int): LauncherConfig {
        val target = config.rows.firstOrNull { it.id == rowId } ?: return config
        if (target.kind != RowKind.FAVORITES && target.kind != RowKind.CATEGORY && target.kind != RowKind.ALL_APPS) return config
        val stripped = config.rows.map { it.copy(packages = it.packages - packageName) }
        val rows = if (target.kind == RowKind.ALL_APPS) {
            stripped
        } else {
            stripped.map { row ->
                if (row.id != rowId) row else {
                    val list = row.packages.toMutableList()
                    list.add(index.coerceIn(0, list.size), packageName)
                    row.copy(packages = list)
                }
            }
        }
        return config.copy(rows = rows, hiddenPackages = config.hiddenPackages - packageName)
    }

    fun hideApp(config: LauncherConfig, packageName: String): LauncherConfig = config.copy(
        rows = config.rows.map { it.copy(packages = it.packages - packageName) },
        hiddenPackages = config.hiddenPackages + packageName,
    )

    fun unhideApp(config: LauncherConfig, packageName: String): LauncherConfig =
        config.copy(hiddenPackages = config.hiddenPackages - packageName)

    // ---- looks ------------------------------------------------------------------------------

    fun setWallpaperPreset(config: LauncherConfig, preset: String): LauncherConfig = config.copy(
        wallpaper = config.wallpaper.copy(kind = WallpaperKind.GRADIENT, gradientPreset = preset),
    )

    /** Applies a background chosen in the picker draft; dim, blur and the image file stay as they are on the TV. */
    fun applyWallpaperChoice(config: LauncherConfig, draft: WallpaperConfig): LauncherConfig = config.copy(
        wallpaper = config.wallpaper.copy(
            kind = draft.kind,
            gradientPreset = draft.gradientPreset,
            themes = draft.themes,
            subreddit = draft.subreddit,
            redditClientId = draft.redditClientId,
            rotateMinutes = draft.rotateMinutes,
        ),
    )

    /** Switches the home background to rotating Wikimedia Commons photos; the gradient preset stays as offline fallback. */
    fun selectCommonsWallpaper(config: LauncherConfig): LauncherConfig =
        config.copy(wallpaper = config.wallpaper.copy(kind = WallpaperKind.COMMONS))

    /** Adds a theme (free text or suggestion). Unchanged if invalid, duplicate (any case) or the list is full. */
    fun addTheme(config: LauncherConfig, input: String): LauncherConfig {
        val theme = WallpaperThemes.normalize(input) ?: return config
        val list = config.wallpaper.themes
        if (list.size >= WallpaperThemes.MAX_COUNT || list.any { it.equals(theme, ignoreCase = true) }) return config
        return config.copy(wallpaper = config.wallpaper.copy(themes = list + theme))
    }

    fun removeTheme(config: LauncherConfig, theme: String): LauncherConfig =
        config.copy(wallpaper = config.wallpaper.copy(themes = config.wallpaper.themes - theme))

    /** Switches the home background to the Reddit photos; the gradient preset stays as offline fallback. */
    fun selectRedditWallpaper(config: LauncherConfig): LauncherConfig =
        config.copy(wallpaper = config.wallpaper.copy(kind = WallpaperKind.REDDIT))

    /** Sets the subreddit ("EarthPorn", "r/EarthPorn" or a link). Unchanged if invalid. */
    fun setSubreddit(config: LauncherConfig, input: String): LauncherConfig {
        val name = RedditSource.normalizeSubreddit(input) ?: return config
        return config.copy(wallpaper = config.wallpaper.copy(subreddit = name))
    }

    /** Sets the Reddit app id; blank clears it. Unchanged if invalid. */
    fun setRedditClientId(config: LauncherConfig, input: String): LauncherConfig {
        if (input.isBlank()) return config.copy(wallpaper = config.wallpaper.copy(redditClientId = ""))
        val id = RedditSource.normalizeClientId(input) ?: return config
        return config.copy(wallpaper = config.wallpaper.copy(redditClientId = id))
    }

    fun setRotateMinutes(config: LauncherConfig, minutes: Int): LauncherConfig =
        config.copy(wallpaper = config.wallpaper.copy(rotateMinutes = minutes.coerceAtLeast(5)))

    fun setAccent(config: LauncherConfig, hex: String): LauncherConfig {
        if (!HEX_COLOR.matches(hex)) return config
        return config.copy(accentColor = hex.uppercase())
    }

    fun setClock(config: LauncherConfig, show: Boolean): LauncherConfig = config.copy(showClock = show)

    fun setContentRowsEnabled(config: LauncherConfig, enabled: Boolean): LauncherConfig =
        config.copy(contentRows = config.contentRows.copy(enabled = enabled))

    fun setContentRowForApp(config: LauncherConfig, packageName: String, shown: Boolean): LauncherConfig =
        config.copy(
            contentRows = config.contentRows.copy(
                perApp = if (shown) config.contentRows.perApp - packageName
                else config.contentRows.perApp + (packageName to false),
            ),
        )

    // ---- derived views ----------------------------------------------------------------------

    /** Apps a row shows, in display order. Unknown (uninstalled) packages are skipped. */
    fun appsOfRow(config: LauncherConfig, row: RowConfig, apps: List<AppInfo>): List<AppInfo> {
        val byPackage = apps.associateBy { it.packageName }
        return when (row.kind) {
            RowKind.FAVORITES, RowKind.CATEGORY ->
                row.packages.mapNotNull { byPackage[it] }.filter { it.packageName !in config.hiddenPackages }
            RowKind.ALL_APPS -> {
                val placed = config.rows.flatMap { it.packages }.toSet()
                apps.filter { it.packageName !in config.hiddenPackages && it.packageName !in placed }
                    .sortedBy { it.label.lowercase() }
            }
            else -> emptyList() // CONTENT and any row kind added later (e.g. STREMIO) hold no placed apps
        }
    }

    fun hiddenApps(config: LauncherConfig, apps: List<AppInfo>): List<AppInfo> =
        apps.filter { it.packageName in config.hiddenPackages }.sortedBy { it.label.lowercase() }

    fun isContentRowShown(config: LauncherConfig, packageName: String): Boolean =
        config.contentRows.perApp[packageName] != false

    // ---- helpers ----------------------------------------------------------------------------

    private val HEX_COLOR = Regex("^#[0-9A-Fa-f]{6}$")

    private fun cleanTitle(title: String): String? =
        title.trim().take(MAX_TITLE_LENGTH).takeIf { it.isNotEmpty() }

    private fun mapRow(config: LauncherConfig, rowId: String, f: (RowConfig) -> RowConfig): LauncherConfig =
        config.copy(rows = config.rows.map { if (it.id == rowId) f(it) else it })

    private fun freshRowId(config: LauncherConfig): String {
        val used = config.rows.map { it.id }.toSet()
        var n = config.rows.size
        while ("cat-$n" in used) n++
        return "cat-$n"
    }
}

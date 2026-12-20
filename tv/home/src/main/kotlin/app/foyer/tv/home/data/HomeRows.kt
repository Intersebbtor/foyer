package app.foyer.tv.home.data

import androidx.compose.runtime.Immutable
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowKind
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow

@Immutable
sealed interface HomeItem {
    val key: String
}

@Immutable
data class AppEntry(val app: AppInfo) : HomeItem {
    override val key: String get() = "app:" + app.packageName
}

@Immutable
data class ContentEntry(val item: ContentItem) : HomeItem {
    override val key: String get() = "content:" + item.id
}

enum class TileStyle { LARGE, SMALL, POSTER }

@Immutable
data class HomeRow(
    /** Unique per screen. Equals the config row id, except for content rows ("content:<id>"). */
    val id: String,
    /** The config row this UI row comes from. */
    val configRowId: String,
    val kind: RowKind,
    val title: String,
    val style: TileStyle,
    val items: List<HomeItem>,
) {
    /** Favorites and categories keep a user-defined order, so they support move mode. */
    val reorderable: Boolean get() = kind == RowKind.FAVORITES || kind == RowKind.CATEGORY
}

/**
 * Turns the config, the installed apps and the content rows into the rows the home screen shows.
 * Empty rows are dropped, except favorites (the UI shows a hint there).
 */
fun buildHomeRows(
    config: LauncherConfig,
    apps: List<AppInfo>,
    contentRows: List<ContentRow>,
    contentAvailable: Boolean,
    stremioItems: List<ContentItem> = emptyList(),
    stremioPackage: String? = null,
): List<HomeRow> {
    val byPackage = apps.filterNot { it.hidden || it.packageName in config.hiddenPackages }
        .associateBy { it.packageName }
    val visibleRows = config.rows.filter { it.visible }
    val placed = visibleRows
        .filter { it.kind == RowKind.FAVORITES || it.kind == RowKind.CATEGORY }
        .flatMapTo(HashSet()) { it.packages }

    // Stremio on Android TV fills its own "Weiterschauen" channel, not the shared Watch Next list.
    // Without account or Watch Next items, the Stremio row shows that channel (and only there, no duplicate).
    val stremioRowShown = visibleRows.any { it.kind == RowKind.STREMIO }
    val stremioChannel = if (stremioRowShown && stremioItems.isEmpty() && contentAvailable) {
        stremioContinueChannel(contentRows, stremioPackage)
    } else null
    val stremioShown = stremioItems.ifEmpty { stremioChannel?.items.orEmpty().map(::withStremioBackdrop) }

    val result = ArrayList<HomeRow>()
    for (row in visibleRows) {
        when (row.kind) {
            RowKind.FAVORITES, RowKind.CATEGORY -> {
                val items = row.packages.mapNotNull { byPackage[it] }.distinct().map(::AppEntry)
                if (items.isNotEmpty() || row.kind == RowKind.FAVORITES) {
                    val style = if (row.kind == RowKind.FAVORITES) TileStyle.LARGE else TileStyle.SMALL
                    result += HomeRow(row.id, row.id, row.kind, row.title, style, items)
                }
            }
            RowKind.CONTENT -> {
                if (!config.contentRows.enabled || !contentAvailable) continue
                for (content in contentRows) {
                    if (config.contentRows.perApp[content.packageName] == false) continue
                    if (content.items.isEmpty() || content.id == stremioChannel?.id) continue
                    result += posterRow("content:" + content.id, row.id, RowKind.CONTENT, content.title, content.items)
                }
            }
            RowKind.STREMIO -> {
                if (stremioShown.isNotEmpty()) result += posterRow(row.id, row.id, RowKind.STREMIO, row.title, stremioShown)
            }
            RowKind.ALL_APPS -> {
                val items = byPackage.values.filter { it.packageName !in placed }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
                    .map(::AppEntry)
                if (items.isNotEmpty()) result += HomeRow(row.id, row.id, row.kind, row.title, TileStyle.SMALL, items)
            }
        }
    }
    return result
}

private val IMDB_ID = Regex("""tt\d{6,10}""")

/** Channel items carry no backdrop; Stremio's image CDN has one per IMDb id (same source as the account rows). */
fun withStremioBackdrop(item: ContentItem): ContentItem {
    if (item.backdropUri != null) return item
    val id = listOfNotNull(item.intentUri, item.id).firstNotNullOfOrNull { IMDB_ID.find(it)?.value } ?: return item
    return item.copy(backdropUri = "https://images.metahub.space/background/medium/$id/img")
}

private val CONTINUE_TITLE = Regex("weiterschau|fortsetz|continue", RegexOption.IGNORE_CASE)

/** Stremio's own "continue watching" channel among the content rows, null if Stremio has none. */
fun stremioContinueChannel(contentRows: List<ContentRow>, stremioPackage: String?): ContentRow? {
    if (stremioPackage == null) return null
    return contentRows.firstOrNull {
        it.packageName == stremioPackage && it.items.isNotEmpty() && CONTINUE_TITLE.containsMatchIn(it.title)
    }
}

/**
 * A row of content items (posters). Content rows use it; a future row of another content source
 * (e.g. a "continue watching" service) is one more `when` branch above calling this.
 */
fun posterRow(id: String, configRowId: String, kind: RowKind, title: String, items: List<ContentItem>) =
    HomeRow(id, configRowId, kind, title, TileStyle.POSTER, items.map(::ContentEntry))

/** Image the hero shows for a content item: the wide backdrop if the source has one. */
fun heroImageUri(item: ContentItem): String? = item.backdropUri ?: item.posterUri

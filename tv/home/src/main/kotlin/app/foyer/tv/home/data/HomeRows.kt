package app.foyer.tv.home.data

import androidx.compose.runtime.Immutable
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.isFeedRow
import app.foyer.tv.core.AppFeeds
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import app.foyer.tv.core.FeedContent
import app.foyer.tv.core.WATCH_NEXT_APP_PREFIX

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
    /** Everything the apps publish, see ContentRowsSource.feeds. */
    published: List<ContentRow> = contentRows,
    /** "Continue" titles per app from an optional integration, see [AppFeeds.of]. */
    own: Map<String, List<ContentItem>> = emptyMap(),
): List<HomeRow> {
    val byPackage = apps.filterNot { it.hidden || it.packageName in config.hiddenPackages }
        .associateBy { it.packageName }
    val visibleRows = config.rows.filter { it.visible }
    val placed = visibleRows
        .filter { it.kind == RowKind.FAVORITES || it.kind == RowKind.CATEGORY }
        .flatMapTo(HashSet()) { it.packages }

    val feeds = if (config.contentRows.enabled) AppFeeds.of(if (contentAvailable) published else emptyList(), own) else emptyList()
    // Rows of their own, also hidden ones: their titles never show up a second time in the shared rows.
    val feedOfRow = config.rows.filter { it.isFeedRow }.mapNotNull { row ->
        AppFeed.parse(row.id)?.let { (pkg, key) -> AppFeeds.find(feeds, pkg, key) }?.let { row.id to it }
    }.toMap()
    val taken = feedOfRow.values.flatMapTo(HashSet()) { it.sourceIds }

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
                if (row.isFeedRow) {
                    val feed = feedOfRow[row.id] ?: continue
                    result += posterRow(row.id, row.id, RowKind.CONTENT, row.title, feed.items.map { if (feed.packageName in own) withBackdrop(it) else it })
                } else {
                    result += sharedContentRows(row.id, config, contentRows.takeIf { contentAvailable }.orEmpty(), feeds, own, taken, byPackage)
                }
            }
            RowKind.STREMIO -> Unit // LauncherConfig.migrated() replaced it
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

/** The rows of all apps that have no row of their own. */
private fun sharedContentRows(
    rowId: String,
    config: LauncherConfig,
    contentRows: List<ContentRow>,
    feeds: List<FeedContent>,
    own: Map<String, List<ContentItem>>,
    taken: Set<String>,
    apps: Map<String, AppInfo>,
): List<HomeRow> {
    if (!config.contentRows.enabled) return emptyList()
    fun shown(pkg: String) = config.contentRows.perApp[pkg] != false
    val result = ArrayList<HomeRow>()
    val done = HashSet(taken)
    // Titles from an integration replace what the same app publishes as "continue watching".
    val hasOwnRow = config.rows.mapNotNullTo(HashSet()) { row -> AppFeed.parse(row.id)?.takeIf { it.second == AppFeed.CONTINUE }?.first }
    for (feed in feeds) {
        val pkg = feed.packageName
        if (feed.key != AppFeed.CONTINUE || own[pkg].isNullOrEmpty() || pkg in hasOwnRow || !shown(pkg)) continue
        done += feed.sourceIds
        val title = listOfNotNull(apps[pkg]?.label, feed.title).joinToString(" · ")
        result += posterRow("content:own:$pkg", rowId, RowKind.CONTENT, title, feed.items.map(::withBackdrop))
    }
    for (content in contentRows) {
        if (!shown(content.packageName) || content.id in done) continue
        val items = content.items.filterNot { content.packageName.isEmpty() && WATCH_NEXT_APP_PREFIX + it.packageName in done }
        if (items.isNotEmpty()) result += posterRow("content:" + content.id, rowId, RowKind.CONTENT, content.title, items)
    }
    return result
}

private val IMDB_ID = Regex("""tt\d{6,10}""")

/** For apps with an integration: channel items carry no wide image, metahub.space has one per IMDb title. */
fun withBackdrop(item: ContentItem): ContentItem {
    if (item.backdropUri != null) return item
    val id = listOfNotNull(item.intentUri, item.id).firstNotNullOfOrNull { IMDB_ID.find(it)?.value } ?: return item
    return item.copy(backdropUri = "https://images.metahub.space/background/medium/$id/img")
}

/**
 * A row of content items (posters). Content rows use it; a future row of another content source
 * (e.g. a "continue watching" service) is one more `when` branch above calling this.
 */
fun posterRow(id: String, configRowId: String, kind: RowKind, title: String, items: List<ContentItem>) =
    HomeRow(id, configRowId, kind, title, TileStyle.POSTER, items.map(::ContentEntry))

/** Image the hero shows for a content item: the wide backdrop if the source has one. */
fun heroImageUri(item: ContentItem): String? = item.backdropUri ?: item.posterUri

package app.foyer.tv.core

import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.tr

/** Row id prefix for the "watch next" titles of a single app, see [ContentRowsSource.feeds]. */
const val WATCH_NEXT_APP_PREFIX = "wn:"

/** An [AppFeed] with its titles. [sourceIds] = the [ContentRow] ids it is made of. */
data class FeedContent(
    val packageName: String,
    val key: String,
    val title: String,
    val items: List<ContentItem>,
    val sourceIds: Set<String>,
)

/** The feeds of all apps. Pure logic, the same for every app. */
object AppFeeds {
    private val CONTINUE_TITLE = Regex("weiterschau|weiterh[öo]r|fortsetz|continue|keep watching|resume", RegexOption.IGNORE_CASE)

    /** [published]: what the apps publish to Android TV. */
    fun of(published: List<ContentRow>): List<FeedContent> {
        val byApp = published.filter { it.packageName.isNotEmpty() && it.items.isNotEmpty() }.groupBy { it.packageName }
        return byApp.flatMap { (pkg, rows) ->
            val watchNext = rows.filter { it.id.startsWith(WATCH_NEXT_APP_PREFIX) }
            val channels = rows - watchNext.toSet()
            val continueChannel = channels.firstOrNull { CONTINUE_TITLE.containsMatchIn(it.title) }
            val items = continueChannel?.items.orEmpty()
                .ifEmpty { watchNext.flatMap { it.items } }
            val result = ArrayList<FeedContent>()
            if (items.isNotEmpty()) {
                val ids = (watchNext + listOfNotNull(continueChannel)).mapTo(HashSet()) { it.id }
                result += FeedContent(pkg, AppFeed.CONTINUE, tr("Weiterschauen", "Continue watching"), items, ids)
            }
            (channels - setOfNotNull(continueChannel)).distinctBy { it.title }
                .mapTo(result) { FeedContent(pkg, it.title, it.title, it.items, setOf(it.id)) }
            result
        }
    }

    /** The feed a row points to. If the app renamed its only channel, that channel is used. */
    fun find(feeds: List<FeedContent>, packageName: String, key: String): FeedContent? {
        val ofApp = feeds.filter { it.packageName == packageName }
        val wanted = AppFeed.rowId(packageName, key)
        return ofApp.firstOrNull { AppFeed.rowId(it.packageName, it.key) == wanted }
            ?: ofApp.filter { it.key != AppFeed.CONTINUE }.singleOrNull()?.takeIf { key != AppFeed.CONTINUE }
    }

    /** Current feeds of this TV, for settings and the phone. */
    fun current(graph: FoyerGraph = FoyerGraph, source: ContentRowsSource = graph.contentRows): List<AppFeed> {
        val labels = graph.appCatalog.apps.value.associate { it.packageName to it.label }
        return of(source.feeds.value)
            .map { AppFeed(it.packageName, it.key, labels[it.packageName] ?: it.packageName, it.title, it.items.size) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.appLabel })
    }
}

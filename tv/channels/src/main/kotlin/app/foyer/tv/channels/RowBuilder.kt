package app.foyer.tv.channels

import app.foyer.protocol.model.ContentRowsConfig
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import app.foyer.tv.core.WATCH_NEXT_APP_PREFIX

/** Pure logic (no Android types) so it can be unit tested. */

const val WATCH_NEXT_ROW_ID = "watch_next"
const val WATCH_NEXT_TITLE = "Weiterschauen"
const val MAX_ITEMS_PER_ROW = 20

/** TvContract.PreviewPrograms.ASPECT_RATIO_* values mapped to width/height. */
fun aspectRatioOf(constant: Int): Float = when (constant) {
    1 -> 3f / 2f
    2 -> 4f / 3f
    3 -> 1f
    4 -> 2f / 3f
    5 -> 1f / 1.441f // MOVIE_POSTER
    else -> 16f / 9f // ASPECT_RATIO_16_9 = 0, and the fallback for unknown or missing values
}

/** 0..1 or null if either value is missing or invalid. */
fun progressOf(positionMs: Long, durationMs: Long): Float? =
    if (positionMs <= 0 || durationMs <= 0) null else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** Applies the user's config: master switch and per-package switches. Rows without items are dropped. */
fun applyConfig(rows: List<ContentRow>, config: ContentRowsConfig): List<ContentRow> {
    if (!config.enabled) return emptyList()
    return rows.mapNotNull { row ->
        val items = row.items.filter { config.perApp[it.packageName] != false }
        if (items.isEmpty()) null else if (items.size == row.items.size) row else row.copy(items = items)
    }
}

/** Builds the combined Watch Next row. Items arrive sorted by last engagement, newest first. */
fun watchNextRow(items: List<ContentItem>): ContentRow? =
    if (items.isEmpty()) null
    else ContentRow(WATCH_NEXT_ROW_ID, WATCH_NEXT_ROW_PACKAGE, WATCH_NEXT_TITLE, items.take(MAX_ITEMS_PER_ROW))

/** The same titles, but one list per app. */
fun watchNextPerApp(items: List<ContentItem>): List<ContentRow> =
    items.filter { it.packageName.isNotEmpty() }.groupBy { it.packageName }
        .map { (pkg, own) -> ContentRow(WATCH_NEXT_APP_PREFIX + pkg, pkg, WATCH_NEXT_TITLE, own.take(MAX_ITEMS_PER_ROW)) }

/** Sentinel package for the combined Watch Next row (items keep their own packageName). */
const val WATCH_NEXT_ROW_PACKAGE = ""

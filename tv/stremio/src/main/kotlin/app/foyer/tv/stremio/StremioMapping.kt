package app.foyer.tv.stremio

import app.foyer.protocol.tr

import app.foyer.tv.core.ContentItem

/** A Watch Next entry of the Stremio app, read from the TV provider. */
data class WatchNextEntry(
    val rowId: Long,
    val title: String,
    val episodeTitle: String?,
    val posterUri: String?,
    /** Aspect ratio of the poster art, already converted to width/height. */
    val aspectRatio: Float,
    val intentUri: String?,
    val contentId: String?,
    val internalProviderId: String?,
    val lastEngagementMs: Long,
    val durationMs: Long,
    val positionMs: Long,
    val seasonNumber: String?,
    val episodeNumber: String?,
)

object StremioMapping {
    private val imdb = Regex("""tt\d{6,10}""")
    private const val METAHUB = "https://images.metahub.space/background/medium/"

    fun imdbIdIn(vararg texts: String?): String? =
        texts.firstNotNullOfOrNull { t -> t?.let { imdb.find(decodeComponent(it))?.value } }

    fun backdropFor(metaId: String?): String? {
        val id = metaId?.let { imdb.matchEntire(it.substringBefore(':'))?.value } ?: return null
        return "$METAHUB$id/img"
    }

    private fun normTitle(title: String) = title.lowercase().filter { it.isLetterOrDigit() }

    /** `tt0903747:1:2` -> "Staffel 1, Folge 2". */
    fun episodeLabel(videoId: String?): String? {
        val parts = videoId?.split(':') ?: return null
        if (parts.size < 3) return null
        val s = parts[parts.size - 2].toIntOrNull() ?: return null
        val e = parts.last().toIntOrNull() ?: return null
        return tr("Staffel $s, Folge $e", "Season $s, episode $e")
    }

    private fun aspect(shape: String?): Float = when (shape) {
        "landscape" -> 16f / 9f
        "square" -> 1f
        else -> 2f / 3f
    }

    /** Library entries with progress, newest first. Mirrors stremio-core's "continue watching" rule. */
    fun accountItems(items: List<LibraryItem>): List<ContentItem> =
        items.filter { (!it.removed || it.temp) && it.type != "other" && it.timeOffsetMs > 0 && it.name.isNotBlank() }
            .sortedByDescending { it.lastWatchedMs }
            .map { it.toContentItem() }

    fun deepLinkFor(item: LibraryItem): String {
        val video = if (item.timeOffsetMs > 0 && item.videoId != null) item.videoId else item.defaultVideoId
        return StremioTarget(item.type, item.id, video, null).toDeepLink()!!
    }

    private fun LibraryItem.toContentItem() = ContentItem(
        id = "$ID_ACCOUNT$id",
        packageName = "",
        title = name,
        subtitle = episodeLabel(videoId) ?: if (type == "movie") tr("Film", "Movie") else if (type == "series") tr("Serie", "Series") else null,
        posterUri = poster,
        aspectRatio = aspect(posterShape),
        progress = if (durationMs > 0) (timeOffsetMs.toFloat() / durationMs).coerceIn(0f, 1f) else null,
        intentUri = deepLinkFor(this),
        backdropUri = backdropFor(id),
    )

    fun localItem(e: WatchNextEntry, pkg: String): ContentItem {
        val season = e.seasonNumber?.takeIf { it.isNotBlank() }
        val episode = e.episodeNumber?.takeIf { it.isNotBlank() }
        val subtitle = when {
            season != null && episode != null -> tr("Staffel $season, Folge $episode", "Season $season, episode $episode")
            else -> e.episodeTitle?.takeIf { it.isNotBlank() }
        }
        val meta = imdbIdIn(e.contentId, e.internalProviderId, e.intentUri)
        return ContentItem(
            id = "$ID_LOCAL${e.rowId}",
            packageName = pkg,
            title = e.title,
            subtitle = subtitle,
            posterUri = e.posterUri,
            aspectRatio = e.aspectRatio,
            progress = if (e.durationMs > 0 && e.positionMs > 0) (e.positionMs.toFloat() / e.durationMs).coerceIn(0f, 1f) else null,
            intentUri = e.intentUri,
            backdropUri = backdropFor(meta),
        )
    }

    /**
     * Merges local Watch Next entries and account items. Local entries win (they start playback directly);
     * missing images are filled from the account item. Duplicates are matched by IMDb/meta id, then by title.
     * Result is sorted by last activity, newest first.
     */
    fun merge(
        local: List<WatchNextEntry>,
        account: List<LibraryItem>,
        pkg: String,
    ): List<ContentItem> {
        val accountEligible = account.filter {
            (!it.removed || it.temp) && it.type != "other" && it.timeOffsetMs > 0 && it.name.isNotBlank()
        }
        val byKey = HashMap<String, LibraryItem>()
        for (a in accountEligible) {
            byKey.putIfAbsent("id:${a.id.substringBefore(':')}", a)
            byKey.putIfAbsent("t:${normTitle(a.name)}", a)
        }
        val used = HashSet<LibraryItem>()
        val out = ArrayList<Pair<Long, ContentItem>>()
        for (l in local) {
            val meta = imdbIdIn(l.contentId, l.internalProviderId, l.intentUri)
            val match = (meta?.let { byKey["id:$it"] } ?: byKey["t:${normTitle(l.title)}"])
            var item = localItem(l, pkg)
            var time = l.lastEngagementMs
            if (match != null) {
                used += match
                val acc = match.toContentItem()
                item = item.copy(
                    posterUri = item.posterUri ?: acc.posterUri,
                    backdropUri = item.backdropUri ?: backdropFor(match.id),
                    intentUri = item.intentUri ?: acc.intentUri,
                    progress = item.progress ?: acc.progress,
                )
                time = maxOf(time, match.lastWatchedMs)
            }
            out += time to item
        }
        for (a in accountEligible) if (a !in used) out += a.lastWatchedMs to a.toContentItem().copy(packageName = pkg)
        // Two local entries for one title (e.g. several episodes): keep the newest only.
        val seen = HashSet<String>()
        return out.sortedByDescending { it.first }
            .map { it.second }
            .filter { seen.add(dedupKey(it)) }
    }

    private fun dedupKey(item: ContentItem): String =
        imdbIdIn(item.backdropUri, item.intentUri)?.let { "id:$it" } ?: "t:${normTitle(item.title)}"

    const val ID_LOCAL = "stremio:local:"
    const val ID_ACCOUNT = "stremio:account:"
}

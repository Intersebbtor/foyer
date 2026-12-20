package app.foyer.tv.stremio

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri

/** Outcome of reading the provider. */
sealed interface LocalResult {
    data class Ok(val entries: List<WatchNextEntry>) : LocalResult
    /** READ_TV_LISTINGS is not granted. */
    data object NoPermission : LocalResult
    data class Failed(val message: String) : LocalResult
}

/**
 * Reads Watch Next programs of one package from the Android TV provider.
 * The provider rejects any selection with `SecurityException: Selection not allowed`, so the query has no
 * selection or projection and the package filter runs here. Plain column strings keep this module free of
 * androidx.tvprovider.
 */
class WatchNextSource(private val resolver: ContentResolver) {

    fun read(packageName: String): LocalResult = try {
        val entries = ArrayList<WatchNextEntry>()
        resolver.query(WATCH_NEXT_URI, null, null, null, null)?.use { c ->
            val pkgCol = c.getColumnIndex("package_name")
            while (c.moveToNext()) {
                if (pkgCol >= 0 && c.getString(pkgCol) != packageName) continue
                entries += toEntry(c)
            }
        }
        LocalResult.Ok(entries)
    } catch (e: SecurityException) {
        // Selection errors cannot happen here; this means the permission is missing.
        LocalResult.NoPermission
    } catch (e: Exception) {
        LocalResult.Failed(e.javaClass.simpleName)
    }

    private fun toEntry(c: Cursor): WatchNextEntry {
        fun s(name: String): String? = c.getColumnIndex(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) null else c.getString(it) }
        fun l(name: String): Long = c.getColumnIndex(name).takeIf { it >= 0 }?.let { if (c.isNull(it)) 0L else c.getLong(it) } ?: 0L
        return WatchNextEntry(
            rowId = l("_id"),
            title = s("title").orEmpty(),
            episodeTitle = s("episode_title"),
            posterUri = s("poster_art_uri") ?: s("thumbnail_uri"),
            aspectRatio = aspectRatioOf(c.getColumnIndex("poster_art_aspect_ratio").takeIf { it >= 0 && !c.isNull(it) }?.let(c::getInt)),
            intentUri = s("intent_uri"),
            contentId = s("content_id"),
            internalProviderId = s("internal_provider_id"),
            lastEngagementMs = l("last_engagement_time_utc_millis"),
            durationMs = l("duration_millis"),
            positionMs = l("last_playback_position_millis"),
            seasonNumber = s("season_display_number"),
            episodeNumber = s("episode_display_number"),
        )
    }

    companion object {
        val WATCH_NEXT_URI: Uri = Uri.parse("content://android.media.tv/watch_next_program")

        /** TvContract.PreviewPrograms.ASPECT_RATIO_* constants -> width / height. */
        fun aspectRatioOf(constant: Int?): Float = when (constant) {
            0 -> 16f / 9f
            1 -> 3f / 2f
            2 -> 4f / 3f
            3 -> 1f
            4 -> 2f / 3f
            5 -> 1000f / 1441f
            else -> 16f / 9f
        }
    }
}

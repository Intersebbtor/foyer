package app.foyer.protocol.model

import kotlinx.serialization.Serializable

/** One list of titles an app offers for the home screen, e.g. "Continue watching" or "My list". */
@Serializable
data class AppFeed(
    val packageName: String,
    /** [CONTINUE] or the channel title the app published. */
    val key: String,
    val appLabel: String,
    val title: String,
    val count: Int,
) {
    val rowId: String get() = rowId(packageName, key)

    /** Suggested title for a row of its own. */
    val rowTitle: String get() = if (title.equals(appLabel, ignoreCase = true)) appLabel else "$appLabel · $title"

    companion object {
        /** The app's "continue watching" list, wherever the app publishes it. */
        const val CONTINUE = "@continue"
        private const val PREFIX = "feed:"
        private const val MAX_KEY = 80

        /**
         * A CONTENT row with this id shows exactly this feed. The reference lives in the id because every
         * client version sends row ids back unchanged, while older ones drop fields they do not know.
         */
        fun rowId(packageName: String, key: String): String = "$PREFIX$packageName/${key.take(MAX_KEY)}"

        /** Package and key of a feed row, null for every other row id. */
        fun parse(rowId: String): Pair<String, String>? {
            if (!rowId.startsWith(PREFIX)) return null
            val body = rowId.removePrefix(PREFIX)
            val pkg = body.substringBefore('/', "")
            val key = body.substringAfter('/', "")
            return if (pkg.isEmpty() || key.isEmpty()) null else pkg to key
        }
    }
}

/** True for a row that shows one feed of one app. */
val RowConfig.isFeedRow: Boolean get() = kind == RowKind.CONTENT && AppFeed.parse(id) != null

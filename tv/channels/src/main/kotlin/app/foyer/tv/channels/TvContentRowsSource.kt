package app.foyer.tv.channels

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.foyer.protocol.model.ContentRowsConfig
import app.foyer.tv.core.ContentAvailability
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import app.foyer.tv.core.ContentRowsSource
import app.foyer.tv.core.FoyerGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/**
 * Reads preview channels (type PREVIEW) and Watch Next of all apps from the TvProvider.
 * Needs android.permission.READ_TV_LISTINGS (runtime permission), see docs/spike-content-rows.md.
 */
class TvContentRowsSource(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) : ContentRowsSource {

    private val _availability = MutableStateFlow(ContentAvailability.UNKNOWN)
    override val availability: StateFlow<ContentAvailability> = _availability.asStateFlow()

    private val _rows = MutableStateFlow<List<ContentRow>>(emptyList())
    override val rows: StateFlow<List<ContentRow>> = _rows.asStateFlow()

    private val _feeds = MutableStateFlow<List<ContentRow>>(emptyList())
    override val feeds: StateFlow<List<ContentRow>> = _feeds.asStateFlow()

    /** All rows as published, before the user's config is applied. */
    private var allRows: List<ContentRow> = emptyList()
    private var allFeeds: List<ContentRow> = emptyList()
    private var config: ContentRowsConfig = ContentRowsConfig()

    private val handler = Handler(Looper.getMainLooper())
    private val debouncedRefresh = Runnable { refresh() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(debouncedRefresh)
            handler.postDelayed(debouncedRefresh, DEBOUNCE_MS)
        }
    }
    private var observing = false

    /** Registers observers and follows config changes. Call once after construction. */
    fun start() {
        scope.launch {
            yield() // let Application.onCreate finish so every module is installed
            launch { FoyerGraph.configStore.config.map { it.contentRows }.distinctUntilChanged().collect { onConfig(it) } }
            refresh()
        }
    }

    private fun onConfig(newConfig: ContentRowsConfig) {
        config = newConfig
        publish()
    }

    private fun publish() {
        _feeds.value = allFeeds
        _rows.value = applyConfig(allRows, config)
    }

    override fun refresh() {
        scope.launch {
            val granted = ContentRowsInfo.isGranted(context)
            val supported = context.packageManager.resolveContentProvider(TvContract.AUTHORITY, 0) != null
            when {
                !supported -> {
                    _availability.value = ContentAvailability.NOT_SUPPORTED
                    allRows = emptyList()
                    allFeeds = emptyList()
                }
                !granted -> {
                    _availability.value = ContentAvailability.NO_PERMISSION
                    allRows = emptyList()
                    allFeeds = emptyList()
                }
                else -> {
                    ensureObserving()
                    val loaded = try {
                        withContext(Dispatchers.IO) { load() }
                    } catch (e: SecurityException) {
                        Log.w(TAG, "provider denied access: ${e.message}")
                        null
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "query failed: $e")
                        Loaded(allRows, allFeeds) // keep the last good data
                    }
                    if (loaded == null) {
                        _availability.value = ContentAvailability.NO_PERMISSION
                        allRows = emptyList()
                        allFeeds = emptyList()
                    } else {
                        _availability.value = ContentAvailability.AVAILABLE
                        allRows = loaded.rows
                        allFeeds = loaded.feeds
                    }
                }
            }
            publish()
            Log.i(TAG, "availability=${_availability.value} rows=${allRows.size} shown=${_rows.value.size}: " +
                _rows.value.joinToString { "${it.packageName}/${it.title}(${it.items.size})" })
        }
    }

    private fun ensureObserving() {
        if (observing) return
        observing = true
        val cr = context.contentResolver
        cr.registerContentObserver(TvContract.Channels.CONTENT_URI, true, observer)
        cr.registerContentObserver(TvContract.PreviewPrograms.CONTENT_URI, true, observer)
        cr.registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, observer)
    }

    override fun open(item: ContentItem): Boolean {
        val pm = context.packageManager
        val intent = item.intentUri?.let { runCatching { Intent.parseUri(it, Intent.URI_INTENT_SCHEME) }.getOrNull() }
        // A program may only start its own publisher's components, never another app's.
        val target = intent?.component?.packageName ?: intent?.`package`
        if (intent != null && (target == null || target == item.packageName)) {
            intent.selector = null
            if (target == null) intent.`package` = item.packageName
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStart(intent)) return true
        }
        val launch = pm.getLeanbackLaunchIntentForPackage(item.packageName) ?: pm.getLaunchIntentForPackage(item.packageName)
        return launch != null && tryStart(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun tryStart(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "cannot start $intent", e)
        false
    }

    // ---- provider queries (IO thread) ----

    private class Loaded(val rows: List<ContentRow>, val feeds: List<ContentRow>)

    private fun load(): Loaded {
        val watchNext = loadWatchNext()
        val channels = loadChannelRows()
        return Loaded(
            rows = listOfNotNull(watchNextRow(watchNext)) + channels,
            feeds = channels + watchNextPerApp(watchNext),
        )
    }

    /**
     * The provider rejects any selection from callers without ACCESS_ALL_EPG_DATA ("Selection not allowed"),
     * so every query is unfiltered and filtering, grouping and sorting happen here.
     */
    private fun loadChannelRows(): List<ContentRow> {
        val channels = LinkedHashMap<Long, Channel>()
        query(
            TvContract.Channels.CONTENT_URI,
            arrayOf(
                TvContract.Channels._ID,
                TvContract.Channels.COLUMN_PACKAGE_NAME,
                TvContract.Channels.COLUMN_DISPLAY_NAME,
                TvContract.Channels.COLUMN_TYPE,
            ),
        ) { c ->
            if (c.getString(3) == TvContract.Channels.TYPE_PREVIEW) {
                channels[c.getLong(0)] = Channel(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "")
            }
        }

        val byChannel = HashMap<Long, MutableList<Pair<Int, ContentItem>>>()
        query(
            TvContract.PreviewPrograms.CONTENT_URI,
            PROGRAM_COLUMNS + TvContract.PreviewPrograms.COLUMN_CHANNEL_ID + TvContract.PreviewPrograms.COLUMN_WEIGHT,
        ) { c ->
            val channel = channels[c.getLong(COL_CHANNEL)] ?: return@query
            byChannel.getOrPut(channel.id) { ArrayList() } += c.getInt(COL_WEIGHT) to c.toItem(channel.packageName, "p")
        }

        return channels.values.mapNotNull { channel ->
            val items = byChannel[channel.id].orEmpty()
                .sortedByDescending { it.first } // stable: equal weights keep provider (insert) order
                .take(MAX_ITEMS_PER_ROW)
                .map { it.second }
            if (items.isEmpty()) null
            else ContentRow("ch:${channel.id}", channel.packageName, channel.displayName.ifBlank { channel.packageName }, items)
        }
    }

    private fun loadWatchNext(): List<ContentItem> {
        val items = ArrayList<Pair<Long, ContentItem>>()
        query(
            TvContract.WatchNextPrograms.CONTENT_URI,
            PROGRAM_COLUMNS + TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
        ) { c -> items += c.getLong(COL_ENGAGEMENT) to c.toItem(c.getString(COL_PACKAGE) ?: "", "w") }
        return items.sortedByDescending { it.first }.map { it.second }
    }

    private fun Cursor.toItem(packageName: String, idPrefix: String): ContentItem {
        val description = getString(COL_DESCRIPTION)?.takeIf { it.isNotBlank() }
        return ContentItem(
            id = "$idPrefix:${getLong(COL_ID)}",
            packageName = packageName,
            title = getString(COL_TITLE) ?: "",
            subtitle = description,
            posterUri = getString(COL_POSTER)?.takeIf { it.isNotBlank() },
            aspectRatio = aspectRatioOf(if (isNull(COL_ASPECT)) 0 else getInt(COL_ASPECT)),
            progress = progressOf(getLong(COL_POSITION), getLong(COL_DURATION)),
            intentUri = getString(COL_INTENT)?.takeIf { it.isNotBlank() },
        )
    }

    private inline fun query(uri: Uri, projection: Array<String>, row: (Cursor) -> Unit) {
        context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) row(c)
        }
    }

    private data class Channel(val id: Long, val packageName: String, val displayName: String)

    private companion object {
        const val TAG = "FoyerContent"
        const val DEBOUNCE_MS = 500L

        // Column indexes into PROGRAM_COLUMNS.
        const val COL_ID = 0
        const val COL_PACKAGE = 1
        const val COL_TITLE = 2
        const val COL_DESCRIPTION = 3
        const val COL_POSTER = 4
        const val COL_ASPECT = 5
        const val COL_POSITION = 6
        const val COL_DURATION = 7
        const val COL_INTENT = 8
        const val COL_CHANNEL = 9 // preview programs only
        const val COL_WEIGHT = 10 // preview programs only
        const val COL_ENGAGEMENT = 9 // watch next only

        val PROGRAM_COLUMNS = arrayOf(
            TvContract.PreviewPrograms._ID,
            TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME,
            TvContract.PreviewPrograms.COLUMN_TITLE,
            TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_INTENT_URI,
        )
    }
}

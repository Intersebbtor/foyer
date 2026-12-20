package app.foyer.tv.stremio

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foyer.tv.core.FoyerGraph

/**
 * Debug only. Actions (adb shell am broadcast -n app.foyer.tv/app.foyer.tv.stremio.StremioDebugReceiver -a <action>):
 *  ...FAKE_ON    insert a fake Watch Next entry under Foyer's own package and treat Foyer as "Stremio"
 *  ...FAKE_OFF   remove the override
 *  ...DUMP       refresh and log status + items
 */
class StremioDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val platform = StremioModule.platform ?: return
        val service = StremioModule.service ?: return
        when (intent.action) {
            "app.foyer.tv.stremio.FAKE_ON" -> {
                platform.packageOverride = context.packageName
                val v = ContentValues().apply {
                    put("type", 3) // TYPE_MOVIE
                    put("watch_next_type", 0)
                    put("last_engagement_time_utc_millis", System.currentTimeMillis())
                    put("title", "Debug Film")
                    put("internal_provider_id", "tt0111161")
                    put("content_id", "tt0111161")
                    put("poster_art_aspect_ratio", 0)
                    put("duration_millis", 7_200_000)
                    put("last_playback_position_millis", 1_800_000)
                    put("intent_uri", "stremio:///detail/movie/tt0111161")
                }
                try {
                    val uri = context.contentResolver.insert(WatchNextSource.WATCH_NEXT_URI, v)
                    Log.i(TAG, "inserted fake entry: $uri")
                } catch (e: Exception) {
                    Log.w(TAG, "insert failed: ${e.javaClass.simpleName}: ${e.message}")
                }
                service.refresh()
            }
            "app.foyer.tv.stremio.FAKE_OFF" -> {
                platform.packageOverride = null
                service.refresh()
            }
            "app.foyer.tv.stremio.DUMP" -> {
                service.refresh()
                Thread {
                    Thread.sleep(1500)
                    Log.i(TAG, "status=${FoyerGraph.stremio.status.value}")
                    FoyerGraph.stremio.continueWatching.value.forEach { Log.i(TAG, "item=$it") }
                }.start()
            }
        }
    }

    private companion object { const val TAG = "FoyerStremioDebug" }
}

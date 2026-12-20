package app.foyer.tv.channels

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foyer.tv.core.FoyerGraph

/** Debug-only hooks for emulator tests. DEBUG_REFRESH reloads; DEBUG_OPEN opens the first item of the row whose package matches extra "pkg". */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val source = FoyerGraph.contentRows
        when (intent.action) {
            "app.foyer.tv.channels.DEBUG_REFRESH" -> source.refresh()
            "app.foyer.tv.channels.DEBUG_OPEN" -> {
                val pkg = intent.getStringExtra("pkg") ?: "dev.foyer.testpub"
                val item = source.rows.value.flatMap { it.items }.firstOrNull { it.packageName == pkg }
                Log.i("FoyerContent", "DEBUG_OPEN pkg=$pkg item=${item?.title} intent=${item?.intentUri} -> ${item?.let(source::open)}")
            }
        }
    }
}

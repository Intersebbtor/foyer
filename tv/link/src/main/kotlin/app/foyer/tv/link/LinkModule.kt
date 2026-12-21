package app.foyer.tv.link

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import app.foyer.protocol.server.PairingState
import app.foyer.tv.core.FoyerGraph
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Registers this module's implementations in [FoyerGraph]. Called from FoyerApplication. */
object LinkModule {
    @Volatile
    internal var controller: LinkController? = null
        private set

    fun install(graph: FoyerGraph) {
        val context = graph.appContext
        val link = LinkController(context, graph)
        controller = link
        graph.link = link
        if (!startService(context)) {
            // Android 12+ forbids starting a foreground service from the background
            // (e.g. process start for a broadcast); retry when an activity comes up.
            (context as? Application)?.registerActivityLifecycleCallbacks(StartOnActivity)
        }
    }

    /** Starts the link service; false if the platform refused (background start restriction). */
    internal fun startService(context: Context): Boolean = try {
        ContextCompat.startForegroundService(context, Intent(context, LinkForegroundService::class.java))
        true
    } catch (e: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException extends IllegalStateException.
        Log.w(LinkController.TAG, "link service start deferred: ${e.javaClass.simpleName}")
        false
    }

    /**
     * Opens a pairing window that only the phone with [phoneFingerprint] can use and returns its
     * pairing link. Null if the link server does not come up in time. For the setup over adb.
     */
    suspend fun pairingLinkFor(phoneFingerprint: String): String? {
        val c = controller ?: return null
        startService(c.context)
        withTimeoutOrNull(SERVER_WAIT_MS) { c.serverInfo.filterNotNull().first() } ?: return null
        c.pairing.open(onlyPeer = phoneFingerprint)
        val open = c.pairing.state.value as? PairingState.Open ?: return null
        return c.pairingUri(open.secret, fallbackHost = "127.0.0.1")
    }

    private const val SERVER_WAIT_MS = 8_000L

    private object StartOnActivity : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            if (startService(activity.applicationContext)) {
                activity.application.unregisterActivityLifecycleCallbacks(this)
            }
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    }
}

package app.foyer.tv.stremio

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import app.foyer.tv.core.FoyerGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** Registers the Stremio integration in [FoyerGraph]. Called from FoyerApplication. */
object StremioModule {
    internal var platform: AndroidStremioPlatform? = null
    internal var service: RealStremioService? = null

    fun install(graph: FoyerGraph) {
        val ctx = graph.appContext
        val p = AndroidStremioPlatform(ctx)
        val dir = File(ctx.filesDir, "stremio").apply { mkdirs() }
        val s = RealStremioService(
            platform = p,
            api = StremioApi(HttpsStremioHttp()),
            store = KeystoreAccountStore(File(dir, "account.bin")),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
        platform = p
        service = s
        graph.stremio = s
        try {
            ctx.contentResolver.registerContentObserver(
                WatchNextSource.WATCH_NEXT_URI, true,
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) = s.refresh()
                },
            )
        } catch (_: Exception) {
        }
        s.start()
    }
}

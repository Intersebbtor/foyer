package app.foyer.tv.stremio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.StremioService
import java.io.File
import java.security.KeyStore

/** Registers the "Share to TV" target for Stremio in [FoyerGraph]. Called from FoyerApplication. */
object StremioModule {
    fun install(graph: FoyerGraph) {
        graph.stremio = StremioOpener(graph.appContext)
        Thread { forgetAccount(graph.appContext) }.start()
    }

    /** Foyer up to 1.2 could link a Stremio account. Nothing uses it any more, so the stored login goes. */
    private fun forgetAccount(context: Context) {
        val dir = File(context.filesDir, "stremio")
        if (!dir.exists()) return
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("foyer_stremio_auth") }
        dir.deleteRecursively()
    }
}

private class StremioOpener(private val context: Context) : StremioService {
    override fun openTarget(target: String): Boolean {
        val pkg = PACKAGES.firstOrNull { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess } ?: return false
        val link = StremioTargetParser.parse(target)?.toDeepLink() ?: return false
        return try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            Log.w("FoyerStremio", "launch failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private companion object {
        val PACKAGES = listOf("com.stremio.one", "com.stremio.tv", "com.stremio.app", "com.stremio", "com.stremio.beta")
    }
}

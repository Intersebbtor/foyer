package app.foyer.tv.stremio

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

class AndroidStremioPlatform(private val context: Context) : StremioPlatform {
    private val source = WatchNextSource(context.contentResolver)

    /** Debug builds can pretend another package is Stremio (see src/debug). */
    @Volatile var packageOverride: String? = null

    override fun detectPackage(): String? {
        val pm = context.packageManager
        packageOverride?.let { return it }
        for (p in KNOWN_PACKAGES) {
            try {
                pm.getPackageInfo(p, 0)
                return p
            } catch (_: Exception) {
            }
        }
        // Fallback: any LEANBACK launcher activity labelled "Stremio".
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        pm.queryIntentActivities(main, 0)
            .firstOrNull { it.loadLabel(pm).toString().contains("stremio", ignoreCase = true) }
            ?.let { return it.activityInfo.packageName }
        // Fallback: whoever handles stremio:// links.
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///"))
        return pm.resolveActivity(view, 0)?.activityInfo?.packageName?.takeIf { it != "android" && it != context.packageName }
    }

    override fun readLocal(packageName: String): LocalResult = source.read(packageName)

    override fun launch(link: String, packageName: String): Boolean = try {
        val intent = if (link.startsWith("intent:")) Intent.parseUri(link, Intent.URI_INTENT_SCHEME)
        else Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(packageName)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w(TAG, "launch failed: ${e.javaClass.simpleName}")
        false
    }

    companion object {
        const val TAG = "FoyerStremio"
        val KNOWN_PACKAGES = listOf("com.stremio.one", "com.stremio.tv", "com.stremio.app", "com.stremio", "com.stremio.beta")
    }
}

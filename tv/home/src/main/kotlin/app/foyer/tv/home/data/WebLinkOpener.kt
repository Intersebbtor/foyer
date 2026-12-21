package app.foyer.tv.home.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.foyer.tv.core.LinkOpener

/** Opens a shared web link in the installed app that claims its address; a browser only if no such app exists. */
class WebLinkOpener(private val context: Context) : LinkOpener {
    override fun open(url: String): Boolean {
        val uri = parse(url) ?: return false
        val browsers = handlers(Uri.parse("https://foyer.invalid/"))
        val all = handlers(uri)
        val apps = all - browsers.toSet()
        val view = view(uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // One matching app: open it directly. Several: Android asks on the TV, as with any link.
        (apps.singleOrNull() ?: all.singleOrNull())?.let(view::setPackage)
        return all.isNotEmpty() && runCatching { context.startActivity(view) }.isSuccess
    }

    private fun parse(url: String): Uri? {
        if (url.length > 2048) return null
        val uri = Uri.parse(url.trim()).normalizeScheme()
        return uri.takeIf { (it.scheme == "https" || it.scheme == "http") && !it.host.isNullOrEmpty() }
    }

    private fun view(uri: Uri) = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)

    private fun handlers(uri: Uri): List<String> = context.packageManager
        .queryIntentActivities(view(uri), android.content.pm.PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName }
        .distinct()
        // Android TV ships a placeholder browser that only says "no app for this".
        .filter { it != context.packageName && !it.endsWith(".frameworkpackagestubs") }
}

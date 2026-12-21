package app.foyer.tv.system

import android.content.Context
import android.util.Log
import app.foyer.protocol.Versions
import app.foyer.protocol.model.FileTarget
import app.foyer.tv.core.FileInbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** The TV app of one GitHub release. */
internal data class GithubRelease(val version: String, val url: String, val size: Long, val sha256: String) {
    companion object {
        /** Null if the answer has no TV app or no checksum for it. */
        fun parse(json: String): GithubRelease? {
            val o = Json.parseToJsonElement(json).jsonObject
            val a = o["assets"]?.jsonArray?.map { it.jsonObject }?.firstOrNull { it.text("name") == "foyer-tv.apk" } ?: return null
            val sha = a.text("digest").removePrefix("sha256:").lowercase()
            val url = a.text("browser_download_url")
            if (!sha.matches(Regex("[0-9a-f]{64}")) || !url.startsWith("https://github.com/")) return null
            return GithubRelease(o.text("tag_name").removePrefix("v"), url, a.text("size").toLongOrNull() ?: 0, sha)
        }

        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}

/**
 * The way to updates for homes without the phone app: asks GitHub once a day for the latest release and
 * loads its TV app into the inbox. Android itself makes sure that only an app with Foyer's key replaces Foyer.
 */
internal class GithubUpdates(private val context: Context, private val inbox: FileInbox) {
    private val prefs = context.getSharedPreferences("github_updates", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(ENABLED, true)
        set(value) = prefs.edit().putBoolean(ENABLED, value).apply()

    /** The first check comes a day after the first start, so a phone that is just setting up the TV goes first. */
    fun due(now: Long = System.currentTimeMillis()): Boolean {
        val last = prefs.getLong(LAST, 0)
        if (last == 0L || last > now) prefs.edit().putLong(LAST, now).apply()
        return enabled && last in 1..(now - INTERVAL_MS)
    }

    /** Inbox name of a newer TV app that is now on this TV, null if there is none. */
    suspend fun fetchNewer(current: String): String? = withContext(Dispatchers.IO) {
        try {
            val release = GithubRelease.parse(open(LATEST).inputStream.use { it.readBytes().decodeToString() })
            val name = release?.takeIf { Versions.isNewer(it.version, current) && it.size in 1..MAX_BYTES }?.let { download(it) }
            prefs.edit().putLong(LAST, System.currentTimeMillis()).apply()
            name
        } catch (e: Exception) {
            Log.w("FoyerUpdate", "GitHub check failed", e)
            // Offline or busy: next try in an hour.
            prefs.edit().putLong(LAST, System.currentTimeMillis() - INTERVAL_MS + RETRY_MS).apply()
            null
        }
    }

    private suspend fun download(r: GithubRelease): String {
        val file = inbox.beginWrite("foyer-tv-${r.version}.apk", r.size, "application/vnd.android.package-archive", FileTarget.INBOX)
        try {
            open(r.url).inputStream.use { it.copyTo(file.output, 64 * 1024) }
            return file.commit(r.sha256).name
        } catch (e: Exception) {
            file.abort()
            throw e
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpsURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", "Foyer")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
        return c
    }

    private companion object {
        const val LATEST = "https://api.github.com/repos/Intersebbtor/foyer/releases/latest"
        const val ENABLED = "enabled"
        const val LAST = "last_check"
        const val INTERVAL_MS = 24 * 60 * 60 * 1000L
        const val RETRY_MS = 60 * 60 * 1000L
        const val MAX_BYTES = 100L * 1024 * 1024
    }
}

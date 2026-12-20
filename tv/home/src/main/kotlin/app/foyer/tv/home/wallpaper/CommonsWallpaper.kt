package app.foyer.tv.home.wallpaper

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.WallpaperThemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** What the fetch loop needs from the config. Equal values mean "keep running". */
data class CommonsSettings(val themes: List<String>, val rotateMinutes: Int) {
    companion object {
        /** Settings from the config's themes, whatever the kind (COMMONS, or REDDIT falling back). Null without a valid theme. */
        fun fromThemes(config: LauncherConfig): CommonsSettings? {
            val wp = config.wallpaper
            val themes = wp.themes.filter(WallpaperThemes::isValid).distinct().take(WallpaperThemes.MAX_COUNT)
            if (themes.isEmpty()) return null
            return CommonsSettings(themes, wp.rotateMinutes.coerceAtLeast(MIN_ROTATE_MINUTES))
        }

        /** Fallback for Reddit: never empty, so the TV shows photos even without themes. */
        fun forFallback(config: LauncherConfig): CommonsSettings =
            fromThemes(config) ?: CommonsSettings(WallpaperThemes.DEFAULTS, config.wallpaper.rotateMinutes.coerceAtLeast(MIN_ROTATE_MINUTES))

        const val MIN_ROTATE_MINUTES = 5
    }
}

/**
 * Rotating Wikimedia Commons photo wallpaper (docs/MVP.md §1.1). Plain HttpsURLConnection, no cookies, no login,
 * descriptive User-Agent (Wikimedia policy), only commons/upload/thumb.wikimedia.org (also checked on every redirect).
 * Runs only while [configure] gets non-null settings: with any other wallpaper kind there is no network.
 * Keeps the current and the next photo on disk (max [MAX_FILES] files in cacheDir).
 */
object CommonsWallpaper {
    private const val USER_AGENT = "FoyerLauncher/0.1 (Android TV launcher; personal use)"
    private const val MAX_FILES = 5
    private const val MAX_REDIRECTS = 3
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val TAG = "FoyerWallpaper"
    private const val BUSY_RETRIES = 3
    private const val BUSY_BACKOFF_MS = 3_000L
    private const val MAX_LISTING_BYTES = 4L * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 15L * 1024 * 1024
    private const val RETRY_MS = 10L * 60 * 1000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _current = MutableStateFlow<WallpaperPhoto?>(null)
    val current: StateFlow<WallpaperPhoto?> = _current

    private lateinit var cacheDir: File
    private var job: Job? = null
    private var active: CommonsSettings? = null

    fun init(context: Context) {
        cacheDir = File(context.cacheDir, "commons-wallpaper")
    }

    /** Call on every config change. Starts, restarts or stops the loop. Main thread only. */
    fun configure(settings: CommonsSettings?) {
        if (settings == active) return
        active = settings
        job?.cancel()
        job = null
        if (settings == null) {
            _current.value = null
            return
        }
        job = scope.launch { run(settings) }
    }

    private suspend fun run(settings: CommonsSettings) {
        var next: WallpaperPhoto? = null
        while (true) { // ends by cancellation in delay()
            val photos = fetchCandidates(settings.themes)
            Log.i(TAG, "candidates=${photos.size} themes=${settings.themes.size}")
            if (photos.isEmpty()) {
                // Offline or nothing found: keep what is shown, else any cached photo, else the gradient shows.
                Log.w(TAG, "no candidates, retry in ${RETRY_MS / 60_000} min")
                if (_current.value == null) cachedFallback()?.let { _current.value = it }
                delay(RETRY_MS)
                continue
            }
            val shown = next ?: pickAndDownload(photos, exclude = _current.value?.file)
            if (shown == null) {
                Log.w(TAG, "download of all tried photos failed")
                delay(RETRY_MS)
                continue
            }
            _current.value = shown
            next = pickAndDownload(photos, exclude = shown.file)
            trimCache(keep = setOfNotNull(shown.file, next?.file))
            delay(settings.rotateMinutes * 60_000L)
        }
    }

    private suspend fun fetchCandidates(themes: List<String>): List<CommonsPhoto> =
        themes.flatMap { theme ->
            var found = query(theme, "Quality_images")
            if (found.size < CommonsParser.FALLBACK_BELOW) found = (found + query(theme, "Featured_pictures")).distinctBy { it.url }
            Log.i(TAG, "theme='$theme' photos=${found.size}")
            found
        }.distinctBy { it.url }

    /** One search. Retries when Commons says its search is busy (seen on the SHIELD: every theme empty). */
    private suspend fun query(theme: String, category: String): List<CommonsPhoto> {
        val url = CommonsParser.searchUrl(theme, category) ?: return emptyList()
        for (attempt in 0..BUSY_RETRIES) {
            val out = ByteArrayOutputStream()
            if (!httpGet(url, MAX_LISTING_BYTES, out)) {
                Log.w(TAG, "listing failed for '$theme' ($category)")
                return emptyList()
            }
            val body = out.toString(Charsets.UTF_8.name())
            if (CommonsParser.isRetryableError(body) && attempt < BUSY_RETRIES) {
                Log.w(TAG, "search busy for '$theme', retry ${attempt + 1}/$BUSY_RETRIES")
                delay(BUSY_BACKOFF_MS * (attempt + 1))
                continue
            }
            val photos = CommonsParser.parse(body)
            if (photos.isEmpty()) Log.w(TAG, "no photos for '$theme' ($category): ${body.take(120).replace('\n', ' ')}")
            return photos
        }
        return emptyList()
    }

    private fun pickAndDownload(photos: List<CommonsPhoto>, exclude: File?): WallpaperPhoto? {
        for (photo in photos.shuffled().take(3)) {
            val file = File(cacheDir, sha256(photo.url) + ".img")
            if (file == exclude) continue
            if (file.exists() || download(photo.url, file)) {
                Log.i(TAG, "ready '${photo.title}'")
                file.setLastModified(System.currentTimeMillis())
                return WallpaperPhoto(file, photo.title)
            }
        }
        return null
    }

    private fun download(url: String, target: File): Boolean {
        cacheDir.mkdirs()
        val tmp = File(cacheDir, target.name + ".part")
        try {
            val ok = tmp.outputStream().use { httpGet(url, MAX_IMAGE_BYTES, it) }
            if (!ok || !isDecodable(tmp)) {
                Log.w(TAG, "download failed or undecodable: $url")
                return false
            }
            return tmp.renameTo(target)
        } finally {
            tmp.delete()
        }
    }

    private fun isDecodable(file: File): Boolean {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, opts)
        return opts.outWidth > 0 && opts.outHeight > 0
    }

    private fun cachedFallback(): WallpaperPhoto? =
        cacheDir.listFiles()?.filter { it.isFile && it.name.endsWith(".img") }?.randomOrNull()?.let { WallpaperPhoto(it, null) }

    private fun trimCache(keep: Set<File>) {
        val files = cacheDir.listFiles()?.filter { it.isFile } ?: return
        var count = files.size
        for (f in files.sortedBy { it.lastModified() }) {
            if (count <= MAX_FILES) break
            if (f in keep) continue
            f.delete()
            count--
        }
    }

    /** GET with https-only, host-allowlisted redirects. Streams the body into [out], at most [maxBytes]. */
    private fun httpGet(start: String, maxBytes: Long, out: OutputStream): Boolean {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            if (!CommonsParser.isAllowedUrl(url)) {
                Log.w(TAG, "blocked url (host not allowed)")
                return false
            }
            val conn = try { URL(url).openConnection() as? HttpsURLConnection } catch (e: Exception) { null } ?: return false
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", USER_AGENT)
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: return false
                    url = URL(URL(url), location).toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    Log.w(TAG, "HTTP $code for ${conn.url.host}")
                    return false
                }
                if (conn.contentLengthLong > maxBytes) {
                    Log.w(TAG, "response too large: ${conn.contentLengthLong}")
                    return false
                }
                var total = 0L
                conn.inputStream.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) return false
                        out.write(buf, 0, n)
                    }
                }
                return true
            } catch (e: Exception) {
                Log.w(TAG, "request failed: ${e.javaClass.simpleName}: ${e.message}")
                return false
            } finally {
                conn.disconnect()
            }
        }
        return false
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

package app.foyer.tv.home.wallpaper

import app.foyer.protocol.tr

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RedditSource
import app.foyer.protocol.model.WallpaperKind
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
import java.security.SecureRandom
import javax.net.ssl.HttpsURLConnection

/** The photo currently shown as home background. */
data class WallpaperPhoto(val file: File, val title: String?)

/** What the fetch loop needs from the config. Equal values mean "keep running". */
data class RedditSettings(val subreddit: String, val clientId: String, val rotateMinutes: Int) {
    companion object {
        /** Null unless the kind is REDDIT with a valid subreddit and app id (without an id Reddit answers 403). */
        fun from(config: LauncherConfig): RedditSettings? {
            val wp = config.wallpaper
            if (wp.kind != WallpaperKind.REDDIT || !RedditSource.isValidSubreddit(wp.subreddit)) return null
            val clientId = wp.redditClientId.takeIf(RedditSource::isValidClientId) ?: return null
            return RedditSettings(wp.subreddit, clientId, wp.rotateMinutes.coerceAtLeast(MIN_ROTATE_MINUTES))
        }

        const val MIN_ROTATE_MINUTES = 5
    }
}

/**
 * Wallpaper from the top images (all time) of one subreddit, shown in listing order. The position is kept per
 * subreddit, so a restart continues where it left off. Uses app-only OAuth ("installed_client" grant, no user
 * login). When nothing loads, [failed] turns true and HomeModule switches to the Wikimedia photos.
 * Plain HttpsURLConnection, no cookies, only [RedditParser.ALLOWED_HOSTS] (also checked on every redirect).
 * Runs only while [configure] gets non-null settings. Keeps the current and the next photo on disk.
 */
object RedditWallpaper {
    private const val USER_AGENT = "android:app.foyer.tv:v0.1 (personal TV launcher)"
    private const val MAX_FILES = 5
    private const val MAX_REDIRECTS = 3
    private const val MAX_PAGES = 3
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 15_000
    private const val TAG = "FoyerWallpaper"
    private const val MAX_LISTING_BYTES = 8L * 1024 * 1024
    private const val MAX_TOKEN_BYTES = 64L * 1024
    private const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
    private const val RETRY_MS = 10L * 60 * 1000
    private const val LISTING_MAX_AGE_MS = 24L * 60 * 60 * 1000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _current = MutableStateFlow<WallpaperPhoto?>(null)
    val current: StateFlow<WallpaperPhoto?> = _current

    /** Short state for the settings screen, e.g. "Bild 3 von 212" or an error hint. */
    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status

    /** True while Reddit delivers nothing usable (blocked, offline, empty); the caller then shows Wikimedia photos. */
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed

    private lateinit var cacheDir: File
    private lateinit var prefs: SharedPreferences
    private var job: Job? = null
    private var active: RedditSettings? = null

    fun init(context: Context) {
        cacheDir = File(context.cacheDir, "reddit-wallpaper")
        prefs = context.getSharedPreferences("reddit_wallpaper", Context.MODE_PRIVATE)
    }

    /** Call on every config change. Starts, restarts or stops the loop. Main thread only. */
    fun configure(settings: RedditSettings?) {
        if (settings == active) return
        active = settings
        job?.cancel()
        job = null
        _status.value = null
        _failed.value = false
        if (settings == null) {
            _current.value = null
            return
        }
        job = scope.launch { run(settings) }
    }

    private suspend fun run(settings: RedditSettings) {
        var photos: List<RedditPhoto> = emptyList()
        var fetchedAt = 0L
        var next: Pair<Int, WallpaperPhoto>? = null
        while (true) { // ends by cancellation in delay()
            if (photos.isEmpty() || System.currentTimeMillis() - fetchedAt > LISTING_MAX_AGE_MS) {
                val fresh = fetchListing(settings)
                Log.i(TAG, "r/${settings.subreddit}: ${fresh.size} images")
                if (fresh.isNotEmpty()) { photos = fresh; fetchedAt = System.currentTimeMillis(); next = null }
            }
            if (photos.isEmpty()) {
                // Offline, blocked or nothing usable: keep what is shown, else any cached photo, else the gradient shows.
                Log.w(TAG, "no images, retry in ${RETRY_MS / 60_000} min")
                if (_status.value?.startsWith(tr("Bild", "Picture")) != true) {
                    _status.value = tr("Reddit liefert gerade nichts – Wikimedia-Fotos bis zum nächsten Versuch in ${RETRY_MS / 60_000} Min", "Reddit returns nothing right now – Wikimedia photos until the next try in ${RETRY_MS / 60_000} min")
                }
                if (_current.value == null) _failed.value = true
                delay(RETRY_MS)
                continue
            }
            val start = position(settings.subreddit) % photos.size
            val shown = next?.takeIf { it.first == start } ?: downloadFrom(photos, start)
            if (shown == null) {
                Log.w(TAG, "download failed for all tried images")
                delay(RETRY_MS)
                continue
            }
            _current.value = shown.second
            _failed.value = false
            _status.value = tr("Bild ${shown.first + 1} von ${photos.size}", "Picture ${shown.first + 1} of ${photos.size}")
            val after = (shown.first + 1) % photos.size
            setPosition(settings.subreddit, after)
            next = downloadFrom(photos, after)
            trimCache(keep = setOfNotNull(shown.second.file, next?.second?.file))
            delay(settings.rotateMinutes * 60_000L)
        }
    }

    /** First image from [start] on (wrapping) that downloads; returns its index. Tries at most 3. */
    private fun downloadFrom(photos: List<RedditPhoto>, start: Int): Pair<Int, WallpaperPhoto>? {
        for (step in 0 until minOf(3, photos.size)) {
            val index = (start + step) % photos.size
            val photo = photos[index]
            val file = File(cacheDir, photo.id.filter(Char::isLetterOrDigit) + ".img")
            if (file.exists() || download(photo.url, file)) {
                file.setLastModified(System.currentTimeMillis())
                Log.i(TAG, "ready #${index + 1}/${photos.size}")
                return index to WallpaperPhoto(file, photo.title)
            }
        }
        return null
    }

    private fun fetchListing(settings: RedditSettings): List<RedditPhoto> {
        val token = settings.clientId.takeIf { it.isNotEmpty() }?.let { fetchToken(it) }
        if (settings.clientId.isNotEmpty() && token == null) Log.w(TAG, "no token, trying public listing")
        val result = mutableListOf<RedditPhoto>()
        var after: String? = null
        for (page in 0 until MAX_PAGES) {
            val url = RedditParser.listingUrl(settings.subreddit, after, authenticated = token != null) ?: break
            val out = ByteArrayOutputStream()
            val headers = token?.let { mapOf("Authorization" to "bearer $it") }.orEmpty()
            if (!request(url, headers, null, MAX_LISTING_BYTES, out)) break
            val parsed = RedditParser.parse(out.toString(Charsets.UTF_8.name()))
            result += parsed.photos
            after = parsed.after ?: break
        }
        return result.distinctBy { it.id }
    }

    /** App-only token ("installed_client" grant): no user, no secret. */
    private fun fetchToken(clientId: String): String? {
        val basic = Base64.encodeToString("$clientId:".toByteArray(), Base64.NO_WRAP)
        val body = "grant_type=https%3A%2F%2Foauth.reddit.com%2Fgrants%2Finstalled_client&device_id=${deviceId()}"
        val out = ByteArrayOutputStream()
        val ok = request(
            RedditParser.TOKEN_URL,
            mapOf("Authorization" to "Basic $basic", "Content-Type" to "application/x-www-form-urlencoded"),
            body.toByteArray(),
            MAX_TOKEN_BYTES,
            out,
        )
        return if (ok) RedditParser.parseToken(out.toString(Charsets.UTF_8.name())) else null
    }

    /** Random per-install id Reddit asks for with the installed_client grant (20-30 chars). */
    private fun deviceId(): String = prefs.getString("device_id", null) ?: run {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val rnd = SecureRandom()
        val id = (1..24).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
        prefs.edit().putString("device_id", id).apply()
        id
    }

    private fun position(subreddit: String): Int = prefs.getInt("pos_${subreddit.lowercase()}", 0).coerceAtLeast(0)
    private fun setPosition(subreddit: String, pos: Int) = prefs.edit().putInt("pos_${subreddit.lowercase()}", pos).apply()

    private fun download(url: String, target: File): Boolean {
        cacheDir.mkdirs()
        val tmp = File(cacheDir, target.name + ".part")
        try {
            val ok = tmp.outputStream().use { request(url, emptyMap(), null, MAX_IMAGE_BYTES, it) }
            if (!ok || !isDecodable(tmp)) {
                Log.w(TAG, "download failed or undecodable: ${runCatching { URL(url).host }.getOrNull()}")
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

    /** GET (or POST with [body]) with https-only, host-allowlisted redirects. Streams at most [maxBytes] into [out]. */
    private fun request(start: String, headers: Map<String, String>, body: ByteArray?, maxBytes: Long, out: OutputStream): Boolean {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            if (!RedditParser.isAllowedUrl(url)) {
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
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (body != null) {
                    conn.requestMethod = "POST"
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body) }
                }
                val code = conn.responseCode
                if (code in 300..399 && body == null) {
                    val location = conn.getHeaderField("Location") ?: return false
                    url = URL(URL(url), location).toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    Log.w(TAG, "HTTP $code for ${conn.url.host}")
                    if (code == 401 || code == 403) _status.value = tr("Reddit lehnt ab (HTTP $code) – App-Kennung prüfen", "Reddit refuses (HTTP $code) – check the app ID")
                    if (code == 404) _status.value = tr("Subreddit nicht gefunden", "Subreddit not found")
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
                Log.w(TAG, "request failed: ${e.javaClass.simpleName}")
                return false
            } finally {
                conn.disconnect()
            }
        }
        return false
    }
}

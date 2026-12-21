package app.foyer.tv.home.weather

import android.util.Log
import app.foyer.protocol.model.LauncherConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** What the fetch loop needs from the config. Equal values mean "keep running". */
data class WeatherSettings(val latitude: Double, val longitude: Double, val fahrenheit: Boolean) {
    companion object {
        /** Null while weather is off or no place is picked: then there is no network at all. */
        fun from(config: LauncherConfig): WeatherSettings? {
            val w = config.weather
            if (!w.enabled || !w.hasPlace) return null
            return WeatherSettings(w.latitude!!, w.longitude!!, w.fahrenheit)
        }
    }
}

/**
 * Current weather from Open-Meteo, refreshed every [REFRESH_MS]. No key, no cookies, no redirects,
 * only the hosts in [WeatherParser.ALLOWED_HOSTS]. Runs only while [configure] gets non-null settings.
 */
object Weather {
    private const val TAG = "FoyerWeather"
    private const val USER_AGENT = "FoyerLauncher/1 (Android TV launcher; personal use)"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 256L * 1024
    private const val REFRESH_MS = 30L * 60 * 1000
    private const val RETRY_MS = 5L * 60 * 1000
    /** Older than this, a reading is hidden rather than shown as if it were current. */
    private const val STALE_MS = 3L * 60 * 60 * 1000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _current = MutableStateFlow<CurrentWeather?>(null)
    val current: StateFlow<CurrentWeather?> = _current

    private var job: Job? = null
    private var active: WeatherSettings? = null

    /** Call on every config change. Starts, restarts or stops the loop. Main thread only. */
    fun configure(settings: WeatherSettings?) {
        if (settings == active) return
        active = settings
        job?.cancel()
        job = null
        _current.value = null
        if (settings != null) job = scope.launch { run(settings) }
    }

    private suspend fun run(s: WeatherSettings) {
        var lastOk = 0L
        while (true) { // ends by cancellation in delay()
            val body = httpGet(WeatherParser.forecastUrl(s.latitude, s.longitude, s.fahrenheit))
            val reading = body?.let(WeatherParser::parseCurrent)
            if (reading != null) {
                _current.value = reading
                lastOk = System.currentTimeMillis()
                delay(REFRESH_MS)
            } else {
                Log.w(TAG, "no reading, retry in ${RETRY_MS / 60_000} min")
                if (System.currentTimeMillis() - lastOk > STALE_MS) _current.value = null
                delay(RETRY_MS)
            }
        }
    }

    /** Place search for the settings. Empty on no hits or any error. */
    suspend fun searchPlaces(query: String, language: String): List<WeatherPlace> = withContext(Dispatchers.IO) {
        val url = WeatherParser.searchUrl(query, language) ?: return@withContext emptyList()
        httpGet(url)?.let(WeatherParser::parsePlaces).orEmpty()
    }

    private fun httpGet(url: String): String? {
        if (!WeatherParser.isAllowedUrl(url)) {
            Log.w(TAG, "blocked url (host not allowed)")
            return null
        }
        val conn = try { URL(url).openConnection() as? HttpsURLConnection } catch (e: Exception) { null } ?: return null
        return try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "HTTP ${conn.responseCode} for ${conn.url.host}")
                return null
            }
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(8 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) return null
                    out.write(buf, 0, n)
                }
            }
            out.toString(Charsets.UTF_8.name())
        } catch (e: Exception) {
            Log.w(TAG, "request failed: ${e.javaClass.simpleName}")
            null
        } finally {
            conn.disconnect()
        }
    }
}

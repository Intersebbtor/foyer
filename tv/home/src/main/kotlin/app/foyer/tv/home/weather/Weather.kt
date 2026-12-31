package app.foyer.tv.home.weather

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.util.Log
import app.foyer.protocol.model.LauncherConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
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
 * Current weather from Open-Meteo, refreshed by [WeatherUpdater]. No key, no cookies, no redirects,
 * only the hosts in [WeatherParser.ALLOWED_HOSTS]. Runs only while [configure] gets non-null settings.
 */
object Weather {
    private const val TAG = "FoyerWeather"
    private const val USER_AGENT = "FoyerLauncher/1 (Android TV launcher; personal use)"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val MAX_BYTES = 256L * 1024

    private val updater = WeatherUpdater(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = SystemClock::elapsedRealtime,
        fetch = { s -> httpGet(WeatherParser.forecastUrl(s.latitude, s.longitude, s.fahrenheit))?.let(WeatherParser::parseCurrent) },
    )
    val current: StateFlow<CurrentWeather?> = updater.current

    /** Call on every config change. Starts, restarts or stops the loop. */
    fun configure(settings: WeatherSettings?) = updater.configure(settings)

    /** Call once at app start. Fetches as soon as the network is up or the TV wakes, instead of at the next retry. */
    fun init(context: Context) {
        val app = context.applicationContext
        app.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = updater.refreshIfDue()
            },
            IntentFilter(Intent.ACTION_SCREEN_ON),
        )
        app.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                private var validated = false

                override fun onAvailable(network: Network) {
                    validated = false
                    updater.refreshIfDue()
                }

                // Right after onAvailable the first request can still fail; validated means the internet answers.
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val valid = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    if (valid && !validated) updater.refreshIfDue()
                    validated = valid
                }
            },
        )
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

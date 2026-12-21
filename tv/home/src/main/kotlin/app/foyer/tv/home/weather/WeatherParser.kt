package app.foyer.tv.home.weather

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/** Weather right now. [temperature] is already in the unit that was asked for. */
data class CurrentWeather(val temperature: Int, val code: Int, val isDay: Boolean)

/** One search hit when picking a place. */
data class WeatherPlace(val name: String, val region: String?, val country: String?, val latitude: Double, val longitude: Double) {
    /** "Berlin, Germany" or "Springfield, Illinois, United States". */
    val label: String get() = listOfNotNull(name, region?.takeIf { it != name }, country).joinToString(", ")
}

/** Pure helpers for Open-Meteo (no key, no account): URLs, host allowlist, JSON. No Android, no I/O. */
object WeatherParser {
    /** The only hosts Foyer talks to for weather. */
    val ALLOWED_HOSTS = setOf("api.open-meteo.com", "geocoding-api.open-meteo.com")
    const val MAX_QUERY_LENGTH = 60

    /** Current temperature, weather code and day/night. Coordinates rounded to 2 decimals (~1 km): enough for weather. */
    fun forecastUrl(latitude: Double, longitude: Double, fahrenheit: Boolean): String {
        val unit = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        return "https://api.open-meteo.com/v1/forecast?latitude=${coord(latitude)}&longitude=${coord(longitude)}" +
            "&current=temperature_2m,weather_code,is_day&timezone=auto$unit"
    }

    /** Place search; null for an empty or too long query. */
    fun searchUrl(query: String, language: String): String? {
        val q = query.trim()
        if (q.isEmpty() || q.length > MAX_QUERY_LENGTH) return null
        val name = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        return "https://geocoding-api.open-meteo.com/v1/search?name=$name&count=8&format=json&language=$language"
    }

    /** True only for `https` URLs on an allowed host (exact match, no userinfo, default port). */
    fun isAllowedUrl(url: String): Boolean {
        val uri = try { URI(url) } catch (e: Exception) { return false }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return false
        return uri.host?.lowercase() in ALLOWED_HOSTS
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Reads the `current` block of a forecast response; null if anything is missing. */
    fun parseCurrent(text: String): CurrentWeather? {
        val root = try { json.parseToJsonElement(text) } catch (e: Exception) { return null }
        val current = (root as? JsonObject)?.get("current") as? JsonObject ?: return null
        val temp = current.num("temperature_2m") ?: return null
        val code = (current["weather_code"] as? JsonPrimitive)?.intOrNull ?: return null
        val isDay = (current["is_day"] as? JsonPrimitive)?.intOrNull != 0
        if (temp.isNaN() || temp < -150 || temp > 150) return null
        return CurrentWeather(temp.roundToInt(), code, isDay)
    }

    /** Places from a geocoding response. Empty when nothing was found or the input is malformed. */
    fun parsePlaces(text: String): List<WeatherPlace> {
        val root = try { json.parseToJsonElement(text) } catch (e: Exception) { return emptyList() }
        val results = (root as? JsonObject)?.get("results") as? JsonArray ?: return emptyList()
        return results.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            val name = o.str("name")?.trim()?.take(80)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val lat = o.num("latitude")?.takeIf { it in -90.0..90.0 } ?: return@mapNotNull null
            val lon = o.num("longitude")?.takeIf { it in -180.0..180.0 } ?: return@mapNotNull null
            WeatherPlace(name, o.str("admin1")?.trim()?.take(80), o.str("country")?.trim()?.take(80), lat, lon)
        }
    }

    /** A symbol for a WMO weather code (what Open-Meteo returns). */
    fun symbol(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "☀️" else "🌙"
        1, 2 -> if (isDay) "⛅" else "☁️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        in 51..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "🌨️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }

    private fun coord(v: Double) = String.format(Locale.ROOT, "%.2f", v)
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
}

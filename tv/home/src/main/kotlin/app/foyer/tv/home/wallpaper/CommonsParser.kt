package app.foyer.tv.home.wallpaper

import app.foyer.protocol.model.WallpaperThemes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI
import java.net.URLEncoder

/** One usable landscape photo from Wikimedia Commons. [url] is the 1920px thumbnail. */
data class CommonsPhoto(val url: String, val title: String, val width: Int, val height: Int)

/** Pure helpers for Commons wallpapers: query URL, host allowlist, JSON filtering. No Android, no I/O. */
object CommonsParser {
    /** The only hosts Foyer talks to for Commons wallpapers (docs/MVP.md §1.1). */
    val ALLOWED_HOSTS = setOf("commons.wikimedia.org", "upload.wikimedia.org", "thumb.wikimedia.org")
    const val MIN_WIDTH = 1920
    const val FALLBACK_BELOW = 5
    private val MIMES = setOf("image/jpeg", "image/png")

    /** Search URL for [theme] restricted to [category] ("Quality_images" or "Featured_pictures"); null for an invalid theme. */
    fun searchUrl(theme: String, category: String = "Quality_images"): String? {
        if (!WallpaperThemes.isValid(theme)) return null
        val term = URLEncoder.encode("$theme incategory:$category filew:>${MIN_WIDTH - 1}", "UTF-8").replace("+", "%20")
        return "https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=search&gsrnamespace=6" +
            "&gsrsearch=$term&gsrlimit=50&prop=imageinfo&iiprop=url%7Csize%7Cmime&iiurlwidth=$MIN_WIDTH"
    }

    /** True only for `https` URLs on an allowed host (exact match, no userinfo, default port). */
    fun isAllowedUrl(url: String): Boolean {
        val uri = try { URI(url) } catch (e: Exception) { return false }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return false
        val host = uri.host?.lowercase() ?: return false
        return host in ALLOWED_HOSTS
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Parses a `generator=search` response and keeps only accepted photos. Empty for malformed input. */
    fun parse(text: String): List<CommonsPhoto> {
        val root = try { json.parseToJsonElement(text) } catch (e: Exception) { return emptyList() }
        val pages = ((root as? JsonObject)?.get("query") as? JsonObject)?.get("pages") as? JsonObject
            ?: return emptyList()
        return pages.values.mapNotNull { (it as? JsonObject)?.let(::acceptPage) }
    }

    /** API error codes that mean "try again shortly" (search overload, replication lag, rate limit). */
    private val RETRYABLE = setOf("cirrussearch-too-busy-error", "maxlag", "ratelimited")

    /** True when [text] is an API error response that is worth retrying after a short pause. */
    fun isRetryableError(text: String): Boolean {
        val root = try { json.parseToJsonElement(text) } catch (e: Exception) { return false }
        val code = ((root as? JsonObject)?.get("error") as? JsonObject)?.str("code")
        return code in RETRYABLE
    }

    private fun acceptPage(page: JsonObject): CommonsPhoto? {
        val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        if (info.str("mime") !in MIMES) return null
        val width = info.int("width") ?: return null
        val height = info.int("height") ?: return null
        if (width < MIN_WIDTH || height <= 0 || width <= height * 1.2) return null
        val url = info.str("thumburl")?.trim() ?: return null
        if (!isAllowedUrl(url)) return null
        val title = page.str("title").orEmpty().removePrefix("File:").substringBeforeLast('.').trim().take(200)
        return CommonsPhoto(url, title, width, height)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
}

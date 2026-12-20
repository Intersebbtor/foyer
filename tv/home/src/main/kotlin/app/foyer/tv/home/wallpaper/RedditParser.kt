package app.foyer.tv.home.wallpaper

import app.foyer.protocol.model.RedditSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI

/** One usable landscape image from a subreddit listing. */
data class RedditPhoto(val id: String, val url: String, val title: String)

/** One page of a listing: accepted photos in listing order plus the cursor for the next page. */
data class RedditPage(val photos: List<RedditPhoto>, val after: String?)

/** Pure helpers for the Reddit wallpaper: URLs, host allowlist, listing filter. No Android, no I/O. */
object RedditParser {
    /** The only hosts Foyer talks to for Reddit wallpapers. */
    val ALLOWED_HOSTS = setOf("www.reddit.com", "oauth.reddit.com", "i.redd.it", "preview.redd.it", "i.imgur.com")
    const val TOKEN_URL = "https://www.reddit.com/api/v1/access_token"
    const val MIN_WIDTH = 1280
    private val IMAGE_EXT = Regex("\\.(jpe?g|png)$", RegexOption.IGNORE_CASE)
    private val CURSOR = Regex("^t3_[a-z0-9]{1,16}$")

    /** Top (all time) listing URL; OAuth host with a token, public JSON host without. Null for an invalid name. */
    fun listingUrl(subreddit: String, after: String?, authenticated: Boolean): String? {
        if (!RedditSource.isValidSubreddit(subreddit)) return null
        val base = if (authenticated) "https://oauth.reddit.com/r/$subreddit/top" else "https://www.reddit.com/r/$subreddit/top.json"
        val cursor = after?.takeIf { CURSOR.matches(it) }?.let { "&after=$it" }.orEmpty()
        return "$base?t=all&limit=100&raw_json=1$cursor"
    }

    /** True only for `https` URLs on an allowed host (exact match, no userinfo, default port). */
    fun isAllowedUrl(url: String): Boolean {
        val uri = try { URI(url) } catch (e: Exception) { return false }
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (uri.userInfo != null || (uri.port != -1 && uri.port != 443)) return false
        return uri.host?.lowercase() in ALLOWED_HOSTS
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Access token from the token endpoint response; null on error. */
    fun parseToken(text: String): String? {
        val root = try { json.parseToJsonElement(text) as? JsonObject } catch (e: Exception) { null } ?: return null
        return root.str("access_token")?.takeIf { it.isNotBlank() && it.length < 4096 }
    }

    /** Parses a listing and keeps SFW landscape still images, in listing order. Empty page for malformed input. */
    fun parse(text: String): RedditPage {
        val root = try { json.parseToJsonElement(text) as? JsonObject } catch (e: Exception) { null }
        val data = root?.get("data") as? JsonObject ?: return RedditPage(emptyList(), null)
        val children = data["children"] as? JsonArray ?: return RedditPage(emptyList(), null)
        val photos = children.mapNotNull { ((it as? JsonObject)?.get("data") as? JsonObject)?.let(::accept) }
        return RedditPage(photos, data.str("after")?.takeIf { CURSOR.matches(it) })
    }

    private fun accept(post: JsonObject): RedditPhoto? {
        if (post.bool("over_18") == true || post.bool("is_video") == true || post.bool("is_gallery") == true) return null
        val id = post.str("id") ?: return null
        val source = ((((post["preview"] as? JsonObject)?.get("images") as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.get("source") as? JsonObject) ?: return null
        val width = source.int("width") ?: return null
        val height = source.int("height") ?: return null
        if (width < MIN_WIDTH || height <= 0 || width < height * 1.2) return null
        val direct = post.str("url")?.trim()
        val directPath = direct?.let { runCatching { URI(it).path }.getOrNull() }.orEmpty()
        val url = when {
            direct != null && isAllowedUrl(direct) && IMAGE_EXT.containsMatchIn(directPath) -> direct
            else -> source.str("url")?.trim()?.takeIf(::isAllowedUrl)
        } ?: return null
        val title = post.str("title").orEmpty().trim().take(200)
        return RedditPhoto(id, url, title)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
}

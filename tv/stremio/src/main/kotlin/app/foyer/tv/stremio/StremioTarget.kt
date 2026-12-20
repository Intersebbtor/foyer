package app.foyer.tv.stremio

/**
 * A title the user wants to open in Stremio. Pure parsing, no Android classes.
 *
 * [rawLink] is set when the input was already a `stremio://` link. Otherwise [type] (movie/series) and
 * [id] (IMDb id or other Stremio meta id) describe the title; [type] is null when unknown (plain IMDb id/URL).
 */
data class StremioTarget(
    val type: String?,
    val id: String?,
    val videoId: String?,
    val rawLink: String?,
) {
    /**
     * The deep link to hand to the Stremio app. [typeHint] fills in an unknown type (for example from the
     * library). Without any type the link falls back to Stremio's search, which accepts IMDb ids.
     */
    fun toDeepLink(typeHint: String? = null): String? {
        rawLink?.let { return it }
        val metaId = id ?: return null
        val t = type ?: typeHint
        if (t == null) return "stremio:///search?search=" + encodeComponent(metaId)
        val base = "stremio:///detail/" + encodeComponent(t) + "/" + encodeComponent(metaId)
        return if (videoId != null) base + "/" + encodeComponent(videoId) else base
    }
}

object StremioTargetParser {
    private val stremioLink = Regex("""stremio:/{2,3}[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val webDetail = Regex(
        """(?:[\w-]+\.)*(?:stremio\.com|strem\.io)/[^\s#]*#/detail/([^/\s?#]+)/([^/\s?#]+)(?:/([^/\s?#]+))?""",
        RegexOption.IGNORE_CASE,
    )
    private val imdbUrl = Regex("""imdb\.com/(?:[a-z]{2}/)?title/(tt\d{6,10})""", RegexOption.IGNORE_CASE)
    private val imdbId = Regex("""(?<![A-Za-z0-9])(tt\d{6,10})(?![A-Za-z0-9])""")

    /** Finds the first usable target in [input] (a link, an IMDb id or free text containing one). */
    fun parse(input: String): StremioTarget? {
        val text = input.trim()
        if (text.isEmpty() || text.length > 4096) return null

        stremioLink.find(text)?.let { m ->
            val link = m.value.trimEnd('.', ',', ')', ';')
            val path = link.substringAfter(":").trimStart('/')
            // Always use the canonical three-slash form so Android does not read "detail" as the host.
            val canonical = "stremio:///$path"
            val parts = path.substringBefore('?').split('/')
            if (parts.size >= 3 && parts[0].equals("detail", true)) {
                return StremioTarget(
                    type = decodeComponent(parts[1]),
                    id = decodeComponent(parts[2]),
                    videoId = parts.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let(::decodeComponent),
                    rawLink = canonical,
                )
            }
            return StremioTarget(null, null, null, canonical)
        }
        webDetail.find(text)?.let { m ->
            return StremioTarget(
                type = decodeComponent(m.groupValues[1]),
                id = decodeComponent(m.groupValues[2]),
                videoId = m.groups[3]?.value?.let(::decodeComponent),
                rawLink = null,
            )
        }
        imdbUrl.find(text)?.let { return StremioTarget(null, it.groupValues[1], null, null) }
        imdbId.find(text)?.let { return StremioTarget(null, it.groupValues[1], null, null) }
        return null
    }
}

private const val UNRESERVED = "-_.!~*'()"

/** Same character set as JavaScript's encodeURIComponent (what Stremio's deep links use). */
internal fun encodeComponent(value: String): String {
    val sb = StringBuilder()
    for (b in value.toByteArray(Charsets.UTF_8)) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (c < 128 && (ch.isLetterOrDigit() || ch in UNRESERVED)) sb.append(ch)
        else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
    }
    return sb.toString()
}

internal fun decodeComponent(value: String): String = try {
    java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
} catch (_: IllegalArgumentException) {
    value
}

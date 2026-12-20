package app.foyer.companion.stremio

/**
 * Finds a Stremio target in shared text. Same rules as the TV side (copy of StremioTargetParser).
 * Returns the matched token (stremio:// link, web.stremio.com link, IMDb URL or IMDb id), which the TV parses again.
 */
object StremioShareParser {
    private val stremioLink = Regex("""stremio:/{2,3}[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val webDetail = Regex(
        """(?:[\w-]+\.)*(?:stremio\.com|strem\.io)/[^\s#]*#/detail/[^/\s?#]+/[^/\s?#]+(?:/[^/\s?#]+)?""",
        RegexOption.IGNORE_CASE,
    )
    private val imdbUrl = Regex("""imdb\.com/(?:[a-z]{2}/)?title/tt\d{6,10}""", RegexOption.IGNORE_CASE)
    private val imdbId = Regex("""(?<![A-Za-z0-9])tt\d{6,10}(?![A-Za-z0-9])""")

    fun extractTarget(sharedText: String?): String? {
        val text = sharedText?.trim().orEmpty()
        if (text.isEmpty() || text.length > 4096) return null
        stremioLink.find(text)?.let { return it.value.trimEnd('.', ',', ')', ';') }
        webDetail.find(text)?.let { return "https://" + it.value }
        imdbUrl.find(text)?.let { return "https://www." + it.value }
        imdbId.find(text)?.let { return it.value }
        return null
    }
}

package app.foyer.tv.system

/** Turns a name sent by the phone into a safe single file name. */
internal object NameSanitizer {
    private const val MAX_LEN = 120

    fun sanitize(raw: String): String {
        var n = raw.substringAfterLast('/').substringAfterLast('\\')
        n = n.filter { it.code >= 32 && it != ':' && it != '*' && it != '?' && it != '"' && it != '<' && it != '>' && it != '|' }
        n = n.trim().trimStart('.')
        if (n.length > MAX_LEN) {
            val ext = n.substringAfterLast('.', "").take(10)
            n = if (ext.isNotEmpty() && ext.length < n.length) n.take(MAX_LEN - ext.length - 1) + "." + ext else n.take(MAX_LEN)
        }
        return n.ifBlank { "file" }
    }
}

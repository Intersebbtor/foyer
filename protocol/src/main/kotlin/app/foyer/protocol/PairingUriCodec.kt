package app.foyer.protocol

import app.foyer.protocol.crypto.LinkCrypto
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * `foyer://pair?v=1&n=<name>&h=<ip>&p=<port>&fp=<fingerprint>&s=<secret>`, see docs/PROTOCOL.md §2.1.
 * [parse] is strict: wrong version, duplicate or missing parameters, bad port, fingerprint or secret → null.
 */
object PairingUriCodec {
    private const val PREFIX = FoyerLink.PAIRING_URI_SCHEME + "://pair?"
    private const val MAX_URI_LENGTH = 1024
    private const val MAX_NAME_LENGTH = 64
    private const val MAX_HOST_LENGTH = 253
    private val hostChars = Regex("^[A-Za-z0-9.:%_-]+$")

    fun parse(uri: String): PairingUri? {
        if (uri.length > MAX_URI_LENGTH) return null
        if (!uri.regionMatches(0, PREFIX, 0, PREFIX.length, ignoreCase = true)) return null
        val query = uri.substring(PREFIX.length).substringBefore('#')
        val params = HashMap<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            if (eq <= 0) return null
            val key = part.substring(0, eq)
            val value = decode(part.substring(eq + 1)) ?: return null
            if (params.put(key, value) != null) return null
        }
        if (params["v"] != FoyerLink.PROTOCOL_VERSION.toString()) return null
        val name = params["n"]?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_NAME_LENGTH } ?: return null
        if (name.any { it.isISOControl() }) return null
        val host = params["h"]?.takeIf { it.length <= MAX_HOST_LENGTH && hostChars.matches(it) } ?: return null
        val port = params["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val fp = params["fp"]?.takeIf { LinkCrypto.isWellFormedFingerprint(it) } ?: return null
        val secret = params["s"]?.takeIf { LinkCrypto.decodeBase64Url(it)?.size == LinkCrypto.SECRET_BYTES } ?: return null
        return PairingUri(tvName = name, host = host, port = port, fingerprint = fp, secret = secret)
    }

    fun build(pairing: PairingUri): String = buildString {
        append(PREFIX)
        append("v=").append(FoyerLink.PROTOCOL_VERSION)
        append("&n=").append(encode(pairing.tvName.take(MAX_NAME_LENGTH)))
        append("&h=").append(encode(pairing.host))
        append("&p=").append(pairing.port)
        append("&fp=").append(encode(pairing.fingerprint))
        append("&s=").append(encode(pairing.secret))
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun decode(value: String): String? = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (_: IllegalArgumentException) {
        null
    }
}

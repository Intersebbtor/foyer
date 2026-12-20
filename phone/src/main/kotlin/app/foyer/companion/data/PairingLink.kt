package app.foyer.companion.data

import app.foyer.protocol.PairingUri

/** Parses the `foyer://pair?...` deep link via the shared codec in :protocol. */
object PairingLink {
    fun parse(uri: String): PairingUri? = runCatching { PairingUri.parse(uri) }.getOrNull()
}

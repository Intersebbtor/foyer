package app.foyer.protocol

/** Wire constants. See docs/PROTOCOL.md. */
object FoyerLink {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_PORT = 47555
    const val NSD_SERVICE_TYPE = "_foyer._tcp"
    const val PAIRING_URI_SCHEME = "foyer"
    const val PAIRING_WINDOW_SECONDS = 120
    const val MAX_JSON_FRAME_BYTES = 1 shl 20
    const val MAX_CHUNK_BYTES = 64 * 1024
    const val FRAME_TYPE_JSON: Byte = 0
    const val FRAME_TYPE_BINARY: Byte = 1
}

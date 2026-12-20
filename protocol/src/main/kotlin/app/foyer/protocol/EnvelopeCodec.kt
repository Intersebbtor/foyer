package app.foyer.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer

/** JSON codec for [Envelope] and its typed bodies (docs/PROTOCOL.md §4). */
object EnvelopeCodec {
    /** Shared JSON settings: tolerant to unknown keys (forward compatibility), defaults always written. */
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val EMPTY = JsonObject(emptyMap())

    fun encode(envelope: Envelope): String = json.encodeToString(Envelope.serializer(), envelope)

    /** Throws [SerializationException] (or [IllegalArgumentException]) for malformed input. */
    fun decode(text: String): Envelope = json.decodeFromString(Envelope.serializer(), text)

    fun <T> envelope(id: Long, type: String, serializer: KSerializer<T>, body: T): Envelope =
        Envelope(id, type, json.encodeToJsonElement(serializer, body))

    inline fun <reified T> envelope(id: Long, type: String, body: T): Envelope =
        envelope(id, type, serializer<T>(), body)

    fun empty(id: Long, type: String): Envelope = Envelope(id, type, EMPTY)

    fun error(id: Long, code: ErrorCode, message: String = ""): Envelope =
        envelope(id, MessageType.ERROR, ErrorBody.serializer(), ErrorBody(code, message))

    fun <T> body(envelope: Envelope, serializer: KSerializer<T>): T = json.decodeFromJsonElement(serializer, envelope.body)

    inline fun <reified T> body(envelope: Envelope): T = body(envelope, serializer<T>())
}

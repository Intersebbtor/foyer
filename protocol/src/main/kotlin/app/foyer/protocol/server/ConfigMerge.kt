package app.foyer.protocol.server

import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.model.LauncherConfig
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * config.set from an older phone app lacks fields it does not know (e.g. the Reddit app id).
 * Decoding alone would reset them to defaults, so keys missing in the sent config keep the
 * TV's current value. Objects merge key by key; lists and plain values from the phone win.
 */
object ConfigMerge {
    fun keepMissing(current: LauncherConfig, sent: JsonElement): LauncherConfig {
        val base = EnvelopeCodec.json.encodeToJsonElement(LauncherConfig.serializer(), current)
        return EnvelopeCodec.json.decodeFromJsonElement(LauncherConfig.serializer(), merge(base, sent))
    }

    private fun merge(base: JsonElement, sent: JsonElement): JsonElement {
        if (base !is JsonObject || sent !is JsonObject) return sent
        val keys = base.keys + sent.keys
        return JsonObject(keys.associateWith { key ->
            val b = base[key]
            val s = sent[key]
            when {
                s == null -> b!!
                b == null -> s
                else -> merge(b, s)
            }
        })
    }
}

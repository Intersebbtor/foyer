package app.foyer.tv.stremio

import app.foyer.protocol.tr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Transport for the unofficial Stremio API. Fakeable in tests. */
interface StremioHttp {
    /** POSTs [body] (JSON) to `https://api.strem.io/api/<method>` and returns the response body. */
    fun post(method: String, body: String): String
}

/** Production transport. Talks only to api.strem.io (MVP.md section 1, second exception). */
class HttpsStremioHttp : StremioHttp {
    override fun post(method: String, body: String): String {
        val conn = URL("https://$HOST/api/$method").openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 25_000
            conn.doOutput = true
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Foyer-TV")
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readLimited(it) } ?: ""
            // The API reports logical errors as {"error":...}, often with HTTP 200 or 4xx. Parse those first.
            if (code !in 200..299 && !text.trimStart().startsWith("{")) throw IOException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream): String {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_RESPONSE_BYTES) throw IOException("response too large")
        }
        return out.toString("UTF-8")
    }

    companion object {
        const val HOST = "api.strem.io"
        const val MAX_RESPONSE_BYTES = 32 * 1024 * 1024
    }
}

/** Failure with a message that is safe to show to the user (German, never contains secrets). */
class StremioException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class LoginResponse(val authKey: String, val email: String?)

/**
 * Request builders and tolerant response parsers for the unofficial Stremio API.
 * Shapes taken from Stremio/stremio-core (see docs in the task report):
 *  - login: `{"type":"Login","email","password","facebook":false}` -> `{"result":{"authKey","user":{...}}}`
 *  - datastoreGet: `{"authKey","collection":"libraryItem","ids":[],"all":true}` -> `{"result":[LibraryItem,...]}`
 *  - errors: `{"error":{"message","code"}}`
 */
class StremioApi(private val http: StremioHttp) {

    fun login(email: String, password: String): LoginResponse {
        val body = buildJsonObject {
            put("type", "Login")
            put("email", email)
            put("password", password)
            put("facebook", false)
        }.toString()
        val result = call("login", body, loginErrors = true)
        val obj = result as? JsonObject ?: throw StremioException(MSG_BAD_RESPONSE)
        val key = obj["authKey"].str() ?: throw StremioException(MSG_BAD_RESPONSE)
        val userEmail = (obj["user"] as? JsonObject)?.get("email").str()
        return LoginResponse(key, userEmail)
    }

    fun libraryItems(authKey: String): List<LibraryItem> {
        val body = buildJsonObject {
            put("authKey", authKey)
            put("collection", "libraryItem")
            putJsonArray("ids") {}
            put("all", true)
        }.toString()
        val result = call("datastoreGet", body, loginErrors = false)
        val arr = result as? JsonArray ?: throw StremioException(MSG_BAD_RESPONSE)
        return arr.mapNotNull { LibraryItem.fromJson(it) }
    }

    private fun call(method: String, body: String, loginErrors: Boolean): JsonElement {
        val text = try {
            http.post(method, body)
        } catch (e: IOException) {
            throw StremioException(MSG_NETWORK, e)
        } catch (e: RuntimeException) {
            throw StremioException(MSG_NETWORK, e)
        }
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            throw StremioException(MSG_BAD_RESPONSE, e)
        }
        (root["error"] as? JsonObject)?.let { err ->
            throw StremioException(germanError(err["message"].str(), loginErrors))
        }
        return root["result"] ?: throw StremioException(MSG_BAD_RESPONSE)
    }

    private fun germanError(message: String?, loginErrors: Boolean): String {
        val m = message?.lowercase().orEmpty()
        return when {
            loginErrors && ("passphrase" in m || "password" in m || "not found" in m || "credentials" in m) ->
                tr("E-Mail oder Passwort falsch.", "Wrong email or password.")
            "session" in m || "auth" in m -> MSG_SESSION
            else -> tr("Stremio meldet einen Fehler", "Stremio reports an error") + if (message.isNullOrBlank()) "." else ": $message"
        }
    }

    companion object {
        val MSG_NETWORK: String get() = tr("Stremio ist nicht erreichbar. Internetverbindung prüfen.", "Stremio is not reachable. Check the internet connection.")
        val MSG_BAD_RESPONSE: String get() = tr("Stremio hat unerwartet geantwortet. Die inoffizielle Schnittstelle hat sich vermutlich geändert.", "Stremio answered unexpectedly. Its unofficial API has probably changed.")
        val MSG_SESSION: String get() = tr("Stremio-Anmeldung abgelaufen. Konto neu verknüpfen.", "Stremio sign-in expired. Link the account again.")
    }
}

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
internal fun JsonElement?.long(): Long = (this as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toLong() ?: 0L
internal fun JsonElement?.bool(): Boolean = (this as? JsonPrimitive)?.contentOrNull == "true"

/** The subset of a Stremio `LibraryItem` that Foyer needs. Times are milliseconds. */
data class LibraryItem(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val posterShape: String?,
    val removed: Boolean,
    val temp: Boolean,
    /** Epoch millis of the last watch (falls back to the modification time), 0 if unknown. */
    val lastWatchedMs: Long,
    val timeOffsetMs: Long,
    val durationMs: Long,
    /** Current episode id like `tt0903747:1:2`, null for movies. */
    val videoId: String?,
    val defaultVideoId: String?,
) {
    companion object {
        /** Returns null for items that cannot be read (one bad entry must not break the list). */
        fun fromJson(element: JsonElement): LibraryItem? {
            val o = element as? JsonObject ?: return null
            val id = o["_id"].str() ?: return null
            val type = o["type"].str() ?: return null
            val state = o["state"] as? JsonObject
            val hints = o["behaviorHints"] as? JsonObject
            val last = parseInstant(state?.get("lastWatched").str())
                .takeIf { it > 0 } ?: parseInstant(o["_mtime"].str())
            return LibraryItem(
                id = id,
                type = type,
                name = o["name"].str().orEmpty(),
                poster = o["poster"].str()?.takeIf { it.startsWith("https://") },
                posterShape = o["posterShape"].str(),
                removed = o["removed"].bool(),
                temp = o["temp"].bool(),
                lastWatchedMs = last,
                timeOffsetMs = state?.get("timeOffset").long(),
                durationMs = state?.get("duration").long(),
                videoId = state?.get("video_id").str()?.takeIf { it.isNotEmpty() },
                defaultVideoId = hints?.get("defaultVideoId").str()?.takeIf { it.isNotEmpty() },
            )
        }

        private fun parseInstant(text: String?): Long = try {
            if (text.isNullOrBlank()) 0L else java.time.Instant.parse(text).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }
}

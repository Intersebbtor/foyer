package app.foyer.protocol.server

import app.foyer.protocol.ImageKind
import app.foyer.protocol.TextAction
import app.foyer.protocol.TvEvent
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.SystemInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.OutputStream

/**
 * Everything the TV server needs from the TV. `:tv:link` implements it on top of `FoyerGraph`,
 * tests use an in-memory fake. Calls come from IO threads; implementations must be thread-safe.
 */
interface TvBackend {
    /** Events pushed to every connected, paired phone. */
    val events: Flow<TvEvent>

    fun tvName(): String
    fun appVersion(): String
    fun capabilities(): List<String>

    suspend fun systemInfo(): SystemInfo

    fun config(): LauncherConfig

    /** Stores [config] if its revision is current; returns the stored config or null on conflict. */
    suspend fun replaceConfigIfCurrent(config: LauncherConfig): LauncherConfig?

    fun apps(): List<AppInfo>
    suspend fun appImage(packageName: String, kind: ImageKind): ByteArray?
    suspend fun launchApp(packageName: String): Boolean

    fun inputText(text: String, action: TextAction)
    fun inputKey(key: RemoteKey)
    fun movePointer(dx: Float, dy: Float)
    fun tap(long: Boolean)
    fun scroll(dx: Float, dy: Float)

    /** Starts receiving a file. Name, size and checksum format are validated by the server before. */
    suspend fun beginFile(name: String, size: Long, mime: String, target: FileTarget): FileSink

    fun files(): List<ReceivedFile>
    suspend fun deleteFile(name: String): Boolean

    /** False if there is no such APK. Throws [SecurityException] if installing is not allowed. */
    suspend fun installFile(name: String, whenVisible: Boolean): Boolean
    suspend fun openFile(name: String): Boolean

    /**
     * Extension hook for message types the core dispatcher does not know (e.g. future `stremio.*`).
     * Return the response (type + body) or null to answer `error unsupported`. Default: unsupported.
     */
    suspend fun handleExtension(type: String, body: JsonElement): ExtensionResponse? = null
}

/** Response to an extension request; [type] is e.g. `stremio.xyz.ok` or [app.foyer.protocol.MessageType.OK]. */
data class ExtensionResponse(val type: String, val body: JsonElement = JsonObject(emptyMap()))

interface FileSink {
    val output: OutputStream

    /** [sha256] is lowercase hex and already verified by the server. Returns the stored file. */
    suspend fun commit(sha256: String): ReceivedFile
    suspend fun abort()
}

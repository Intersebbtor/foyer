package app.foyer.protocol

import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.StremioInfo
import app.foyer.protocol.model.SystemInfo
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream

/**
 * Client-side API the phone app codes against. Task A implements it on top of the TLS link,
 * task E builds the UI against it (with a fake until A is done).
 */
interface TvSession : AutoCloseable {
    val tv: PairedTv
    /** Foyer version on the TV, from the hello reply ("" if unknown). */
    val tvAppVersion: String get() = ""
    val state: StateFlow<SessionState>
    val events: SharedFlow<TvEvent>

    suspend fun systemInfo(): SystemInfo
    suspend fun getConfig(): LauncherConfig
    /** Throws [LinkException] with [ErrorCode.conflict] if [config].revision is outdated. */
    suspend fun setConfig(config: LauncherConfig): LauncherConfig
    suspend fun listApps(): List<AppInfo>
    /** PNG bytes or null if the app has no such image. */
    suspend fun appImage(packageName: String, kind: ImageKind): ByteArray?
    suspend fun launchApp(packageName: String)

    suspend fun sendText(text: String, action: TextAction)
    suspend fun sendKey(key: RemoteKey)
    /** Fire-and-forget, may be dropped under load. */
    fun movePointer(dx: Float, dy: Float)
    suspend fun tap(long: Boolean = false)
    fun scroll(dx: Float, dy: Float)

    /** Streams [size] bytes from [source]; [onProgress] gets bytes sent. Computes sha256 itself. */
    suspend fun sendFile(
        name: String,
        mime: String,
        size: Long,
        target: FileTarget,
        source: () -> InputStream,
        onProgress: (Long) -> Unit = {},
    ): ReceivedFile
    suspend fun listFiles(): List<ReceivedFile>
    suspend fun deleteFile(name: String)
    /** [whenVisible]: the TV asks once Foyer is on screen instead of covering what is playing. */
    suspend fun installFile(name: String, whenVisible: Boolean = false)
    suspend fun openFile(name: String)

    /** What the TV's apps offer as rows. */
    suspend fun contentFeeds(): List<AppFeed> = throw LinkException(ErrorCode.unsupported, "content.feeds")

    // Stremio (added for task S; defaults keep older implementations compiling).
    suspend fun stremioStatus(): StremioInfo = throw LinkException(ErrorCode.unsupported, "stremio")
    /** Password goes to the TV over the paired TLS link; the TV keeps only the auth key. */
    suspend fun stremioLogin(email: String, password: String): StremioInfo = throw LinkException(ErrorCode.unsupported, "stremio")
    suspend fun stremioLogout(): StremioInfo = throw LinkException(ErrorCode.unsupported, "stremio")
    /** stremio:// link, IMDb id/URL or web.stremio.com link; opens in Stremio on the TV. */
    suspend fun stremioOpen(target: String): Unit = throw LinkException(ErrorCode.unsupported, "stremio")
}

sealed interface TvEvent {
    data class InputFocusChanged(val focus: InputFocus) : TvEvent
    data class ConfigChanged(val revision: Long) : TvEvent
    data class InstallStatusChanged(val status: InstallStatus) : TvEvent
}

sealed interface SessionState {
    data object Connecting : SessionState
    data object Connected : SessionState
    data class Disconnected(val reason: String?) : SessionState
}

/** A TV this phone is paired with. Persisted by the phone app. */
@kotlinx.serialization.Serializable
data class PairedTv(val name: String, val host: String, val port: Int, val fingerprint: String)

/** Parsed `foyer://pair?...` link. Task A implements [parse]. */
data class PairingUri(
    val tvName: String,
    val host: String,
    val port: Int,
    val fingerprint: String,
    val secret: String,
) {
    companion object {
        fun parse(uri: String): PairingUri? = PairingUriCodec.parse(uri)
    }
}

/** Entry point for the phone. [identityDir] holds the phone's key material (app-private, no backup). */
interface TvConnector {
    suspend fun pairWithQr(uri: PairingUri, deviceName: String): PairedTv

    /** Code pairing: returns the check code to show; [confirm] completes after the user confirmed on the TV. */
    suspend fun startCodePairing(host: String, port: Int, code: String, deviceName: String): CodePairing

    suspend fun connect(tv: PairedTv, deviceName: String): TvSession
}

interface CodePairing {
    val checkCode: String
    /** Suspends until the TV user confirmed (returns the paired TV) or rejected (throws). */
    suspend fun awaitConfirmation(): PairedTv
}

class LinkException(val code: ErrorCode, message: String) : Exception(message)

package app.foyer.protocol.client

import app.foyer.protocol.AppsBody
import app.foyer.protocol.AppsIconBody
import app.foyer.protocol.ConfigBody
import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.FileAcceptBody
import app.foyer.protocol.FileDoneBody
import app.foyer.protocol.FileListBody
import app.foyer.protocol.ContentFeedsBody
import app.foyer.protocol.FileInstallBody
import app.foyer.protocol.FileNameBody
import app.foyer.protocol.model.AppFeed
import app.foyer.protocol.FileOfferBody
import app.foyer.protocol.FileStoredBody
import app.foyer.protocol.FrameCodec
import app.foyer.protocol.ImageKind
import app.foyer.protocol.InputKeyBody
import app.foyer.protocol.InputPointerBody
import app.foyer.protocol.InputTapBody
import app.foyer.protocol.InputTextBody
import app.foyer.protocol.LinkException
import app.foyer.protocol.MessageType
import app.foyer.protocol.PackageBody
import app.foyer.protocol.PairedTv
import app.foyer.protocol.SessionState
import app.foyer.protocol.SystemInfoBody
import app.foyer.protocol.TextAction
import app.foyer.protocol.TvEvent
import app.foyer.protocol.TvSession
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.SystemInfo
import app.foyer.protocol.model.StremioInfo
import app.foyer.protocol.StremioLoginBody
import app.foyer.protocol.StremioOpenBody
import app.foyer.protocol.StremioStatusBody
import app.foyer.protocol.model.AppInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import java.io.InputStream
import java.security.MessageDigest

/**
 * [TvSession] over one pinned TLS connection. Transport errors throw [LinkClosedException] or
 * [LinkTimeoutException]; error replies from the TV throw [LinkException]. After the connection
 * drops, [state] turns [SessionState.Disconnected]; open a new session via [FoyerTvConnector.connect].
 */
class FoyerTvSession internal constructor(
    override val tv: PairedTv,
    private val connection: ClientConnection,
    private val options: ClientOptions,
    private val stateFlow: MutableStateFlow<SessionState>,
    override val tvAppVersion: String = "",
) : TvSession {
    override val state: StateFlow<SessionState> = stateFlow.asStateFlow()
    override val events: SharedFlow<TvEvent> = connection.events

    private val pointer = DeltaThrottle(connection.scope, options.pointerRateHz) { dx, dy ->
        connection.notify(MessageType.INPUT_POINTER, json(InputPointerBody.serializer(), InputPointerBody(dx, dy)))
    }
    private val scrollThrottle = DeltaThrottle(connection.scope, options.pointerRateHz) { dx, dy ->
        connection.notify(MessageType.INPUT_SCROLL, json(InputPointerBody.serializer(), InputPointerBody(dx, dy)))
    }

    private fun <T> json(serializer: KSerializer<T>, body: T): JsonElement = EnvelopeCodec.json.encodeToJsonElement(serializer, body)

    private suspend fun <T> call(type: String, body: JsonElement, response: KSerializer<T>, timeoutMs: Long = options.requestTimeoutMs): T =
        EnvelopeCodec.body(connection.request(type, body, timeoutMs), response)

    private suspend fun call(type: String, body: JsonElement = ClientConnection.EMPTY) {
        connection.request(type, body)
    }

    override suspend fun systemInfo(): SystemInfo =
        call(MessageType.SYSTEM_INFO, ClientConnection.EMPTY, SystemInfoBody.serializer()).info

    override suspend fun getConfig(): LauncherConfig =
        call(MessageType.CONFIG_GET, ClientConnection.EMPTY, ConfigBody.serializer()).config

    override suspend fun setConfig(config: LauncherConfig): LauncherConfig =
        call(MessageType.CONFIG_SET, json(ConfigBody.serializer(), ConfigBody(config)), ConfigBody.serializer()).config

    override suspend fun listApps(): List<AppInfo> =
        call(MessageType.APPS_LIST, ClientConnection.EMPTY, AppsBody.serializer()).apps

    override suspend fun appImage(packageName: String, kind: ImageKind): ByteArray? {
        val bytes = CompletableDeferred<ByteArray>()
        try {
            connection.request(
                MessageType.APPS_ICON,
                json(AppsIconBody.serializer(), AppsIconBody(packageName, kind)),
                download = bytes,
            )
        } catch (e: LinkException) {
            if (e.code == ErrorCode.not_found) return null
            throw e
        }
        return withTimeout(options.requestTimeoutMs) { bytes.await() }
    }

    override suspend fun launchApp(packageName: String) =
        call(MessageType.APPS_LAUNCH, json(PackageBody.serializer(), PackageBody(packageName)))

    override suspend fun sendText(text: String, action: TextAction) =
        call(MessageType.INPUT_TEXT, json(InputTextBody.serializer(), InputTextBody(text, action)))

    override suspend fun sendKey(key: RemoteKey) =
        call(MessageType.INPUT_KEY, json(InputKeyBody.serializer(), InputKeyBody(key)))

    override fun movePointer(dx: Float, dy: Float) = pointer.add(dx, dy)

    override suspend fun tap(long: Boolean) =
        call(MessageType.INPUT_TAP, json(InputTapBody.serializer(), InputTapBody(long)))

    override fun scroll(dx: Float, dy: Float) = scrollThrottle.add(dx, dy)

    override suspend fun sendFile(
        name: String,
        mime: String,
        size: Long,
        target: FileTarget,
        source: () -> InputStream,
        onProgress: (Long) -> Unit,
    ): ReceivedFile {
        require(size >= 0) { "size must not be negative" }
        // Pass 1: checksum (the offer must carry it).
        val sha256 = withContext(Dispatchers.IO) { hashStream(source, size) }
        val accept = call(
            MessageType.FILE_OFFER,
            json(FileOfferBody.serializer(), FileOfferBody(name, size, mime, sha256, target)),
            FileAcceptBody.serializer(),
        )
        val transferId = accept.transferId
        var finished = false
        try {
            // Pass 2: stream in chunks of at most 64 KiB, re-hashing to detect a changed source.
            val sentSha = withContext(Dispatchers.IO) {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(FrameCodec.MAX_CHUNK_BYTES)
                var sent = 0L
                source().use { input ->
                    while (sent < size) {
                        val n = input.read(buffer, 0, minOf(buffer.size.toLong(), size - sent).toInt())
                        if (n < 0) break
                        if (n == 0) continue
                        connection.sendChunk(transferId, buffer, n)
                        digest.update(buffer, 0, n)
                        sent += n
                        onProgress(sent)
                    }
                }
                if (sent != size) throw LinkException(ErrorCode.checksum, "source shorter than size")
                LinkCrypto.hex(digest.digest())
            }
            if (sentSha != sha256) throw LinkException(ErrorCode.checksum, "source changed while sending")
            val stored = call(
                MessageType.FILE_DONE,
                json(FileDoneBody.serializer(), FileDoneBody(transferId)),
                FileStoredBody.serializer(),
                options.fileDoneTimeoutMs,
            )
            finished = true
            return stored.file
        } finally {
            if (!finished && !connection.isClosed) {
                // Tell the TV to drop the partial file; its error reply is ignored.
                withContext(NonCancellable) {
                    runCatching {
                        connection.notify(MessageType.FILE_DONE, json(FileDoneBody.serializer(), FileDoneBody(transferId)))
                    }
                }
            }
        }
    }

    private fun hashStream(source: () -> InputStream, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(FrameCodec.MAX_CHUNK_BYTES)
        var total = 0L
        source().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
                total += n
                if (total > size) break
            }
        }
        if (total != size) throw IllegalArgumentException("source has $total bytes, expected $size")
        return LinkCrypto.hex(digest.digest())
    }

    override suspend fun listFiles(): List<ReceivedFile> =
        call(MessageType.FILE_LIST, ClientConnection.EMPTY, FileListBody.serializer()).files

    override suspend fun deleteFile(name: String) =
        call(MessageType.FILE_DELETE, json(FileNameBody.serializer(), FileNameBody(name)))

    override suspend fun installFile(name: String, whenVisible: Boolean) =
        call(MessageType.FILE_INSTALL, json(FileInstallBody.serializer(), FileInstallBody(name, whenVisible)))

    override suspend fun contentFeeds(): List<AppFeed> =
        call(MessageType.CONTENT_FEEDS, ClientConnection.EMPTY, ContentFeedsBody.serializer()).feeds

    override suspend fun openFile(name: String) =
        call(MessageType.FILE_OPEN, json(FileNameBody.serializer(), FileNameBody(name)))

    override suspend fun stremioStatus(): StremioInfo =
        call(MessageType.STREMIO_STATUS, ClientConnection.EMPTY, StremioStatusBody.serializer()).info

    override suspend fun stremioLogin(email: String, password: String): StremioInfo =
        call(
            MessageType.STREMIO_LOGIN,
            json(StremioLoginBody.serializer(), StremioLoginBody(email, password)),
            StremioStatusBody.serializer(),
            timeoutMs = 45_000,
        ).info

    override suspend fun stremioLogout(): StremioInfo =
        call(MessageType.STREMIO_LOGOUT, ClientConnection.EMPTY, StremioStatusBody.serializer()).info

    override suspend fun stremioOpen(target: String) =
        call(MessageType.STREMIO_OPEN, json(StremioOpenBody.serializer(), StremioOpenBody(target)))

    /** Round trip to check the link. */
    suspend fun ping() = call(MessageType.PING)

    override fun close() {
        connection.close("closed by the app")
    }
}

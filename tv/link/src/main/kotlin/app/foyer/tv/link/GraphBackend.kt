package app.foyer.tv.link

import app.foyer.protocol.tr

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.foyer.protocol.ImageKind
import app.foyer.protocol.TextAction
import app.foyer.protocol.TvEvent
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.SystemInfo
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.ContentFeedsBody
import app.foyer.protocol.ErrorBody
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.MessageType
import app.foyer.protocol.StremioLoginBody
import app.foyer.protocol.StremioOpenBody
import app.foyer.protocol.StremioStatusBody
import app.foyer.protocol.model.StremioInfo
import app.foyer.protocol.server.ExtensionResponse
import app.foyer.protocol.server.FileSink
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import app.foyer.protocol.server.TvBackend
import app.foyer.tv.core.AppFeeds
import app.foyer.tv.core.FoyerGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import java.io.OutputStream

/**
 * Maps protocol requests onto the [FoyerGraph] interfaces. Slots are read on every call, so
 * implementations installed by other modules are always used. UI-affecting calls run on the main thread.
 */
internal class GraphBackend(private val context: Context, private val graph: FoyerGraph) : TvBackend {
    private val installGate = InstallGate(context.applicationContext) { graph.apkInstaller }
    private val mainHandler = Handler(Looper.getMainLooper())

    override val events: Flow<TvEvent> = merge(
        flow { emitAll(graph.remoteInput.focus) }.map { TvEvent.InputFocusChanged(it) },
        flow { emitAll(graph.configStore.config) }
            .map { it.revision }
            .distinctUntilChanged()
            .drop(1) // the current revision is not a change
            .map { TvEvent.ConfigChanged(it) },
        flow { emitAll(graph.apkInstaller.status) }.map { TvEvent.InstallStatusChanged(it) },
    )

    override fun tvName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: Build.MODEL

    override fun appVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "?"

    override fun capabilities() = listOf("config", "apps", "input", "files", "install", "events", "stremio")

    override suspend fun systemInfo(): SystemInfo = withContext(Dispatchers.IO) {
        val storage = context.getExternalFilesDir(null) ?: context.filesDir
        SystemInfo(
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            freeBytes = storage.usableSpace,
            accessibilityEnabled = graph.homeTakeover.serviceEnabled.value,
            canInstallApks = graph.apkInstaller.canInstall(),
        )
    }

    override fun config(): LauncherConfig = graph.configStore.config.value

    override suspend fun replaceConfigIfCurrent(config: LauncherConfig): LauncherConfig? =
        graph.configStore.replaceIfCurrent(config)

    override fun apps(): List<AppInfo> = graph.appCatalog.apps.value

    override suspend fun appImage(packageName: String, kind: ImageKind): ByteArray? =
        graph.appCatalog.imagePng(packageName, kind)

    override suspend fun launchApp(packageName: String): Boolean =
        withContext(Dispatchers.Main) { graph.appCatalog.launch(packageName) }

    override fun inputText(text: String, action: TextAction) = onMain {
        val input = graph.remoteInput
        when (action) {
            TextAction.set -> input.setText(text)
            TextAction.submit -> {
                if (text.isNotEmpty()) input.setText(text)
                input.submit()
            }
        }
    }

    override fun inputKey(key: RemoteKey) = onMain { graph.remoteInput.key(key) }
    override fun movePointer(dx: Float, dy: Float) = onMain { graph.remoteInput.movePointer(dx, dy) }
    override fun tap(long: Boolean) = onMain { graph.remoteInput.tap(long) }
    override fun scroll(dx: Float, dy: Float) = onMain { graph.remoteInput.scroll(dx, dy) }

    override suspend fun beginFile(name: String, size: Long, mime: String, target: FileTarget): FileSink {
        val incoming = graph.fileInbox.beginWrite(name, size, mime, target)
        return object : FileSink {
            override val output: OutputStream get() = incoming.output

            override suspend fun commit(sha256: String): ReceivedFile {
                val stored = incoming.commit(sha256)
                if (target == FileTarget.WALLPAPER) {
                    graph.configStore.update {
                        it.copy(wallpaper = it.wallpaper.copy(kind = WallpaperKind.IMAGE, imageName = stored.name))
                    }
                }
                return stored
            }

            override suspend fun abort() = incoming.abort()
        }
    }

    override fun files(): List<ReceivedFile> = graph.fileInbox.files.value

    override suspend fun deleteFile(name: String): Boolean = graph.fileInbox.delete(name)

    override suspend fun installFile(name: String, whenVisible: Boolean): Boolean {
        if (files().none { it.name == name && it.isApk }) return false
        installGate.request(name, whenVisible)
        return true
    }

    override suspend fun openFile(name: String): Boolean =
        withContext(Dispatchers.Main) { graph.fileInbox.open(name) }

    private fun onMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    // --- Content feeds and Stremio (content.*, stremio.* messages, see docs/PROTOCOL.md) ---

    override suspend fun handleExtension(type: String, body: JsonElement): ExtensionResponse? = when (type) {
        MessageType.CONTENT_FEEDS -> ExtensionResponse(
            MessageType.CONTENT_FEEDS_OK,
            extensionJson.encodeToJsonElement(ContentFeedsBody.serializer(), ContentFeedsBody(AppFeeds.current(graph))),
        )
        MessageType.STREMIO_STATUS -> stremioStatus()
        MessageType.STREMIO_LOGIN -> {
            val request = extensionJson.decodeFromJsonElement(StremioLoginBody.serializer(), body)
            graph.stremio.login(request.email, request.password).fold(
                onSuccess = { stremioStatus() },
                onFailure = { extensionError(ErrorCode.denied, it.message ?: tr("Anmeldung bei Stremio fehlgeschlagen.", "Stremio sign-in failed.")) },
            )
        }
        MessageType.STREMIO_LOGOUT -> {
            graph.stremio.logout()
            stremioStatus()
        }
        MessageType.STREMIO_OPEN -> {
            val request = extensionJson.decodeFromJsonElement(StremioOpenBody.serializer(), body)
            if (graph.stremio.openTarget(request.target)) ExtensionResponse(MessageType.OK)
            else extensionError(ErrorCode.not_found, tr("Stremio konnte das nicht öffnen.", "Stremio could not open this."))
        }
        else -> null
    }

    private fun stremioStatus(): ExtensionResponse {
        val status = graph.stremio.status.value
        val info = StremioInfo(
            installed = status.installed,
            accountLinked = status.accountLinked,
            accountEmail = status.accountEmail,
            lastError = status.lastError,
        )
        return ExtensionResponse(
            MessageType.STREMIO_STATUS_OK,
            extensionJson.encodeToJsonElement(StremioStatusBody.serializer(), StremioStatusBody(info)),
        )
    }

    private fun extensionError(code: ErrorCode, message: String) = ExtensionResponse(
        MessageType.ERROR,
        extensionJson.encodeToJsonElement(ErrorBody.serializer(), ErrorBody(code, message)),
    )

    private companion object {
        val extensionJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}

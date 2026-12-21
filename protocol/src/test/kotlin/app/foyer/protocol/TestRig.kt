package app.foyer.protocol

import app.foyer.protocol.client.ClientOptions
import app.foyer.protocol.client.FoyerTvConnector
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.SystemInfo
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.server.FileSink
import app.foyer.protocol.server.LinkServer
import app.foyer.protocol.server.PairedDeviceStore
import app.foyer.protocol.server.PairingController
import app.foyer.protocol.server.PairingState
import app.foyer.protocol.server.TvBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.nio.file.Files
import java.util.Collections

/** In-memory TV for server tests. Records every call. */
class FakeBackend : TvBackend {
    val eventFlow = MutableSharedFlow<TvEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<TvEvent> = eventFlow

    @Volatile var config = LauncherConfig()
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val pointerMoves: MutableList<Pair<Float, Float>> = Collections.synchronizedList(mutableListOf())
    val stored: MutableList<ReceivedFile> = Collections.synchronizedList(mutableListOf())
    val storedBytes: MutableMap<String, ByteArray> = Collections.synchronizedMap(mutableMapOf())
    val images = mapOf("app.big" to ByteArray(200_000) { (it % 251).toByte() }, "app.small" to byteArrayOf(1, 2, 3))
    @Volatile var aborted = 0

    override fun tvName() = "Wohnzimmer"
    override fun appVersion() = "0.1.0"
    override fun capabilities() = listOf("config", "apps", "input", "files")

    override suspend fun systemInfo() = SystemInfo("SHIELD Android TV", "11", 1_000_000, accessibilityEnabled = true, canInstallApks = false)

    override fun config(): LauncherConfig = config

    override suspend fun replaceConfigIfCurrent(config: LauncherConfig): LauncherConfig? = synchronized(this) {
        if (config.revision != this.config.revision) return null
        this.config = config.copy(revision = config.revision + 1)
        this.config
    }

    override fun apps() = listOf(AppInfo("app.big", "Big", isTvApp = true, isSystem = false, hidden = false, hasBanner = true))
    override suspend fun appImage(packageName: String, kind: ImageKind): ByteArray? = images[packageName]
    override suspend fun launchApp(packageName: String) = (packageName == "app.big").also { calls += "launch:$packageName" }
    override fun inputText(text: String, action: TextAction) { calls += "text:$text:$action" }
    override fun inputKey(key: RemoteKey) { calls += "key:$key" }
    override fun movePointer(dx: Float, dy: Float) { pointerMoves += dx to dy }
    override fun tap(long: Boolean) { calls += "tap:$long" }
    override fun scroll(dx: Float, dy: Float) { calls += "scroll:$dx:$dy" }

    override suspend fun beginFile(name: String, size: Long, mime: String, target: FileTarget): FileSink {
        val buffer = ByteArrayOutputStream()
        return object : FileSink {
            override val output: OutputStream = buffer
            override suspend fun commit(sha256: String): ReceivedFile {
                val bytes = buffer.toByteArray()
                check(LinkCrypto.sha256Hex(bytes) == sha256)
                val file = ReceivedFile(name, bytes.size.toLong(), mime, sha256, System.currentTimeMillis(), name.endsWith(".apk"))
                stored += file
                storedBytes[name] = bytes
                if (target == FileTarget.WALLPAPER) {
                    replaceConfigIfCurrent(config.copy(wallpaper = config.wallpaper.copy(kind = WallpaperKind.IMAGE, imageName = name)))
                }
                return file
            }
            override suspend fun abort() { aborted++ }
        }
    }

    override fun files(): List<ReceivedFile> = stored.toList()
    override suspend fun deleteFile(name: String) = stored.removeIf { it.name == name }
    override suspend fun installFile(name: String, whenVisible: Boolean): Boolean {
        if (stored.none { it.name == name && it.isApk }) return false
        throw SecurityException("install not allowed")
    }
    override suspend fun openFile(name: String) = stored.any { it.name == name }

    override suspend fun handleExtension(type: String, body: kotlinx.serialization.json.JsonElement) =
        if (type == "test.echo") app.foyer.protocol.server.ExtensionResponse("test.echo.ok", body) else null
}

/** Real server on 127.0.0.1 plus helpers to build clients. */
class TestRig(
    windowMillis: Long = 120_000,
    addressFilter: (InetAddress) -> Boolean = { it.isLoopbackAddress },
) : AutoCloseable {
    val dir: File = Files.createTempDirectory("foyer-test").toFile()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val backend = FakeBackend()
    val tvIdentity = DeviceIdentity.generate("Foyer TV")
    val devices = PairedDeviceStore(File(dir, "paired.json"))
    val pairing = PairingController(devices, scope, windowMillis)
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val server = LinkServer(
        tvIdentity, backend, pairing, devices,
        LinkServer.Options(
            port = 0,
            bindAddress = InetAddress.getLoopbackAddress(),
            addressFilter = addressFilter,
            log = { logs += it },
        ),
    )
    val port = server.start()

    val clientOptions = ClientOptions(addressFilter = { true })

    fun newConnector(options: ClientOptions = clientOptions) =
        FoyerTvConnector(DeviceIdentity.generate("Foyer Companion"), options)

    fun openState(): PairingState.Open = pairing.state.value as PairingState.Open

    fun qrUri(): PairingUri = PairingUri("Wohnzimmer", "127.0.0.1", port, tvIdentity.fingerprint, openState().secret)

    fun pairedTv(): PairedTv = PairedTv("Wohnzimmer", "127.0.0.1", port, tvIdentity.fingerprint)

    override fun close() {
        server.stop()
        scope.cancel()
        dir.deleteRecursively()
    }
}

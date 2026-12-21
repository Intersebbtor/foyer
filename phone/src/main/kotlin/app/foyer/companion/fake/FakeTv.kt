package app.foyer.companion.fake

import app.foyer.protocol.tr

import app.foyer.protocol.CodePairing
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.ImageKind
import app.foyer.protocol.LinkException
import app.foyer.protocol.PairedTv
import app.foyer.protocol.PairingUri
import app.foyer.protocol.SessionState
import app.foyer.protocol.TextAction
import app.foyer.protocol.TvConnector
import app.foyer.protocol.TvEvent
import app.foyer.protocol.TvSession
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.InstallState
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import app.foyer.protocol.model.SystemInfo
import app.foyer.protocol.model.WallpaperConfig
import app.foyer.protocol.model.WallpaperKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.InputStream
import java.net.ConnectException
import java.security.MessageDigest
import kotlin.random.Random

/**
 * In-memory pretend TV. Magic values to reach failure paths:
 * - QR secret "EXPIRED" -> pairing window expired. Host 192.0.2.1 -> unreachable.
 * - Code 000000 -> wrong code. Code 111111 -> user rejected on the TV.
 * - File names containing "fail" -> checksum error, "bad" in an APK name -> install failure.
 */
object FakeTvWorld {
    private const val HOST_UNREACHABLE = "192.0.2.1"

    val apps: List<AppInfo> = listOf(
        "com.google.android.youtube.tv" to "YouTube", "com.netflix.ninja" to "Netflix",
        "com.disney.disneyplus" to "Disney+", "com.amazon.amazonvideo.livingroom" to "Prime Video",
        "com.spotify.tv.android" to "Spotify", "com.plexapp.android" to "Plex",
        "org.xbmc.kodi" to "Kodi", "de.swr.ard.mediathek" to "ARD Mediathek",
        "com.zdf.android.mediathek" to "ZDF", "tv.twitch.android.app" to "Twitch",
        "org.videolan.vlc" to "VLC", "com.apple.atve.androidtv.appletv" to "Apple TV",
        "de.exaring.waipu.tv" to "waipu.tv", "de.prosiebensat1digital.joyn" to "Joyn",
        "de.rtl.plus.tv" to "RTL+", "com.dazn" to "DAZN", "com.cbs.ca" to "Paramount+",
        "com.crunchyroll.crunchyroid" to "Crunchyroll", "com.valvesoftware.steamlink" to "Steam Link",
        "com.nvidia.geforcenow" to "GeForce NOW", "com.android.vending" to "Play Store",
        "com.nvidia.tegrazone3" to "NVIDIA Games", "com.google.android.apps.chromecast.app" to "Google Home",
        "com.android.chrome" to "Chrome", "com.android.tv.settings" to tr("Einstellungen", "Settings"),
        "com.nvidia.ota" to "SHIELD Update",
    ).map { (pkg, label) ->
        val system = pkg.startsWith("com.android.") && pkg != "com.android.chrome" || pkg.startsWith("com.nvidia.ota")
        AppInfo(pkg, label, isTvApp = pkg != "com.android.chrome", isSystem = system, hidden = false, hasBanner = true)
    }

    @Volatile var config: LauncherConfig = LauncherConfig(
        revision = 12,
        rows = listOf(
            RowConfig("favorites", tr("Favoriten", "Favorites"), RowKind.FAVORITES, listOf(
                "com.google.android.youtube.tv", "com.netflix.ninja", "com.plexapp.android", "com.spotify.tv.android", "org.xbmc.kodi")),
            RowConfig("content", tr("Weiterschauen", "Continue watching"), RowKind.CONTENT),
            RowConfig("cat-3", "Streaming", RowKind.CATEGORY, listOf(
                "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom", "com.apple.atve.androidtv.appletv", "com.cbs.ca")),
            RowConfig("cat-4", tr("Mediatheken", "Media libraries"), RowKind.CATEGORY, listOf("de.swr.ard.mediathek", "com.zdf.android.mediathek", "de.prosiebensat1digital.joyn")),
            RowConfig("all", tr("Alle Apps", "All apps"), RowKind.ALL_APPS),
        ),
        hiddenPackages = setOf("com.android.vending", "com.nvidia.ota", "com.google.android.apps.chromecast.app"),
        wallpaper = WallpaperConfig(WallpaperKind.GRADIENT, "dusk"),
    )

    val files = mutableListOf(
        ReceivedFile("Urlaub-Slideshow.mp4", 184_320_000, "video/mp4", "9f2c".repeat(16), System.currentTimeMillis() - 86_400_000L * 2, false),
        ReceivedFile("NewPipe_0.27.apk", 11_400_000, "application/vnd.android.package-archive", "ab12".repeat(16), System.currentTimeMillis() - 3_600_000L * 5, true),
        ReceivedFile("Sonnenuntergang.jpg", 2_480_000, "image/jpeg", "77ee".repeat(16), System.currentTimeMillis() - 600_000L, false),
    )

    val events = MutableSharedFlow<TvEvent>(extraBufferCapacity = 32)
    val dropConnections = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    fun checkCodeFor(code: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest("foyer-check-v1|$code".toByteArray())
        val n = ((h[0].toInt() and 0xff) shl 16 or ((h[1].toInt() and 0xff) shl 8) or (h[2].toInt() and 0xff)) % 1_000_000
        return n.toString().padStart(6, '0')
    }

    fun requireReachable(host: String) {
        if (host == HOST_UNREACHABLE) throw ConnectException("Connection timed out (fake)")
    }

    // ---- debug helpers (used by the demo section in the UI) ---------------------------------

    /** Changes the TV config without telling the phone: the next phone edit hits a conflict. */
    fun bumpSilently() {
        config = config.copy(revision = config.revision + 1, showClock = !config.showClock)
    }

    suspend fun emitFocus(editable: Boolean) {
        events.emit(TvEvent.InputFocusChanged(
            if (editable) InputFocus(true, "", tr("Suchen", "Search"), 1) else InputFocus(false)))
    }

    suspend fun disconnect() { dropConnections.emit(Unit) }
}

class FakeTvConnector : TvConnector {
    override suspend fun pairWithQr(uri: PairingUri, deviceName: String): PairedTv {
        delay(900)
        FakeTvWorld.requireReachable(uri.host)
        if (uri.secret == "EXPIRED") throw LinkException(ErrorCode.denied, tr("Kopplungsfenster abgelaufen", "Pairing window expired"))
        return PairedTv(uri.tvName, uri.host, uri.port, uri.fingerprint)
    }

    override suspend fun startCodePairing(host: String, port: Int, code: String, deviceName: String): CodePairing {
        delay(700)
        FakeTvWorld.requireReachable(host)
        if (code == "000000") throw LinkException(ErrorCode.denied, tr("Falscher Code", "Wrong code"))
        val check = FakeTvWorld.checkCodeFor(code)
        return object : CodePairing {
            override val checkCode = check
            override suspend fun awaitConfirmation(): PairedTv {
                delay(5000)
                if (code == "111111") throw LinkException(ErrorCode.denied, tr("Am Fernseher abgelehnt", "Declined on the TV"))
                return PairedTv(tr("Wohnzimmer", "Living room"), host, port, "FAKE-FP-" + host.replace('.', '-'))
            }
        }
    }

    override suspend fun connect(tv: PairedTv, deviceName: String): TvSession {
        delay(600)
        FakeTvWorld.requireReachable(tv.host)
        return FakeTvSession(tv)
    }
}

class FakeTvSession(override val tv: PairedTv) : TvSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<SessionState>(SessionState.Connected)
    override val state: StateFlow<SessionState> = _state.asStateFlow()
    override val events: SharedFlow<TvEvent> get() = FakeTvWorld.events

    init {
        scope.launch { FakeTvWorld.dropConnections.collect { _state.value = SessionState.Disconnected(tr("Verbindung getrennt (Demo)", "Disconnected (demo)")) } }
        // The TV focuses a text field now and then, and leaves it again.
        scope.launch {
            delay(30_000)
            while (true) {
                FakeTvWorld.emitFocus(true)
                delay(20_000)
                FakeTvWorld.emitFocus(false)
                delay(60_000)
            }
        }
    }

    private suspend fun latency() = delay(Random.nextLong(120, 350))

    override suspend fun systemInfo(): SystemInfo {
        latency()
        return SystemInfo("SHIELD Android TV", "11", 14_300_000_000, accessibilityEnabled = true, canInstallApks = true)
    }

    override suspend fun getConfig(): LauncherConfig { latency(); return FakeTvWorld.config }

    override suspend fun setConfig(config: LauncherConfig): LauncherConfig {
        latency()
        val current = FakeTvWorld.config
        if (config.revision != current.revision) {
            throw LinkException(ErrorCode.conflict, "Revision ${config.revision} is outdated (now ${current.revision})")
        }
        val stored = config.copy(revision = current.revision + 1)
        FakeTvWorld.config = stored
        FakeTvWorld.events.emit(TvEvent.ConfigChanged(stored.revision))
        return stored
    }

    override suspend fun listApps(): List<AppInfo> {
        latency()
        val hidden = FakeTvWorld.config.hiddenPackages
        return FakeTvWorld.apps.map { it.copy(hidden = it.packageName in hidden) }
    }

    override suspend fun appImage(packageName: String, kind: ImageKind): ByteArray? = null
    override suspend fun launchApp(packageName: String) { latency() }

    override suspend fun sendText(text: String, action: TextAction) { delay(30) }
    override suspend fun sendKey(key: RemoteKey) { delay(30) }
    override fun movePointer(dx: Float, dy: Float) {}
    override suspend fun tap(long: Boolean) { delay(30) }
    override fun scroll(dx: Float, dy: Float) {}

    override suspend fun sendFile(
        name: String, mime: String, size: Long, target: FileTarget,
        source: () -> InputStream, onProgress: (Long) -> Unit,
    ): ReceivedFile {
        latency()
        val digest = MessageDigest.getInstance("SHA-256")
        var sent = 0L
        source().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
                sent += n
                onProgress(sent)
                delay(14) // about 4.5 MB/s
                if ("fail" in name.lowercase() && size > 0 && sent * 2 >= size) {
                    throw LinkException(ErrorCode.checksum, tr("Prüfsumme stimmt nicht", "Checksum mismatch"))
                }
            }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        val received = ReceivedFile(
            name, sent, mime, hex, System.currentTimeMillis(),
            isApk = name.endsWith(".apk", true) || mime == "application/vnd.android.package-archive",
        )
        if (target == FileTarget.WALLPAPER) {
            val c = FakeTvWorld.config
            FakeTvWorld.config = c.copy(
                revision = c.revision + 1,
                wallpaper = c.wallpaper.copy(kind = WallpaperKind.IMAGE, imageName = name),
            )
            FakeTvWorld.events.emit(TvEvent.ConfigChanged(FakeTvWorld.config.revision))
        } else {
            FakeTvWorld.files.removeAll { it.name == name }
            FakeTvWorld.files.add(0, received)
        }
        return received
    }

    override suspend fun listFiles(): List<ReceivedFile> { latency(); return FakeTvWorld.files.toList() }

    override suspend fun deleteFile(name: String) {
        latency()
        if (!FakeTvWorld.files.removeAll { it.name == name }) throw LinkException(ErrorCode.not_found, name)
    }

    override suspend fun contentFeeds(): List<app.foyer.protocol.model.AppFeed> { latency(); return listOf(
        app.foyer.protocol.model.AppFeed("com.netflix.ninja", "Netflix", "Netflix", "Netflix", 15),
        app.foyer.protocol.model.AppFeed("com.disney.disneyplus", "@continue", "Disney+", tr("Weiterschauen", "Continue watching"), 8),
        app.foyer.protocol.model.AppFeed("com.spotify.tv.android", "Spotify", "Spotify", "Spotify", 12),
    ) }

    override suspend fun installFile(name: String, whenVisible: Boolean) {
        latency()
        val file = FakeTvWorld.files.firstOrNull { it.name == name } ?: throw LinkException(ErrorCode.not_found, name)
        if (!file.isApk) throw LinkException(ErrorCode.unsupported, tr("Keine APK", "Not an APK"))
        scope.launch {
            FakeTvWorld.events.emit(TvEvent.InstallStatusChanged(InstallStatus(name, InstallState.PENDING)))
            delay(2500)
            val bad = "bad" in name.lowercase()
            FakeTvWorld.events.emit(TvEvent.InstallStatusChanged(InstallStatus(
                name, if (bad) InstallState.FAILURE else InstallState.SUCCESS, if (bad) tr("Paket ist beschädigt", "Package is damaged") else "")))
        }
    }

    override suspend fun openFile(name: String) { latency() }

    override fun close() {
        _state.value = SessionState.Disconnected(null)
        scope.cancel()
    }
}

package app.foyer.companion

import app.foyer.protocol.tr

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.foyer.companion.config.commitEdit
import app.foyer.companion.data.CompanionStore
import app.foyer.companion.data.ConnectorProvider
import app.foyer.companion.data.DiscoveredTv
import app.foyer.companion.data.PairingLink
import app.foyer.companion.data.StoredState
import app.foyer.companion.data.describeError
import app.foyer.companion.data.discoverTvs
import app.foyer.companion.data.needsRepairing
import app.foyer.companion.fake.FakeTvWorld
import app.foyer.protocol.CodePairing
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.LinkException
import app.foyer.protocol.ImageKind
import app.foyer.protocol.PairedTv
import app.foyer.protocol.PairingUri
import app.foyer.protocol.SessionState
import app.foyer.protocol.TextAction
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
import app.foyer.protocol.model.SystemInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

sealed interface Conn {
    data object None : Conn
    data class Connecting(val tv: PairedTv) : Conn
    data class Connected(val tv: PairedTv) : Conn
    /** [repair] = retrying is pointless, the user has to pair again. */
    data class Failed(val tv: PairedTv, val message: String, val repair: Boolean = false) : Conn
}

sealed interface PairState {
    data object Idle : PairState
    data class Working(val text: String) : PairState
    /** Code pairing: show [checkCode], the user confirms the same digits on the TV. */
    data class Check(val checkCode: String) : PairState
    data class Failed(val message: String) : PairState
}

enum class TransferState { Queued, Running, Done, Failed }

data class Transfer(
    val id: Long,
    val name: String,
    val size: Long,
    val target: FileTarget,
    val sent: Long = 0,
    val state: TransferState = TransferState.Queued,
    val error: String? = null,
)

/** A text field gained or lost focus on the TV. [seq] makes repeated equal events distinguishable. */
data class FocusEvent(val seq: Int, val focus: InputFocus)

enum class Tab { Remote, Files, Launcher, Devices }

class AppViewModel(private val ctx: Application) : AndroidViewModel(ctx) {
    private val store = CompanionStore(ctx)
    private val connector = ConnectorProvider.create(ctx)
    private val saved = store.load()

    // ---- persisted state --------------------------------------------------------------------
    /** The TV app this companion carries, when it is newer than the TV's. */
    data class TvUpdate(val from: String, val to: String, val running: Boolean = false, val sent: Boolean = false)
    private val updatePrefs = ctx.getSharedPreferences("tv_update", android.content.Context.MODE_PRIVATE)
    private val _tvUpdate = MutableStateFlow<TvUpdate?>(null)
    val tvUpdate: StateFlow<TvUpdate?> = _tvUpdate.asStateFlow()
    private var bundled: Pair<java.io.File, String>? = null

    private suspend fun bundledTvApk(): Pair<java.io.File, String>? = bundled ?: withContext(Dispatchers.IO) {
        runCatching {
            val out = java.io.File(ctx.cacheDir, "foyer-tv-bundled.apk")
            ctx.assets.open("foyer-tv.apk").use { input -> out.outputStream().use { input.copyTo(it) } }
            ctx.packageManager.getPackageArchiveInfo(out.path, 0)?.versionName?.let { out to it }
        }.getOrNull()
    }.also { bundled = it }

    private fun checkTvUpdate(s: TvSession) {
        viewModelScope.launch {
            val b = bundledTvApk()
            _tvUpdate.value = if (b != null && app.foyer.protocol.Versions.isNewer(b.second, s.tvAppVersion)) {
                TvUpdate(s.tvAppVersion.ifBlank { "?" }, b.second)
            } else null
            if (_tvUpdate.value != null && autoUpdateDue(s.tv, b!!.second)) updateTv(auto = true)
        }
    }

    /** At most once a day per TV and version, so a declined update does not come back on every connect. */
    private fun autoUpdateDue(tv: PairedTv, version: String): Boolean =
        System.currentTimeMillis() - updatePrefs.getLong("${tv.fingerprint}|$version", 0) > 24 * 60 * 60 * 1000L

    /**
     * Sends the bundled TV app to the TV and starts its installer there. Fully local.
     * [auto]: started by connecting to an older TV; the TV then asks once Foyer is on screen.
     */
    fun updateTv(auto: Boolean = false) {
        val s = session ?: return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        val u = _tvUpdate.value ?: return
        if (u.running) return
        viewModelScope.launch {
            _tvUpdate.value = u.copy(running = true)
            try {
                val (file, version) = bundledTvApk() ?: throw java.io.FileNotFoundException("foyer-tv.apk")
                val name = "foyer-tv-$version.apk"
                s.sendFile(
                    name = name, mime = "application/vnd.android.package-archive", size = file.length(),
                    target = FileTarget.INBOX, source = { file.inputStream() }, onProgress = {},
                )
                s.installFile(name, whenVisible = auto)
                updatePrefs.edit().putLong("${s.tv.fingerprint}|$version", System.currentTimeMillis()).apply()
                _tvUpdate.value = u.copy(sent = true)
                if (auto) say(tr("Foyer $version liegt am Fernseher bereit. Bestätige das Update dort, sobald Foyer zu sehen ist.", "Foyer $version is ready on the TV. Confirm the update there once Foyer is on screen."))
                else say(tr("Update ist am Fernseher. Wähle dort „Aktualisieren“.", "The update is on the TV. Choose \"Update\" there."))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _tvUpdate.value = u
                say(describeInstallError(e))
            }
        }
    }

    /** "denied" for an install means a missing Android permission on the TV, not a lost pairing. */
    private fun describeInstallError(e: Throwable): String =
        if (e is LinkException && e.code == ErrorCode.denied) tr(
            "Am Fernseher fehlt die Erlaubnis „Unbekannte Apps installieren“. Schalte dort „Foyer“ ein und geh zurück. Kommt dann keine Frage, versuche es nochmal.",
            "The TV needs the permission \"Install unknown apps\". Switch on \"Foyer\" there and go back. If the TV does not ask then, try again.")
        else describeError(e)

    private val _language = MutableStateFlow(saved.language).also { app.foyer.protocol.I18n.apply(it.value) }
    val language: StateFlow<app.foyer.protocol.AppLanguage> = _language.asStateFlow()

    private val _deviceName = MutableStateFlow(saved.deviceName)
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()
    private val _tvs = MutableStateFlow(saved.tvs)
    val tvs: StateFlow<List<PairedTv>> = _tvs.asStateFlow()
    private val _activeFp = MutableStateFlow(saved.activeFingerprint)
    val activeFingerprint: StateFlow<String?> = _activeFp.asStateFlow()

    // ---- setup wizard -----------------------------------------------------------------------
    val wizard = app.foyer.companion.setup.SetupWizard(
        context = ctx, scope = viewModelScope,
        phoneFingerprint = { connector.fingerprint },
        phoneName = { _deviceName.value },
        bundledApk = ::bundledTvApk,
        pair = { connector.pairWithQr(it, _deviceName.value) },
        onPaired = ::adopt,
    )

    // ---- navigation -------------------------------------------------------------------------
    private val _tab = MutableStateFlow(Tab.Remote)
    val tab: StateFlow<Tab> = _tab.asStateFlow()
    private val _pairingOpen = MutableStateFlow(false)
    val pairingOpen: StateFlow<Boolean> = _pairingOpen.asStateFlow()

    // ---- connection -------------------------------------------------------------------------
    private val _conn = MutableStateFlow<Conn>(Conn.None)
    val conn: StateFlow<Conn> = _conn.asStateFlow()
    private var session: TvSession? = null
        set(value) { field = value; _activeSession.value = value }
    private val _activeSession = MutableStateFlow<TvSession?>(null)
    /** Current live session, null while disconnected. */
    val activeSession: StateFlow<TvSession?> = _activeSession.asStateFlow()
    private var connectJob: Job? = null

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()
    private fun say(text: String) { _messages.tryEmit(text) }
    fun toast(text: String) = say(text)

    /** "Share -> Foyer" with plain text: IMDb/Stremio links open in Stremio on the TV. */
    fun onSharedText(text: String?) {
        viewModelScope.launch {
            val s = session ?: return@launch say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
            when (val result = app.foyer.companion.stremio.StremioShareHandler.handle(s, text)) {
                is app.foyer.companion.stremio.StremioShareHandler.Result.Opened -> say(tr("Läuft in Stremio auf dem Fernseher.", "Playing in Stremio on the TV."))
                is app.foyer.companion.stremio.StremioShareHandler.Result.Failed -> say(result.message)
                app.foyer.companion.stremio.StremioShareHandler.Result.NotStremio ->
                    say(tr("Geteilt werden können Dateien sowie IMDb- und Stremio-Links.", "You can share files and IMDb or Stremio links."))
            }
        }
    }

    // ---- TV data ----------------------------------------------------------------------------
    private val _config = MutableStateFlow<LauncherConfig?>(null)
    val config: StateFlow<LauncherConfig?> = _config.asStateFlow()
    private var serverConfig: LauncherConfig? = null
    private var pendingEdits = 0
    private val editMutex = Mutex()
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps.asStateFlow()
    private val _files = MutableStateFlow<List<ReceivedFile>>(emptyList())
    val files: StateFlow<List<ReceivedFile>> = _files.asStateFlow()
    private val _systemInfo = MutableStateFlow<SystemInfo?>(null)
    val systemInfo: StateFlow<SystemInfo?> = _systemInfo.asStateFlow()
    private val _focus = MutableStateFlow<FocusEvent?>(null)
    val focus: StateFlow<FocusEvent?> = _focus.asStateFlow()
    private val _install = MutableStateFlow<Map<String, InstallStatus>>(emptyMap())
    val installStatus: StateFlow<Map<String, InstallStatus>> = _install.asStateFlow()

    // Declared before init: connectTo() in init clears it (crashed on start with a saved TV).
    private val iconCache = HashMap<String, ImageBitmap?>()

    init {
        val start = saved.tvs.firstOrNull { it.fingerprint == saved.activeFingerprint } ?: saved.tvs.firstOrNull()
        if (start != null) connectTo(start) else { _tab.value = Tab.Devices; wizard.open() }
    }

    private fun persist() {
        runCatching { store.save(StoredState(_deviceName.value, _tvs.value, _activeFp.value, _language.value)) }
            .onFailure { say(tr("Speichern fehlgeschlagen.", "Saving failed.")) }
    }

    fun selectTab(tab: Tab) { _tab.value = tab }

    // ---- devices ----------------------------------------------------------------------------

    fun setLanguage(language: app.foyer.protocol.AppLanguage) {
        _language.value = language
        app.foyer.protocol.I18n.apply(language)
        persist()
    }

    fun setDeviceName(name: String) {
        val clean = name.trim().take(40)
        if (clean.isEmpty()) return
        _deviceName.value = clean
        persist()
    }

    fun connectTo(tv: PairedTv) {
        _activeFp.value = tv.fingerprint
        persist()
        connectJob?.cancel()
        resetTvData()
        connectJob = viewModelScope.launch { connectLoop(tv) }
    }

    /** Retry right now instead of waiting for the next automatic attempt. */
    fun retryNow() {
        val tv = (_conn.value as? Conn.Failed)?.tv ?: return
        connectTo(tv)
    }

    fun removeTv(tv: PairedTv) {
        val remaining = _tvs.value.filterNot { it.fingerprint == tv.fingerprint }
        _tvs.value = remaining
        if (_activeFp.value == tv.fingerprint) {
            connectJob?.cancel()
            resetTvData()
            val next = remaining.firstOrNull()
            if (next != null) connectTo(next) else {
                _activeFp.value = null
                _conn.value = Conn.None
            }
        }
        persist()
    }

    private fun resetTvData() {
        _config.value = null; serverConfig = null
        _apps.value = emptyList(); _files.value = emptyList()
        _systemInfo.value = null; _focus.value = null; _install.value = emptyMap()
        iconCache.clear()
    }

    private suspend fun connectLoop(tv: PairedTv) {
        var attempt = 0
        while (true) {
            _conn.value = Conn.Connecting(tv)
            var failure: Throwable? = null
            var lostReason: String? = null
            try {
                val s = connector.connect(tv, _deviceName.value)
                session = s
                checkTvUpdate(s)
                try {
                    attempt = 0
                    _conn.value = Conn.Connected(tv)
                    coroutineScope {
                        val work = launch { runSession(s) }
                        val gone = s.state.first { it is SessionState.Disconnected } as SessionState.Disconnected
                        lostReason = gone.reason
                        work.cancel()
                    }
                } finally {
                    session = null
                    _tvUpdate.value = null
                    s.close()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failure = e
            }
            val message = failure?.let { describeError(it) }
                ?: (tr("Verbindung zu „${tv.name}“ verloren.", "Lost connection to \"${tv.name}\".") + (lostReason?.let { " ($it)" } ?: ""))
            if (failure != null && needsRepairing(failure)) {
                _conn.value = Conn.Failed(tv, message, repair = true)
                return
            }
            attempt++
            _conn.value = Conn.Failed(tv, message)
            delay(minOf(2000L * attempt, 15_000L))
        }
    }

    private suspend fun runSession(s: TvSession) = coroutineScope {
        launch { s.events.collect { handleEvent(s, it) } }
        launch { textPump(s) }
        launch { refreshAll(s) }
    }

    private suspend fun refreshAll(s: TvSession) = coroutineScope {
        val cfg = async { runCatching { s.getConfig() } }
        val apps = async { runCatching { s.listApps() } }
        val files = async { runCatching { s.listFiles() } }
        val info = async { runCatching { s.systemInfo() } }
        cfg.await().onSuccess { serverConfig = it; if (pendingEdits == 0) _config.value = it }.onFailure { say(describeError(it)) }
        apps.await().onSuccess { _apps.value = it }.onFailure { say(describeError(it)) }
        files.await().onSuccess { _files.value = it }
        info.await().onSuccess { _systemInfo.value = it }
    }

    private suspend fun handleEvent(s: TvSession, e: TvEvent) {
        when (e) {
            is TvEvent.InputFocusChanged -> _focus.value = FocusEvent((_focus.value?.seq ?: 0) + 1, e.focus)
            is TvEvent.ConfigChanged -> if (e.revision != serverConfig?.revision && pendingEdits == 0) {
                runCatching { s.getConfig() }.onSuccess { serverConfig = it; _config.value = it }
            }
            is TvEvent.InstallStatusChanged -> {
                val st = e.status
                _install.update { it + (st.name to st) }
                when (st.state) {
                    InstallState.SUCCESS -> say(tr("„${st.name}“ ist installiert.", "\"${st.name}\" is installed."))
                    InstallState.FAILURE -> say(tr("Installation von „${st.name}“ fehlgeschlagen. ${st.message}", "Installing \"${st.name}\" failed. ${st.message}").trim())
                    InstallState.PENDING -> {}
                }
            }
        }
    }

    // ---- pairing ----------------------------------------------------------------------------
    private val _pair = MutableStateFlow<PairState>(PairState.Idle)
    val pair: StateFlow<PairState> = _pair.asStateFlow()
    private var pairJob: Job? = null

    /** From the wizard: Foyer is already on the TV, only pair. */
    fun openPairingInstead() { wizard.close(); openPairing() }

    fun openPairing() { _pair.value = PairState.Idle; _pairingOpen.value = true }

    fun closePairing() {
        pairJob?.cancel()
        _pair.value = PairState.Idle
        _pairingOpen.value = false
    }

    fun discovery(): Flow<List<DiscoveredTv>> =
        combine(discoverTvs(ctx), ConnectorProvider.extraDiscovered().let { extra ->
            kotlinx.coroutines.flow.flow { emit(emptyList()); extra.collect { emit(it) } }
        }) { real, extra -> (real + extra).distinctBy { it.host to it.port } }

    /** Called with the raw `foyer://pair?...` link. */
    fun onPairingLink(raw: String) {
        val uri = PairingLink.parse(raw)
        _tab.value = Tab.Devices
        wizard.close()
        _pairingOpen.value = true
        if (uri == null) {
            _pair.value = PairState.Failed(tr("Dieser Kopplungs-Link ist ungültig. Bitte den QR-Code am Fernseher neu scannen.", "This pairing link is invalid. Please scan the QR code on the TV again."))
            return
        }
        pairViaQr(uri)
    }

    private fun pairViaQr(uri: PairingUri) {
        pairJob?.cancel()
        pairJob = viewModelScope.launch {
            _pair.value = PairState.Working(tr("Verbinde mit „${uri.tvName}“ …", "Connecting to \"${uri.tvName}\" …"))
            try {
                finishPairing(connector.pairWithQr(uri, _deviceName.value))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("FoyerPair", "QR pairing failed", e)
                _pair.value = PairState.Failed(pairingMessage(e))
            }
        }
    }

    fun pairViaCode(host: String, port: Int, code: String) {
        pairJob?.cancel()
        pairJob = viewModelScope.launch {
            _pair.value = PairState.Working(tr("Verbinde mit $host …", "Connecting to $host …"))
            try {
                val pairing: CodePairing = connector.startCodePairing(host, port, code, _deviceName.value)
                _pair.value = PairState.Check(pairing.checkCode)
                finishPairing(pairing.awaitConfirmation())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                android.util.Log.w("FoyerPair", "Code pairing failed", e)
                _pair.value = PairState.Failed(pairingMessage(e))
            }
        }
    }

    private fun pairingMessage(e: Throwable): String {
        val text = e.message.orEmpty().lowercase()
        return when {
            e is LinkException && e.code == ErrorCode.denied && "abgelaufen" in text ->
                tr("Das Kopplungsfenster ist abgelaufen. Am Fernseher „Mit Handy koppeln“ neu öffnen und den QR-Code erneut scannen.", "The pairing window has expired. Open \"Pair with phone\" on the TV again and rescan the QR code.")
            e is LinkException && e.code == ErrorCode.denied && "abgelehnt" in text ->
                tr("Die Kopplung wurde am Fernseher abgelehnt.", "Pairing was declined on the TV.")
            e is LinkException && e.code == ErrorCode.denied ->
                tr("Der Code stimmt nicht oder ist abgelaufen. Bitte den aktuellen Code vom Fernseher eingeben.", "The code is wrong or has expired. Please enter the current code from the TV.")
            else -> describeError(e)
        }
    }

    private fun finishPairing(tv: PairedTv) {
        adopt(tv)
        _pair.value = PairState.Idle
        _pairingOpen.value = false
        _tab.value = Tab.Remote
        say(tr("Mit „${tv.name}“ gekoppelt.", "Paired with \"${tv.name}\"."))
    }

    /** Stores a newly paired TV and connects to it. */
    private fun adopt(tv: PairedTv) {
        // Same name at the same address with another key: Foyer was reinstalled there, the old entry is dead.
        _tvs.update { list ->
            list.filterNot { it.fingerprint == tv.fingerprint || (it.name == tv.name && it.host == tv.host && it.port == tv.port) } + tv
        }
        connectTo(tv)
    }

    // ---- remote -----------------------------------------------------------------------------
    private val textQueue = Channel<Pair<String, TextAction>>(Channel.UNLIMITED)

    /** Sends queued text one by one. Consecutive "set" messages collapse to the newest. */
    private suspend fun textPump(s: TvSession) {
        for (first in textQueue) {
            var latest = first
            while (true) {
                val next = textQueue.tryReceive().getOrNull() ?: break
                if (latest.second == TextAction.set && next.second == TextAction.set) latest = next
                else { sendTextNow(s, latest); latest = next }
            }
            sendTextNow(s, latest)
        }
    }

    private suspend fun sendTextNow(s: TvSession, m: Pair<String, TextAction>) {
        try { s.sendText(m.first, m.second) } catch (e: CancellationException) { throw e } catch (e: Throwable) { say(describeError(e)) }
    }

    fun typeText(text: String) { textQueue.trySend(text to TextAction.set) }
    fun submitText(text: String) { textQueue.trySend(text to TextAction.submit) }

    fun sendKey(key: RemoteKey) {
        val s = session ?: return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        viewModelScope.launch { runCatching { s.sendKey(key) }.onFailure { say(describeError(it)) } }
    }

    fun movePointer(dx: Float, dy: Float) { session?.movePointer(dx, dy) }
    fun scroll(dx: Float, dy: Float) { session?.scroll(dx, dy) }
    fun tap(long: Boolean) {
        val s = session ?: return
        viewModelScope.launch { runCatching { s.tap(long) }.onFailure { say(describeError(it)) } }
    }

    fun launchApp(pkg: String) {
        val s = session ?: return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        viewModelScope.launch { runCatching { s.launchApp(pkg) }.onFailure { say(describeError(it)) } }
    }

    // ---- launcher config --------------------------------------------------------------------

    /**
     * Shows [edit] immediately, then stores it on the TV. On a conflict the TV's config is reloaded
     * and the same edit is applied again (see [commitEdit]).
     */
    fun editConfig(edit: (LauncherConfig) -> LauncherConfig) {
        val s = session ?: return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        val local = _config.value ?: return
        val after = edit(local)
        if (after == local) return
        _config.value = after
        pendingEdits++
        viewModelScope.launch {
            editMutex.withLock {
                try {
                    val base = serverConfig ?: s.getConfig()
                    val r = commitEdit(base, edit, load = { s.getConfig() }, store = { s.setConfig(it) })
                    serverConfig = r.config
                    if (r.conflicts > 0) say(tr("Am Fernseher wurde zwischenzeitlich etwas geändert. Deine Änderung wurde neu angewendet.", "Something changed on the TV in the meantime. Your change was applied again."))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    say(describeError(e))
                    runCatching { s.getConfig() }.onSuccess { serverConfig = it }
                } finally {
                    pendingEdits--
                    if (pendingEdits == 0) _config.value = serverConfig ?: _config.value
                }
            }
        }
    }

    // ---- icons ------------------------------------------------------------------------------
    private val iconGate = Semaphore(3)

    suspend fun appIcon(pkg: String): ImageBitmap? {
        if (iconCache.containsKey(pkg)) return iconCache[pkg]
        val s = session ?: return null
        val bmp = iconGate.withPermit {
            runCatching {
                (s.appImage(pkg, ImageKind.icon))?.let {
                    android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                }
            }.getOrNull()
        }
        iconCache[pkg] = bmp
        return bmp
    }

    // ---- files ------------------------------------------------------------------------------
    private val _transfers = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = _transfers.asStateFlow()
    private val _pendingShare = MutableStateFlow<List<Uri>>(emptyList())
    val pendingShare: StateFlow<List<Uri>> = _pendingShare.asStateFlow()
    private val uploadMutex = Mutex()
    private var nextTransferId = 1L

    fun onSharedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _tab.value = Tab.Files
        _pendingShare.value = uris
    }

    fun dismissShare() { _pendingShare.value = emptyList() }

    fun sendShared(target: FileTarget) {
        val uris = _pendingShare.value
        _pendingShare.value = emptyList()
        upload(uris, target)
    }

    fun upload(uris: List<Uri>, target: FileTarget) {
        if (session == null) return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        uris.forEach { uri ->
            val meta = queryMeta(uri)
            val id = nextTransferId++
            _transfers.update { it + Transfer(id, meta.name, meta.size, target) }
            viewModelScope.launch { uploadMutex.withLock { runUpload(id, uri, meta, target) } }
        }
    }

    private class Meta(val name: String, val size: Long, val mime: String)

    private fun queryMeta(uri: Uri): Meta {
        val cr = ctx.contentResolver
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "datei"
        var size = -1L
        runCatching {
            cr.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { size = c.getLong(it) }
                }
            }
        }
        val mime = cr.getType(uri) ?: "application/octet-stream"
        return Meta(name, size, mime)
    }

    private fun updateTransfer(id: Long, f: (Transfer) -> Transfer) =
        _transfers.update { list -> list.map { if (it.id == id) f(it) else it } }

    private suspend fun runUpload(id: Long, uri: Uri, meta: Meta, target: FileTarget) {
        val s = session
        if (s == null) {
            updateTransfer(id) { it.copy(state = TransferState.Failed, error = tr("Nicht verbunden.", "Not connected.")) }
            return
        }
        updateTransfer(id) { it.copy(state = TransferState.Running) }
        try {
            val size = if (meta.size >= 0) meta.size else measureSize(uri)
            if (meta.size < 0) updateTransfer(id) { it.copy(size = size) }
            s.sendFile(
                name = meta.name, mime = meta.mime, size = size, target = target,
                source = { ctx.contentResolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(meta.name) },
                onProgress = { sent -> updateTransfer(id) { it.copy(sent = sent) } },
            )
            updateTransfer(id) { it.copy(state = TransferState.Done, sent = if (it.size > 0) it.size else it.sent) }
            if (target == FileTarget.WALLPAPER) say(tr("Hintergrundbild gesendet.", "Wallpaper sent."))
            runCatching { _files.value = s.listFiles() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            updateTransfer(id) { it.copy(state = TransferState.Failed, error = describeError(e)) }
        }
    }

    /** Some providers report no SIZE column: ask the descriptor, else count the bytes. */
    private suspend fun measureSize(uri: Uri): Long = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val fromFd = runCatching { cr.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        if (fromFd >= 0) return@withContext fromFd
        (cr.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString())).use { input ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
            }
            total
        }
    }

    fun clearFinishedTransfers() {
        _transfers.update { list -> list.filter { it.state == TransferState.Queued || it.state == TransferState.Running } }
    }

    /** What the apps on the TV offer as rows. Fails on TVs before 1.1. */
    suspend fun contentFeeds(): Result<List<app.foyer.protocol.model.AppFeed>> =
        runCatching { (session ?: throw LinkException(ErrorCode.busy, "not connected")).contentFeeds() }

    fun refreshFiles() {
        val s = session ?: return
        viewModelScope.launch { runCatching { _files.value = s.listFiles() }.onFailure { say(describeError(it)) } }
    }

    fun deleteFile(f: ReceivedFile) = fileAction(tr("„${f.name}“ gelöscht.", "\"${f.name}\" deleted.")) { s ->
        s.deleteFile(f.name); _files.value = s.listFiles()
    }

    fun installFile(f: ReceivedFile) = fileAction(tr("Installation gestartet. Bitte am Fernseher bestätigen.", "Installation started. Please confirm on the TV."), ::describeInstallError) { it.installFile(f.name) }
    fun openFile(f: ReceivedFile) = fileAction(tr("Wird am Fernseher geöffnet.", "Opening on the TV.")) { it.openFile(f.name) }

    private fun fileAction(ok: String, explain: (Throwable) -> String = ::describeError, block: suspend (TvSession) -> Unit) {
        val s = session ?: return say(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
        viewModelScope.launch {
            try { block(s); say(ok) } catch (e: CancellationException) { throw e } catch (e: Throwable) { say(explain(e)) }
        }
    }

    // ---- demo helpers (fake only) -----------------------------------------------------------
    fun demoFocus(editable: Boolean) { viewModelScope.launch { FakeTvWorld.emitFocus(editable) } }
    fun demoConflict() { FakeTvWorld.bumpSilently(); say(tr("Demo: TV-Revision wurde still erhöht. Die nächste Änderung löst einen Konflikt aus.", "Demo: TV revision was bumped silently. The next change will cause a conflict.")) }
    fun demoDisconnect() { viewModelScope.launch { FakeTvWorld.disconnect() } }
}

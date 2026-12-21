package app.foyer.tv.link

import android.content.Context
import android.content.Intent
import android.util.Log
import app.foyer.protocol.FoyerLink
import app.foyer.protocol.PairingUri
import app.foyer.protocol.PairingUriCodec
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.server.LinkServer
import app.foyer.protocol.server.PairedDeviceStore
import app.foyer.protocol.server.PairedPeer
import app.foyer.protocol.server.PairingController
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.LinkService
import app.foyer.tv.core.PairedDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Running server: port and TV fingerprint for NSD and the QR code. */
data class ServerInfo(val port: Int, val fingerprint: String)

/**
 * Server-side [LinkService]. Owns the TV identity, paired devices, pairing window and the TLS server.
 * Key material and the device list live in `noBackupFilesDir/link/` (app-private, never backed up).
 */
internal class LinkController(val context: Context, graph: FoyerGraph) : LinkService {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.noBackupFilesDir, "link")
    private val store = PairedDeviceStore(File(dir, "paired_devices.json"))
    private val backend = GraphBackend(context, graph)
    private val serverLock = Mutex()
    private var server: LinkServer? = null
    private var connectedJob: Job? = null
    private val connectedFingerprints = MutableStateFlow<List<String>>(emptyList())
    private val _serverInfo = MutableStateFlow<ServerInfo?>(null)

    val pairing = PairingController(store, scope)
    val serverInfo: StateFlow<ServerInfo?> = _serverInfo.asStateFlow()
    val isDebuggable: Boolean = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0

    override val pairedDevices: StateFlow<List<PairedDevice>> = store.devices
        .map { list -> list.map { it.toDevice() } }
        .stateIn(scope, SharingStarted.Eagerly, store.devices.value.map { it.toDevice() })

    override val connectedDevices: StateFlow<List<PairedDevice>> =
        combine(store.devices, connectedFingerprints) { devices, connected ->
            devices.filter { it.fingerprint in connected }.map { it.toDevice() }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun pairingIntent(context: Context): Intent = Intent(context, PairingActivity::class.java)

    override suspend fun unpair(fingerprint: String) {
        // Closing a TLS socket writes to the network, so it must not run on the main thread.
        withContext(Dispatchers.IO) {
            store.remove(fingerprint)
            server?.disconnect(fingerprint)
        }
    }

    fun tvName(): String = backend.tvName()

    /** QR content for the current window, or null if no window/server/address. */
    fun pairingUri(secret: String, fallbackHost: String? = null): String? {
        val info = _serverInfo.value ?: return null
        val host = NetworkAddresses.lanAddress(context) ?: fallbackHost ?: return null
        return PairingUriCodec.build(PairingUri(tvName(), host, info.port, info.fingerprint, secret))
    }

    /** Starts the TLS server once. Called by [LinkForegroundService]. */
    suspend fun startServer(): ServerInfo = serverLock.withLock {
        _serverInfo.value?.let { return it }
        val identity = withContext(Dispatchers.IO) {
            DeviceIdentity.loadOrCreate(File(dir, "tv_identity.p12"), "Foyer TV")
        }
        val newServer = LinkServer(
            identity, backend, pairing, store,
            LinkServer.Options(port = FoyerLink.DEFAULT_PORT, log = { if (isDebuggable) Log.d(TAG, it) }),
        )
        val port = withContext(Dispatchers.IO) { newServer.start() }
        server = newServer
        connectedJob = scope.launch { newServer.connected.collect { connectedFingerprints.value = it } }
        ServerInfo(port, identity.fingerprint).also { _serverInfo.value = it }
    }

    suspend fun stopServer() = serverLock.withLock {
        pairing.close()
        connectedJob?.cancel()
        server?.stop()
        server = null
        connectedFingerprints.value = emptyList()
        _serverInfo.value = null
    }

    private fun PairedPeer.toDevice() = PairedDevice(name, fingerprint, pairedAtEpochMs)

    companion object {
        const val TAG = "FoyerLink"
    }
}

package app.foyer.protocol.server

import app.foyer.protocol.Envelope
import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.FoyerLink
import app.foyer.protocol.MessageType
import app.foyer.protocol.TvEvent
import app.foyer.protocol.ConfigChangedBody
import app.foyer.protocol.InputFocusBody
import app.foyer.protocol.InstallStatusBody
import app.foyer.protocol.crypto.ClientTrustManager
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.Tls
import app.foyer.protocol.net.PrivateAddresses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * TLS 1.3 server of the TV (docs/PROTOCOL.md §1). Pure JVM so it runs in unit tests with real sockets.
 *
 * Order of checks for every connection:
 * 1. Remote address must be private ([Options.addressFilter]) – checked before any TLS byte.
 * 2. TLS 1.3 handshake with mandatory client certificate; the trust manager accepts only paired
 *    fingerprints, or any P-256 key while a pairing window is open.
 * 3. After the handshake the fingerprint is checked again; unpaired peers may only send
 *    `hello`, `ping` and one `pair.request`.
 */
class LinkServer(
    private val identity: DeviceIdentity,
    private val backend: TvBackend,
    private val pairing: PairingController,
    private val devices: PairedDeviceStore,
    private val options: Options = Options(),
) {
    data class Options(
        val port: Int = FoyerLink.DEFAULT_PORT,
        /** Ports tried after [port] if it is taken (fallback announced via NSD and QR). */
        val portAttempts: Int = 10,
        val bindAddress: InetAddress? = null,
        val maxConnections: Int = 16,
        val handshakeTimeoutMs: Int = 10_000,
        /** Read timeout; phones send a ping every 25 s. */
        val idleTimeoutMs: Int = 90_000,
        val addressFilter: (InetAddress) -> Boolean = PrivateAddresses::isPrivate,
        val log: (String) -> Unit = {},
    )

    val fingerprint: String get() = identity.fingerprint

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connections = ConcurrentHashMap.newKeySet<ServerConnection>()
    private val _connected = MutableStateFlow<List<String>>(emptyList())

    /** Fingerprints of paired phones with an open, authenticated connection. */
    val connected: StateFlow<List<String>> = _connected.asStateFlow()

    private val sslContext: SSLContext = Tls.context(identity, ClientTrustManager { fp -> devices.contains(fp) || pairing.isOpen() })

    @Volatile
    private var serverSocket: ServerSocket? = null

    /** Bound port, or -1 if not running. */
    val port: Int get() = serverSocket?.localPort ?: -1

    /** Binds and starts accepting. Returns the bound port. */
    @Synchronized
    fun start(): Int {
        serverSocket?.let { return it.localPort }
        val socket = bind()
        serverSocket = socket
        Thread({ acceptLoop(socket) }, "foyer-link-accept").apply { isDaemon = true }.start()
        scope.launch { backend.events.collect { broadcast(it) } }
        options.log("listening on port ${socket.localPort}")
        return socket.localPort
    }

    private fun bind(): ServerSocket {
        var lastError: IOException? = null
        val attempts = if (options.port == 0) 1 else options.portAttempts.coerceAtLeast(1)
        for (i in 0 until attempts) {
            val candidate = if (options.port == 0) 0 else options.port + i
            val socket = ServerSocket()
            try {
                socket.reuseAddress = true
                socket.bind(InetSocketAddress(options.bindAddress, candidate), 50)
                return socket
            } catch (e: IOException) {
                socket.close()
                lastError = e
            }
        }
        throw lastError ?: IOException("no port available")
    }

    @Synchronized
    fun stop() {
        serverSocket?.close()
        serverSocket = null
        connections.forEach { it.close() }
        scope.cancel()
    }

    /** Closes every connection of a phone, e.g. after it was unpaired. */
    fun disconnect(fingerprint: String) {
        connections.filter { it.peerFingerprint == fingerprint }.forEach { it.close() }
    }

    private fun acceptLoop(server: ServerSocket) {
        while (!server.isClosed) {
            val raw = try {
                server.accept()
            } catch (e: SocketException) {
                break
            } catch (e: IOException) {
                options.log("accept failed: ${e.message}")
                continue
            }
            val address = raw.inetAddress
            if (address == null || !options.addressFilter(address)) {
                options.log("rejected non-private address")
                closeQuietly(raw)
                continue
            }
            if (connections.size >= options.maxConnections) {
                options.log("too many connections")
                closeQuietly(raw)
                continue
            }
            scope.launch { handle(raw) }
        }
    }

    private suspend fun handle(raw: Socket) {
        val ssl: SSLSocket
        val peerFp: String
        try {
            raw.soTimeout = options.handshakeTimeoutMs
            raw.tcpNoDelay = true
            ssl = sslContext.socketFactory.createSocket(raw, raw.inetAddress.hostAddress, raw.port, true) as SSLSocket
            ssl.useClientMode = false
            ssl.needClientAuth = true
            Tls.restrict(ssl)
            ssl.startHandshake()
            peerFp = Tls.peerFingerprint(ssl)
        } catch (e: Exception) {
            options.log("handshake failed: ${e.javaClass.simpleName}")
            closeQuietly(raw)
            return
        }
        // Re-check after the handshake: resumed sessions skip the trust manager.
        val paired = devices.contains(peerFp)
        if (!paired && !pairing.isOpen()) {
            options.log("unknown client after handshake")
            closeQuietly(ssl)
            return
        }
        ssl.soTimeout = options.idleTimeoutMs
        val connection = ServerConnection(
            socket = ssl,
            peerFingerprint = peerFp,
            tvFingerprint = identity.fingerprint,
            initiallyAuthenticated = paired,
            backend = backend,
            pairing = pairing,
            devices = devices,
            scope = scope,
            onAuthenticated = { updateConnected() },
            log = options.log,
        )
        connections.add(connection)
        updateConnected()
        try {
            connection.run()
        } finally {
            connections.remove(connection)
            updateConnected()
        }
    }

    private fun updateConnected() {
        _connected.value = connections.filter { it.authenticated }.map { it.peerFingerprint }.distinct()
    }

    private fun broadcast(event: TvEvent) {
        val envelope = when (event) {
            is TvEvent.InputFocusChanged ->
                EnvelopeCodec.envelope(0, MessageType.EVENT_INPUT_FOCUS, InputFocusBody.serializer(), InputFocusBody(event.focus))
            is TvEvent.ConfigChanged ->
                EnvelopeCodec.envelope(0, MessageType.EVENT_CONFIG_CHANGED, ConfigChangedBody.serializer(), ConfigChangedBody(event.revision))
            is TvEvent.InstallStatusChanged ->
                EnvelopeCodec.envelope(0, MessageType.EVENT_INSTALL_STATUS, InstallStatusBody.serializer(), InstallStatusBody(event.status))
        }
        connections.filter { it.authenticated }.forEach { it.offerEvent(envelope) }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}

internal fun Envelope.encode(): String = EnvelopeCodec.encode(this)

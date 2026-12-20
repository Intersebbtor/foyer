package app.foyer.protocol.client

import app.foyer.protocol.ConfigChangedBody
import app.foyer.protocol.Envelope
import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.ErrorBody
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.Frame
import app.foyer.protocol.FrameReader
import app.foyer.protocol.FrameWriter
import app.foyer.protocol.InputFocusBody
import app.foyer.protocol.InstallStatusBody
import app.foyer.protocol.LinkException
import app.foyer.protocol.MessageType
import app.foyer.protocol.TransferBody
import app.foyer.protocol.TvEvent
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.crypto.PinningTrustManager
import app.foyer.protocol.crypto.Tls
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

/** Raised when the request did not get an answer in time. */
class LinkTimeoutException(message: String) : IOException(message)

/** Raised for transport problems: TV unreachable, connection lost. */
class LinkClosedException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Phone side of one TLS connection: request/response by id, events, icon downloads, keep-alive. */
internal class ClientConnection private constructor(
    private val socket: SSLSocket,
    val tvFingerprint: String,
    private val options: ClientOptions,
    private val onClosed: (String?) -> Unit,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writer = FrameWriter(socket.outputStream)
    private val nextId = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<Envelope>>()
    private val downloadRequests = ConcurrentHashMap<Long, CompletableDeferred<ByteArray>>()
    private val downloads = ConcurrentHashMap<Int, Download>()
    private val closed = AtomicBoolean(false)

    @Volatile
    var closeReason: String? = null
        private set

    private val _events = MutableSharedFlow<TvEvent>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<TvEvent> = _events.asSharedFlow()

    private class Download(val size: Long, val result: CompletableDeferred<ByteArray>) {
        val buffer = ByteArrayOutputStream(size.toInt())
    }

    val isClosed: Boolean get() = closed.get()

    private fun start() {
        scope.launch { readLoop() }
        if (options.keepAliveMs > 0) {
            scope.launch {
                while (isActive) {
                    delay(options.keepAliveMs)
                    try {
                        request(MessageType.PING, EMPTY, options.requestTimeoutMs)
                    } catch (e: IOException) {
                        close("keep-alive failed")
                    } catch (e: LinkException) {
                        // An error reply still proves the link is alive.
                    }
                }
            }
        }
    }

    private fun readLoop() {
        var reason: String? = null
        try {
            val reader = FrameReader(socket.inputStream)
            while (!closed.get()) {
                when (val frame = reader.read()) {
                    null -> {
                        reason = "closed by the TV"
                        break
                    }
                    is Frame.Json -> onEnvelope(EnvelopeCodec.decode(frame.text))
                    is Frame.Binary -> onChunk(frame)
                }
            }
        } catch (e: SSLException) {
            reason = "TLS error: ${e.message}"
        } catch (e: IOException) {
            reason = "connection lost: ${e.message}"
        } catch (e: Exception) {
            reason = "protocol error: ${e.javaClass.simpleName}"
        }
        close(reason)
    }

    private fun onEnvelope(envelope: Envelope) {
        if (envelope.id == 0L) {
            onEvent(envelope)
            return
        }
        if (envelope.type == MessageType.PING) {
            sendQuietly(EnvelopeCodec.empty(envelope.id, MessageType.PING_OK))
            return
        }
        // Prepare the download before the caller wakes up, so no binary frame can be missed.
        val downloadResult = downloadRequests.remove(envelope.id)
        if (downloadResult != null && envelope.type == MessageType.APPS_ICON_OK) {
            val transfer = EnvelopeCodec.body(envelope, TransferBody.serializer())
            if (transfer.size < 0 || transfer.size > options.maxDownloadBytes) {
                downloadResult.completeExceptionally(LinkException(ErrorCode.internal, "image too large"))
            } else if (transfer.size == 0L) {
                downloadResult.complete(ByteArray(0))
            } else {
                downloads[transfer.transferId] = Download(transfer.size, downloadResult)
            }
        }
        pending.remove(envelope.id)?.complete(envelope)
    }

    private fun onEvent(envelope: Envelope) {
        val event = try {
            when (envelope.type) {
                MessageType.EVENT_INPUT_FOCUS ->
                    TvEvent.InputFocusChanged(EnvelopeCodec.body(envelope, InputFocusBody.serializer()).focus)
                MessageType.EVENT_CONFIG_CHANGED ->
                    TvEvent.ConfigChanged(EnvelopeCodec.body(envelope, ConfigChangedBody.serializer()).revision)
                MessageType.EVENT_INSTALL_STATUS ->
                    TvEvent.InstallStatusChanged(EnvelopeCodec.body(envelope, InstallStatusBody.serializer()).status)
                else -> null // unknown event from a newer TV: ignore
            }
        } catch (e: Exception) {
            null
        }
        if (event != null) _events.tryEmit(event)
    }

    private fun onChunk(frame: Frame.Binary) {
        val download = downloads[frame.transferId] ?: return
        if (download.buffer.size() + frame.data.size > download.size) {
            downloads.remove(frame.transferId)
            download.result.completeExceptionally(LinkException(ErrorCode.internal, "image larger than announced"))
            return
        }
        download.buffer.write(frame.data)
        if (download.buffer.size().toLong() == download.size) {
            downloads.remove(frame.transferId)
            download.result.complete(download.buffer.toByteArray())
        }
    }

    /**
     * Sends a request and waits for its response. Error replies throw [LinkException],
     * transport problems [LinkClosedException], missing answers [LinkTimeoutException].
     */
    suspend fun request(
        type: String,
        body: JsonElement,
        timeoutMs: Long = options.requestTimeoutMs,
        download: CompletableDeferred<ByteArray>? = null,
    ): Envelope {
        if (closed.get()) throw LinkClosedException(closeReason ?: "connection closed")
        val id = nextId.getAndIncrement()
        val response = CompletableDeferred<Envelope>()
        pending[id] = response
        if (download != null) downloadRequests[id] = download
        try {
            send(Envelope(id, type, body))
            val envelope = withTimeoutOrNull(timeoutMs) { response.await() }
                ?: throw LinkTimeoutException("no answer to $type")
            if (envelope.type == MessageType.ERROR) {
                val error = runCatching { EnvelopeCodec.body(envelope, ErrorBody.serializer()) }
                    .getOrElse { ErrorBody(ErrorCode.internal, "malformed error") }
                throw LinkException(error.code, error.message)
            }
            return envelope
        } finally {
            pending.remove(id)
            downloadRequests.remove(id)
        }
    }

    /** Fire-and-forget message with id 0. */
    suspend fun notify(type: String, body: JsonElement) = send(Envelope(0, type, body))

    suspend fun send(envelope: Envelope) {
        val text = EnvelopeCodec.encode(envelope)
        withContext(Dispatchers.IO) {
            try {
                writer.writeJson(text)
            } catch (e: IOException) {
                close("write failed: ${e.message}")
                throw LinkClosedException(closeReason ?: "connection closed", e)
            }
        }
    }

    /** Blocking write of one binary frame; call from an IO thread. */
    fun sendChunk(transferId: Int, data: ByteArray, length: Int) {
        try {
            writer.writeBinary(transferId, data, 0, length)
        } catch (e: IOException) {
            close("write failed: ${e.message}")
            throw LinkClosedException(closeReason ?: "connection closed", e)
        }
    }

    private fun sendQuietly(envelope: Envelope) {
        scope.launch { runCatching { send(envelope) } }
    }

    fun close(reason: String? = null) {
        if (!closed.compareAndSet(false, true)) return
        closeReason = reason ?: "closed"
        // TLS close writes close_notify; never do network I/O on the caller's thread,
        // which may be Android's main thread (NetworkOnMainThreadException).
        Thread({
            try {
                socket.close()
            } catch (_: IOException) {
            }
        }, "foyer-close").apply { isDaemon = true }.start()
        val error = LinkClosedException(closeReason!!)
        pending.values.forEach { it.completeExceptionally(error) }
        downloadRequests.values.forEach { it.completeExceptionally(error) }
        downloads.values.forEach { it.result.completeExceptionally(error) }
        scope.cancel()
        onClosed(reason)
    }

    companion object {
        val EMPTY: JsonElement = JsonObject(emptyMap())

        /**
         * Connects and finishes the TLS 1.3 handshake. With [pin] the TV must present that fingerprint;
         * without it (code pairing only) any P-256 key is accepted and returned as [tvFingerprint].
         */
        suspend fun open(
            identity: DeviceIdentity,
            host: String,
            port: Int,
            pin: String?,
            options: ClientOptions,
            onClosed: (String?) -> Unit = {},
        ): ClientConnection = withContext(Dispatchers.IO) {
            val address = try {
                InetAddress.getByName(host)
            } catch (e: IOException) {
                throw LinkClosedException("unknown host", e)
            }
            if (!options.addressFilter(address)) {
                throw LinkException(ErrorCode.denied, "not a home-network address")
            }
            val trustManager = PinningTrustManager(pin)
            // Fresh context per connection: no TLS session is resumed across pins.
            val context = Tls.context(identity, trustManager)
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(address, port), options.connectTimeoutMs)
                val ssl = context.socketFactory.createSocket(raw, address.hostAddress, port, true) as SSLSocket
                ssl.useClientMode = true
                Tls.restrict(ssl)
                ssl.soTimeout = options.handshakeTimeoutMs
                try {
                    ssl.startHandshake()
                } catch (e: IOException) {
                    if (trustManager.pinMismatch) {
                        throw LinkException(ErrorCode.denied, "TV fingerprint does not match")
                    }
                    if (trustManager.seenFingerprint != null) {
                        // TV identity was fine; it refused our certificate (TLS 1.3 alert or reset).
                        throw LinkException(ErrorCode.denied, "TV rejected this phone (not paired?)")
                    }
                    throw e
                }
                ssl.soTimeout = 0
                val fp = Tls.peerFingerprint(ssl)
                if (pin != null && !LinkCrypto.constantTimeEquals(fp, pin)) {
                    throw LinkException(ErrorCode.denied, "TV fingerprint does not match")
                }
                ClientConnection(ssl, fp, options, onClosed).also { it.start() }
            } catch (e: Throwable) {
                try {
                    raw.close()
                } catch (_: IOException) {
                }
                if (e is IOException && e !is LinkClosedException) {
                    throw LinkClosedException("connection failed: ${e.message}", e)
                }
                throw e
            }
        }
    }
}

/** Tunables of the phone client. */
data class ClientOptions(
    val connectTimeoutMs: Int = 5_000,
    val handshakeTimeoutMs: Int = 10_000,
    val requestTimeoutMs: Long = 15_000,
    /** Commit of a large file on the TV may take a while. */
    val fileDoneTimeoutMs: Long = 5 * 60_000,
    /** Ping interval; the TV closes idle connections after 90 s. 0 disables. */
    val keepAliveMs: Long = 25_000,
    val maxDownloadBytes: Long = 16L * 1024 * 1024,
    /** Pointer and scroll messages per second at most. */
    val pointerRateHz: Int = 60,
    val addressFilter: (InetAddress) -> Boolean = app.foyer.protocol.net.PrivateAddresses::isPrivate,
)

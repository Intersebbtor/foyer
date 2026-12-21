package app.foyer.protocol.server

import app.foyer.protocol.AppsBody
import app.foyer.protocol.AppsIconBody
import app.foyer.protocol.ConfigBody
import app.foyer.protocol.Envelope
import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.FileAcceptBody
import app.foyer.protocol.FileDoneBody
import app.foyer.protocol.FileListBody
import app.foyer.protocol.FileInstallBody
import app.foyer.protocol.FileNameBody
import app.foyer.protocol.FileOfferBody
import app.foyer.protocol.FileStoredBody
import app.foyer.protocol.Frame
import app.foyer.protocol.FrameCodec
import app.foyer.protocol.FrameReader
import app.foyer.protocol.FrameWriter
import app.foyer.protocol.FoyerLink
import app.foyer.protocol.HelloBody
import app.foyer.protocol.HelloOkBody
import app.foyer.protocol.InputKeyBody
import app.foyer.protocol.InputPointerBody
import app.foyer.protocol.InputTapBody
import app.foyer.protocol.InputTextBody
import app.foyer.protocol.LinkException
import app.foyer.protocol.MessageType
import app.foyer.protocol.PackageBody
import app.foyer.protocol.PairOkBody
import app.foyer.protocol.PairRequestBody
import app.foyer.protocol.SystemInfoBody
import app.foyer.protocol.TransferBody
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.model.LauncherConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket

/** One phone connection on the TV. Reads frames sequentially; only pair.request runs concurrently. */
internal class ServerConnection(
    private val socket: SSLSocket,
    val peerFingerprint: String,
    private val tvFingerprint: String,
    initiallyAuthenticated: Boolean,
    private val backend: TvBackend,
    private val pairing: PairingController,
    private val devices: PairedDeviceStore,
    private val scope: CoroutineScope,
    private val onAuthenticated: () -> Unit,
    private val log: (String) -> Unit,
) {
    @Volatile
    var authenticated: Boolean = initiallyAuthenticated
        private set

    private val writer = FrameWriter(socket.outputStream)
    private val closed = AtomicBoolean(false)
    private val pairAttempted = AtomicBoolean(false)
    private val nextTransferId = AtomicInteger(1)
    private val incoming = HashMap<Int, IncomingTransfer>()
    private val events = Channel<Envelope>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    @Volatile
    private var pairJob: Job? = null

    private class IncomingTransfer(val sink: FileSink, val size: Long, val sha256: String) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        var failed = false
    }

    suspend fun run() {
        val sender = scope.launch {
            for (event in events) {
                if (!send(event)) break
            }
        }
        try {
            val reader = FrameReader(socket.inputStream)
            while (!closed.get()) {
                when (val frame = reader.read() ?: break) {
                    is Frame.Json -> {
                        val envelope = try {
                            EnvelopeCodec.decode(frame.text)
                        } catch (e: Exception) {
                            log("malformed envelope, closing")
                            break
                        }
                        dispatch(envelope)
                    }
                    is Frame.Binary -> onChunk(frame)
                }
            }
        } catch (e: IOException) {
            if (!closed.get()) log("connection ended: ${e.javaClass.simpleName}")
        } finally {
            sender.cancel()
            close()
            abortTransfers()
        }
    }

    fun offerEvent(envelope: Envelope) {
        events.trySend(envelope)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        events.close()
        pairJob?.cancel()
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    private fun send(envelope: Envelope): Boolean = try {
        writer.writeJson(EnvelopeCodec.encode(envelope))
        true
    } catch (e: IOException) {
        close()
        false
    }

    private fun reply(request: Envelope, type: String) = send(EnvelopeCodec.empty(request.id, type))

    private fun <T> reply(request: Envelope, type: String, serializer: KSerializer<T>, body: T) =
        send(EnvelopeCodec.envelope(request.id, type, serializer, body))

    private fun replyError(request: Envelope, code: ErrorCode, message: String) {
        if (request.id != 0L) send(EnvelopeCodec.error(request.id, code, message))
    }

    private suspend fun dispatch(request: Envelope) {
        try {
            if (!authenticated) {
                dispatchUnauthenticated(request)
            } else {
                dispatchAuthenticated(request)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkException) {
            replyError(request, e.code, e.message ?: "")
        } catch (e: SerializationException) {
            replyError(request, ErrorCode.unsupported, "malformed body")
        } catch (e: IllegalArgumentException) {
            replyError(request, ErrorCode.unsupported, "malformed body")
        } catch (e: SecurityException) {
            replyError(request, ErrorCode.denied, "not allowed on the TV")
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            log("handler ${request.type} failed: ${e.javaClass.simpleName}")
            replyError(request, ErrorCode.internal, "internal error")
        }
    }

    private fun dispatchUnauthenticated(request: Envelope) {
        when (request.type) {
            MessageType.HELLO -> hello(request)
            MessageType.PING -> reply(request, MessageType.PING_OK)
            MessageType.PAIR_REQUEST -> startPairing(request)
            else -> {
                replyError(request, ErrorCode.denied, "not paired")
                close()
            }
        }
    }

    private fun startPairing(request: Envelope) {
        if (!pairAttempted.compareAndSet(false, true)) {
            replyError(request, ErrorCode.busy, "one pairing attempt per connection")
            close()
            return
        }
        val body = EnvelopeCodec.body(request, PairRequestBody.serializer())
        // Runs concurrently: code pairing waits for the TV user, the reader keeps answering pings.
        pairJob = scope.launch { pair(request, body) }
    }

    private suspend fun pair(request: Envelope, body: PairRequestBody) {
        val outcome = try {
            pairing.handle(body.deviceName, body.method, body.proof, tvFingerprint, peerFingerprint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("pairing failed: ${e.javaClass.simpleName}")
            PairOutcome.Denied("internal error")
        }
        when (outcome) {
            is PairOutcome.Paired -> {
                authenticated = true
                onAuthenticated()
                reply(request, MessageType.PAIR_OK, PairOkBody.serializer(), PairOkBody(backend.tvName()))
            }
            is PairOutcome.Denied -> {
                replyError(request, ErrorCode.denied, outcome.reason)
                close()
            }
            PairOutcome.Busy -> {
                replyError(request, ErrorCode.busy, "another phone is pairing")
                close()
            }
        }
    }

    private fun hello(request: Envelope) {
        EnvelopeCodec.body(request, HelloBody.serializer())
        reply(
            request,
            MessageType.HELLO_OK,
            HelloOkBody.serializer(),
            HelloOkBody(FoyerLink.PROTOCOL_VERSION, backend.tvName(), backend.appVersion(), backend.capabilities()),
        )
    }

    private suspend fun dispatchAuthenticated(request: Envelope) {
        // A phone removed on the TV loses access immediately, even on an open connection.
        if (!devices.contains(peerFingerprint)) {
            replyError(request, ErrorCode.denied, "not paired")
            close()
            return
        }
        when (request.type) {
            MessageType.HELLO -> hello(request)
            MessageType.PING -> reply(request, MessageType.PING_OK)
            // The phone forgot this TV, or the user pairs again to be sure: same rules as for a new phone.
            MessageType.PAIR_REQUEST -> startPairing(request)
            MessageType.CONFIG_GET ->
                reply(request, MessageType.CONFIG_OK, ConfigBody.serializer(), ConfigBody(backend.config()))
            MessageType.CONFIG_SET -> {
                EnvelopeCodec.body(request, ConfigBody.serializer()) // rejects a malformed body
                val sent = (request.body as kotlinx.serialization.json.JsonObject).getValue("config")
                val config = ConfigMerge.keepMissing(backend.config(), sent)
                validateConfig(config)
                val stored = backend.replaceConfigIfCurrent(config)
                    ?: throw LinkException(ErrorCode.conflict, "config changed on the TV")
                reply(request, MessageType.CONFIG_OK, ConfigBody.serializer(), ConfigBody(stored))
            }
            MessageType.APPS_LIST -> reply(request, MessageType.APPS_OK, AppsBody.serializer(), AppsBody(backend.apps()))
            MessageType.APPS_ICON -> appIcon(request)
            MessageType.APPS_LAUNCH -> {
                val body = EnvelopeCodec.body(request, PackageBody.serializer())
                if (!backend.launchApp(body.packageName)) throw LinkException(ErrorCode.not_found, "app not found")
                reply(request, MessageType.OK)
            }
            MessageType.INPUT_TEXT -> {
                val body = EnvelopeCodec.body(request, InputTextBody.serializer())
                backend.inputText(body.text, body.action)
                reply(request, MessageType.OK)
            }
            MessageType.INPUT_KEY -> {
                backend.inputKey(EnvelopeCodec.body(request, InputKeyBody.serializer()).key)
                reply(request, MessageType.OK)
            }
            MessageType.INPUT_POINTER -> {
                val body = EnvelopeCodec.body(request, InputPointerBody.serializer())
                if (body.dx.isFinite() && body.dy.isFinite()) backend.movePointer(body.dx, body.dy)
            }
            MessageType.INPUT_SCROLL -> {
                val body = EnvelopeCodec.body(request, InputPointerBody.serializer())
                if (body.dx.isFinite() && body.dy.isFinite()) backend.scroll(body.dx, body.dy)
            }
            MessageType.INPUT_TAP -> {
                backend.tap(EnvelopeCodec.body(request, InputTapBody.serializer()).long)
                reply(request, MessageType.OK)
            }
            MessageType.FILE_OFFER -> fileOffer(request)
            MessageType.FILE_DONE -> fileDone(request)
            MessageType.FILE_LIST -> reply(request, MessageType.FILE_LIST_OK, FileListBody.serializer(), FileListBody(backend.files()))
            MessageType.FILE_DELETE -> {
                val name = safeName(EnvelopeCodec.body(request, FileNameBody.serializer()).name)
                if (!backend.deleteFile(name)) throw LinkException(ErrorCode.not_found, "file not found")
                reply(request, MessageType.OK)
            }
            MessageType.FILE_INSTALL -> {
                val body = EnvelopeCodec.body(request, FileInstallBody.serializer())
                val name = safeName(body.name)
                if (!backend.installFile(name, body.whenVisible)) throw LinkException(ErrorCode.not_found, "apk not found")
                reply(request, MessageType.OK)
            }
            MessageType.FILE_OPEN -> {
                val name = safeName(EnvelopeCodec.body(request, FileNameBody.serializer()).name)
                if (!backend.openFile(name)) throw LinkException(ErrorCode.not_found, "file not found")
                reply(request, MessageType.OK)
            }
            MessageType.SYSTEM_INFO ->
                reply(request, MessageType.SYSTEM_INFO_OK, SystemInfoBody.serializer(), SystemInfoBody(backend.systemInfo()))
            else -> {
                // Extension hook (integration: stremio.* routes through TvBackend.handleExtension).
                val response = if (request.id != 0L) backend.handleExtension(request.type, request.body) else null
                if (response == null) {
                    replyError(request, ErrorCode.unsupported, "unknown type")
                } else {
                    send(Envelope(request.id, response.type, response.body))
                }
            }
        }
    }

    private suspend fun appIcon(request: Envelope) {
        val body = EnvelopeCodec.body(request, AppsIconBody.serializer())
        val png = backend.appImage(body.packageName, body.kind)
            ?: throw LinkException(ErrorCode.not_found, "no image")
        if (png.size > MAX_ICON_BYTES) throw LinkException(ErrorCode.internal, "image too large")
        val transferId = nextTransferId.getAndIncrement()
        if (!reply(request, MessageType.APPS_ICON_OK, TransferBody.serializer(), TransferBody(transferId, png.size.toLong()))) return
        var offset = 0
        while (offset < png.size) {
            val n = minOf(FrameCodec.MAX_CHUNK_BYTES, png.size - offset)
            writer.writeBinary(transferId, png, offset, n)
            offset += n
        }
    }

    private suspend fun fileOffer(request: Envelope) {
        val body = EnvelopeCodec.body(request, FileOfferBody.serializer())
        val name = safeName(body.name)
        if (body.size < 0 || body.size > MAX_FILE_BYTES) throw LinkException(ErrorCode.denied, "invalid size")
        if (body.mime.length > 255 || body.mime.any { it.isISOControl() }) throw LinkException(ErrorCode.denied, "invalid mime type")
        val sha = body.sha256.lowercase()
        if (!SHA256_HEX.matches(sha)) throw LinkException(ErrorCode.denied, "invalid sha256")
        if (incoming.size >= MAX_PARALLEL_TRANSFERS) throw LinkException(ErrorCode.busy, "too many transfers")
        val sink = backend.beginFile(name, body.size, body.mime, body.target)
        val transferId = nextTransferId.getAndIncrement()
        incoming[transferId] = IncomingTransfer(sink, body.size, sha)
        reply(request, MessageType.FILE_ACCEPT, FileAcceptBody.serializer(), FileAcceptBody(transferId))
    }

    private suspend fun onChunk(frame: Frame.Binary) {
        val transfer = incoming[frame.transferId] ?: return // unknown or aborted transfer: ignore
        if (transfer.failed) return
        if (transfer.received + frame.data.size > transfer.size) {
            transfer.failed = true
            transfer.sink.abort()
            return
        }
        try {
            transfer.sink.output.write(frame.data)
        } catch (e: IOException) {
            log("file write failed: ${e.javaClass.simpleName}")
            transfer.failed = true
            transfer.sink.abort()
            return
        }
        transfer.digest.update(frame.data)
        transfer.received += frame.data.size
    }

    private suspend fun fileDone(request: Envelope) {
        val transferId = EnvelopeCodec.body(request, FileDoneBody.serializer()).transferId
        val transfer = incoming.remove(transferId) ?: throw LinkException(ErrorCode.not_found, "unknown transfer")
        if (transfer.failed) throw LinkException(ErrorCode.checksum, "transfer failed")
        if (transfer.received != transfer.size) {
            transfer.sink.abort()
            throw LinkException(ErrorCode.checksum, "size mismatch")
        }
        val actual = LinkCrypto.hex(transfer.digest.digest())
        if (!LinkCrypto.constantTimeEquals(actual, transfer.sha256)) {
            transfer.sink.abort()
            throw LinkException(ErrorCode.checksum, "checksum mismatch")
        }
        val stored = try {
            transfer.sink.commit(actual)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("commit failed: ${e.javaClass.simpleName}")
            runCatching { transfer.sink.abort() }
            throw LinkException(ErrorCode.internal, "could not store file")
        }
        reply(request, MessageType.FILE_STORED, FileStoredBody.serializer(), FileStoredBody(stored))
    }

    private suspend fun abortTransfers() {
        val open = incoming.values.toList()
        incoming.clear()
        open.forEach { runCatching { it.sink.abort() } }
    }

    private fun validateConfig(config: LauncherConfig) {
        config.wallpaper.imageName?.let { safeName(it) }
        if (!COLOR.matches(config.accentColor)) throw LinkException(ErrorCode.denied, "invalid accent color")
        if (!config.wallpaper.dim.isFinite() || config.wallpaper.dim !in 0f..1f) throw LinkException(ErrorCode.denied, "invalid dim")
    }

    companion object {
        const val MAX_FILE_BYTES = 16L * 1024 * 1024 * 1024
        const val MAX_ICON_BYTES = 8 * 1024 * 1024
        const val MAX_PARALLEL_TRANSFERS = 2
        private val SHA256_HEX = Regex("^[0-9a-f]{64}$")
        private val COLOR = Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$")

        /** Rejects path tricks in file names sent by the phone. */
        fun safeName(name: String): String {
            val ok = name.isNotBlank() && name.length <= 255 &&
                name != "." && name != ".." && !name.startsWith('.') &&
                name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() }
            if (!ok) throw LinkException(ErrorCode.denied, "invalid file name")
            return name
        }
    }
}

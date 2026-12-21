package app.foyer.companion.setup

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Setup failures the wizard explains in plain words. */
class AdbException(val reason: Reason, message: String) : IOException(message) {
    enum class Reason {
        /** The TV user declined or did not answer the "Allow debugging?" dialog. */
        NOT_ALLOWED,
        /** The TV only offers "Wireless debugging" with a pairing code (TLS). */
        NEEDS_TLS,
        PROTOCOL,
    }
}

/**
 * A minimal adb client: connects to a TV's network debugging port and runs commands, one at a time.
 *
 * Own implementation of the public adb protocol, so that setting up a TV needs neither a computer nor a
 * third-party library. Blocking; call it from an IO thread. [close] from another thread aborts any call.
 */
class AdbConnection private constructor(
    private val socket: Socket,
    private val input: DataInputStream,
    private val output: OutputStream,
) : Closeable {
    private var maxPayload = 4096
    private var nextLocalId = 1

    /** Model name from the TV's banner, for example "SHIELD Android TV". */
    var model: String = ""
        private set

    private class Packet(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun send(command: Int, arg0: Int, arg1: Int, data: ByteArray = EMPTY, length: Int = data.size) {
        var sum = 0
        for (i in 0 until length) sum += data[i].toInt() and 0xFF
        val packet = ByteBuffer.allocate(HEADER + length).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(length).putInt(sum).putInt(command.inv())
            .put(data, 0, length)
        output.write(packet.array())
        output.flush()
    }

    private fun receive(): Packet {
        val raw = ByteArray(HEADER)
        input.readFully(raw)
        val h = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        val command = h.int; val arg0 = h.int; val arg1 = h.int; val length = h.int
        h.int // checksum: not sent by newer adbd versions, TCP already checks
        if (h.int != command.inv() || length !in 0..MAX_PAYLOAD) throw AdbException(AdbException.Reason.PROTOCOL, "not an adb device")
        return Packet(command, arg0, arg1, ByteArray(length).also(input::readFully))
    }

    private fun handshake(key: AdbKey, name: String, onWaitingForUser: () -> Unit) {
        send(CNXN, VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray())
        var signed = false
        var asked = false
        while (true) {
            val p = try {
                receive()
            } catch (e: IOException) {
                if (asked && (e is SocketTimeoutException || e is EOFException || (e is SocketException && !socket.isClosed))) {
                    throw AdbException(AdbException.Reason.NOT_ALLOWED, "not allowed on the TV")
                }
                throw e
            }
            when (p.command) {
                CNXN -> {
                    maxPayload = p.arg1.coerceIn(4096, MAX_PAYLOAD)
                    model = Regex("ro\\.product\\.model=([^;]*)").find(p.data.toString(Charsets.UTF_8))?.groupValues?.get(1).orEmpty().trim()
                    return
                }
                STLS -> throw AdbException(AdbException.Reason.NEEDS_TLS, "TV asks for TLS")
                AUTH -> when {
                    p.arg0 != AUTH_TOKEN || asked -> {}
                    !signed -> { send(AUTH, AUTH_SIGNATURE, 0, key.sign(p.data)); signed = true }
                    else -> {
                        // Unknown key: the TV now shows its "Allow debugging?" dialog.
                        asked = true
                        socket.soTimeout = USER_TIMEOUT_MS
                        send(AUTH, AUTH_PUBLIC_KEY, 0, key.publicKeyMessage(name))
                        onWaitingForUser()
                    }
                }
            }
        }
    }

    /**
     * Runs [command] on the TV, feeds it [stdin] and returns everything it prints.
     * Throws if the TV refuses the command or the connection breaks.
     */
    fun exec(command: String, stdin: InputStream? = null, timeoutMs: Int = 30_000, onSent: (Long) -> Unit = {}): String {
        socket.soTimeout = timeoutMs
        val local = nextLocalId++
        send(OPEN, local, 0, "exec:$command\u0000".toByteArray())
        val out = ByteArrayOutputStream()
        var remote = 0
        var closed = false

        /** Handles one packet; true if it was the TV's "go on". */
        fun step(): Boolean {
            val p = receive()
            if (p.arg1 != local) return false // late packet of an earlier command
            when (p.command) {
                OKAY -> { remote = p.arg0; return true }
                WRTE -> { out.write(p.data); send(OKAY, local, p.arg0) }
                CLSE -> { closed = true; if (remote != 0) send(CLSE, local, remote) }
            }
            return false
        }
        while (!closed && !step()) { /* wait for the stream to open */ }
        if (remote == 0) throw AdbException(AdbException.Reason.PROTOCOL, "TV refused: ${command.substringBefore(' ')}")

        if (stdin != null) {
            val buffer = ByteArray(minOf(maxPayload, CHUNK))
            var sent = 0L
            while (!closed) {
                val n = stdin.read(buffer)
                if (n < 0) break
                send(WRTE, local, remote, buffer, n)
                while (!closed && !step()) { /* wait for OKAY */ }
                sent += n
                onSent(sent)
            }
        }
        while (!closed) step()
        return out.toString(Charsets.UTF_8.name())
    }

    override fun close() { runCatching { socket.close() } }

    companion object {
        const val PORT = 5555
        private const val HEADER = 24
        private const val VERSION = 0x01000000
        private const val MAX_PAYLOAD = 256 * 1024
        private const val CHUNK = 64 * 1024
        private const val CNXN = 0x4e584e43
        private const val AUTH = 0x48545541
        private const val OPEN = 0x4e45504f
        private const val OKAY = 0x59414b4f
        private const val CLSE = 0x45534c43
        private const val WRTE = 0x45545257
        private const val STLS = 0x534c5453
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_PUBLIC_KEY = 3
        private const val USER_TIMEOUT_MS = 120_000
        private val EMPTY = ByteArray(0)

        /**
         * [onSocket] receives the socket before anything blocks, so the caller can cancel by closing it.
         * [onWaitingForUser] fires when the TV shows its "Allow debugging?" dialog.
         */
        fun open(
            host: String, port: Int, key: AdbKey, name: String,
            onSocket: (Closeable) -> Unit = {}, onWaitingForUser: () -> Unit = {},
        ): AdbConnection {
            val socket = Socket()
            onSocket(socket)
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), 5_000)
                socket.soTimeout = 15_000
                return AdbConnection(socket, DataInputStream(socket.getInputStream().buffered()), socket.getOutputStream())
                    .apply { handshake(key, name, onWaitingForUser) }
            } catch (e: Throwable) {
                runCatching { socket.close() }
                throw e
            }
        }
    }
}

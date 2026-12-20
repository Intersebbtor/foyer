package app.foyer.protocol

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** One frame on the TLS stream, see docs/PROTOCOL.md §3. */
sealed interface Frame {
    class Json(val text: String) : Frame

    /** [data] holds exactly the payload bytes (no transferId prefix). */
    class Binary(val transferId: Int, val data: ByteArray) : Frame
}

/** Thrown when the peer violates the framing rules. The connection must be closed. */
class FrameException(message: String) : IOException(message)

/** Frame encoding with the limits from PROTOCOL.md: JSON ≤ 1 MiB, binary data ≤ 64 KiB. */
object FrameCodec {
    const val MAX_JSON_BYTES = FoyerLink.MAX_JSON_FRAME_BYTES
    const val MAX_CHUNK_BYTES = FoyerLink.MAX_CHUNK_BYTES

    fun encodeJson(text: String): ByteArray {
        val payload = text.toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_JSON_BYTES) throw FrameException("JSON frame too large: ${payload.size}")
        val out = ByteArray(5 + payload.size)
        writeHeader(out, 1 + payload.size, FoyerLink.FRAME_TYPE_JSON)
        payload.copyInto(out, 5)
        return out
    }

    fun encodeBinary(transferId: Int, data: ByteArray, offset: Int = 0, length: Int = data.size): ByteArray {
        if (length > MAX_CHUNK_BYTES) throw FrameException("chunk too large: $length")
        val out = ByteArray(9 + length)
        writeHeader(out, 1 + 4 + length, FoyerLink.FRAME_TYPE_BINARY)
        writeInt(out, 5, transferId)
        System.arraycopy(data, offset, out, 9, length)
        return out
    }

    private fun writeHeader(out: ByteArray, length: Int, type: Byte) {
        writeInt(out, 0, length)
        out[4] = type
    }

    private fun writeInt(out: ByteArray, at: Int, value: Int) {
        out[at] = (value ushr 24).toByte()
        out[at + 1] = (value ushr 16).toByte()
        out[at + 2] = (value ushr 8).toByte()
        out[at + 3] = value.toByte()
    }
}

/** Thread-safe frame writer. Every frame is written and flushed atomically. */
class FrameWriter(output: OutputStream) {
    private val out = BufferedOutputStream(output, 16 * 1024)

    fun writeJson(text: String) = write(FrameCodec.encodeJson(text))

    fun writeBinary(transferId: Int, data: ByteArray, offset: Int = 0, length: Int = data.size) =
        write(FrameCodec.encodeBinary(transferId, data, offset, length))

    private fun write(frame: ByteArray) = synchronized(this) {
        out.write(frame)
        out.flush()
    }
}

/** Single-reader frame parser. Validates lengths before allocating. */
class FrameReader(input: InputStream) {
    private val input = DataInputStream(BufferedInputStream(input, 16 * 1024))

    /** Next frame, or null on a clean end of stream at a frame boundary. A truncated frame throws [java.io.EOFException]. */
    fun read(): Frame? {
        val first = input.read()
        if (first < 0) return null
        val length = (first shl 24) or (input.readUnsignedByte() shl 16) or
            (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
        if (length < 1) throw FrameException("empty frame")
        return when (val type = input.readByte()) {
            FoyerLink.FRAME_TYPE_JSON -> {
                val size = length - 1
                if (size > FrameCodec.MAX_JSON_BYTES) throw FrameException("JSON frame too large: $size")
                val payload = ByteArray(size)
                input.readFully(payload)
                Frame.Json(decodeUtf8Strict(payload))
            }
            FoyerLink.FRAME_TYPE_BINARY -> {
                val size = length - 1 - 4
                if (size < 0) throw FrameException("binary frame without transferId")
                if (size > FrameCodec.MAX_CHUNK_BYTES) throw FrameException("chunk too large: $size")
                val transferId = input.readInt()
                val data = ByteArray(size)
                input.readFully(data)
                Frame.Binary(transferId, data)
            }
            else -> throw FrameException("unknown frame type $type")
        }
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        throw FrameException("JSON frame is not valid UTF-8")
    }
}

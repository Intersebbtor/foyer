package app.foyer.protocol.crypto

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Minimal DER encoder, just enough to build a self-signed X.509 v3 certificate.
 * Only definite-length, primitive and constructed encodings as required by DER (X.690 §10).
 */
internal object Der {
    private const val TAG_BOOLEAN = 0x01
    private const val TAG_INTEGER = 0x02
    private const val TAG_BIT_STRING = 0x03
    private const val TAG_OCTET_STRING = 0x04
    private const val TAG_OID = 0x06
    private const val TAG_UTF8_STRING = 0x0C
    private const val TAG_UTC_TIME = 0x17
    private const val TAG_GENERALIZED_TIME = 0x18
    private const val TAG_SEQUENCE = 0x30
    private const val TAG_SET = 0x31

    private val UTC_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'").withZone(ZoneOffset.UTC)
    private val GENERALIZED_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'").withZone(ZoneOffset.UTC)

    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 6)
        out.write(tag)
        writeLength(out, content.size)
        out.write(content)
        return out.toByteArray()
    }

    private fun writeLength(out: ByteArrayOutputStream, length: Int) {
        require(length >= 0)
        if (length < 0x80) {
            out.write(length)
            return
        }
        var bytes = 0
        var rest = length
        while (rest > 0) {
            bytes++
            rest = rest ushr 8
        }
        out.write(0x80 or bytes)
        for (i in bytes - 1 downTo 0) out.write((length ushr (8 * i)) and 0xFF)
    }

    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val out = ByteArrayOutputStream(parts.sumOf { it.size })
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    fun sequence(vararg parts: ByteArray): ByteArray = tlv(TAG_SEQUENCE, concat(parts))

    fun set(vararg parts: ByteArray): ByteArray = tlv(TAG_SET, concat(parts))

    /** Context-specific, constructed, explicit tag [n] (e.g. `[0] EXPLICIT`). */
    fun explicit(n: Int, content: ByteArray): ByteArray {
        require(n in 0..30)
        return tlv(0xA0 or n, content)
    }

    fun integer(value: BigInteger): ByteArray = tlv(TAG_INTEGER, value.toByteArray())

    fun integer(value: Long): ByteArray = integer(BigInteger.valueOf(value))

    fun boolean(value: Boolean): ByteArray = tlv(TAG_BOOLEAN, byteArrayOf(if (value) 0xFF.toByte() else 0))

    /** BIT STRING with zero unused bits. */
    fun bitString(bytes: ByteArray): ByteArray = tlv(TAG_BIT_STRING, byteArrayOf(0) + bytes)

    /** BIT STRING for named bit lists (e.g. KeyUsage), trailing zero bits removed as DER requires. */
    fun namedBits(vararg bitIndexes: Int): ByteArray {
        val maxBit = bitIndexes.maxOrNull() ?: return tlv(TAG_BIT_STRING, byteArrayOf(0))
        val bytes = ByteArray(maxBit / 8 + 1)
        bitIndexes.forEach { bytes[it / 8] = (bytes[it / 8].toInt() or (0x80 ushr (it % 8))).toByte() }
        val unusedBits = 7 - (maxBit % 8)
        return tlv(TAG_BIT_STRING, byteArrayOf(unusedBits.toByte()) + bytes)
    }

    fun octetString(bytes: ByteArray): ByteArray = tlv(TAG_OCTET_STRING, bytes)

    fun utf8String(value: String): ByteArray = tlv(TAG_UTF8_STRING, value.toByteArray(Charsets.UTF_8))

    fun oid(dotted: String): ByteArray {
        val arcs = dotted.split('.').map { it.toLong() }
        require(arcs.size >= 2 && arcs[0] in 0..2 && arcs.all { it >= 0 })
        val out = ByteArrayOutputStream()
        writeBase128(out, arcs[0] * 40 + arcs[1])
        for (i in 2 until arcs.size) writeBase128(out, arcs[i])
        return tlv(TAG_OID, out.toByteArray())
    }

    private fun writeBase128(out: ByteArrayOutputStream, value: Long) {
        var groups = 1
        var rest = value ushr 7
        while (rest > 0) {
            groups++
            rest = rest ushr 7
        }
        for (i in groups - 1 downTo 0) {
            val group = ((value ushr (7 * i)) and 0x7F).toInt()
            out.write(if (i > 0) group or 0x80 else group)
        }
    }

    /** RFC 5280 §4.1.2.5: UTCTime through 2049, GeneralizedTime from 2050 on. */
    fun time(instant: Instant): ByteArray {
        val year = instant.atZone(ZoneOffset.UTC).year
        return if (year < 2050) {
            tlv(TAG_UTC_TIME, UTC_TIME.format(instant).toByteArray(Charsets.US_ASCII))
        } else {
            tlv(TAG_GENERALIZED_TIME, GENERALIZED_TIME.format(instant).toByteArray(Charsets.US_ASCII))
        }
    }
}

package app.foyer.protocol

import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.net.PrivateAddresses
import kotlinx.serialization.json.JsonObject
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.net.InetAddress
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodecTest {
    private val fp = DeviceIdentity.generate("tv").fingerprint
    private val secret = LinkCrypto.base64Url(ByteArray(16) { 7 })

    @Test
    fun pairingUriRoundTrip() {
        val uri = PairingUri("Wohnzimmer & Küche", "192.168.1.20", 47555, fp, secret)
        val text = PairingUriCodec.build(uri)
        assertTrue(text.startsWith("foyer://pair?v=1&n=Wohnzimmer%20%26%20K%C3%BCche&h=192.168.1.20&p=47555&fp="))
        assertEquals(uri, PairingUriCodec.parse(text))
        assertEquals(uri, PairingUri.parse(text))
        val v6 = uri.copy(host = "fe80::1%wlan0")
        assertEquals(v6, PairingUriCodec.parse(PairingUriCodec.build(v6)))
    }

    @Test
    fun pairingUriRejectsBadInput() {
        val good = PairingUriCodec.build(PairingUri("TV", "10.0.0.2", 47555, fp, secret))
        assertTrue(PairingUriCodec.parse(good) != null)
        val bad = listOf(
            good.replace("v=1", "v=2"),
            good.replace("foyer://", "https://"),
            good.replace("p=47555", "p=0"),
            good.replace("p=47555", "p=70000"),
            good.replace("p=47555", "p=abc"),
            good.replace("fp=$fp", "fp=${fp.dropLast(1)}"),
            good.replace("fp=$fp", "fp=${fp.dropLast(1)}+"),
            good.replace("s=$secret", "s=${LinkCrypto.base64Url(ByteArray(15))}"),
            good.replace("h=10.0.0.2", "h=10.0.0.2/evil"),
            good.replace("h=10.0.0.2", "h="),
            good.replace("n=TV", "n=%00"),
            good + "&p=1",
            good.replace("&s=$secret", ""),
            "foyer://pair?" + "x".repeat(2000),
            "garbage",
        )
        bad.forEach { assertNull(PairingUriCodec.parse(it), it) }
    }

    @Test
    fun frameRoundTrip() {
        val out = ByteArrayOutputStream()
        val writer = FrameWriter(out)
        writer.writeJson("""{"a":"ä"}""")
        writer.writeBinary(42, ByteArray(FrameCodec.MAX_CHUNK_BYTES) { 3 })
        writer.writeBinary(7, byteArrayOf())
        val bytes = out.toByteArray()
        assertContentEquals(byteArrayOf(0, 0, 0, 11, 0), bytes.copyOfRange(0, 5), "length counts type + payload")
        val reader = FrameReader(ByteArrayInputStream(bytes))
        assertEquals("""{"a":"ä"}""", (reader.read() as Frame.Json).text)
        val chunk = reader.read() as Frame.Binary
        assertEquals(42, chunk.transferId)
        assertEquals(FrameCodec.MAX_CHUNK_BYTES, chunk.data.size)
        assertEquals(0, (reader.read() as Frame.Binary).data.size)
        assertNull(reader.read())
    }

    @Test
    fun frameLimits() {
        assertFailsWith<FrameException> { FrameCodec.encodeJson("x".repeat(FrameCodec.MAX_JSON_BYTES + 1)) }
        FrameCodec.encodeJson("x".repeat(FrameCodec.MAX_JSON_BYTES))
        assertFailsWith<FrameException> { FrameCodec.encodeBinary(1, ByteArray(FrameCodec.MAX_CHUNK_BYTES + 1)) }

        fun read(vararg bytes: Int) = FrameReader(ByteArrayInputStream(ByteArray(bytes.size) { bytes[it].toByte() })).read()
        // Announced JSON size above 1 MiB is rejected before allocation.
        assertFailsWith<FrameException> { read(0x00, 0x10, 0x00, 0x02, 0) }
        // Chunk data above 64 KiB.
        assertFailsWith<FrameException> { read(0x00, 0x01, 0x00, 0x06, 1) }
        // Negative/huge length.
        assertFailsWith<FrameException> { read(0xFF, 0xFF, 0xFF, 0xFF, 0) }
        assertFailsWith<FrameException> { read(0, 0, 0, 0) }
        // Unknown frame type.
        assertFailsWith<FrameException> { read(0, 0, 0, 1, 9) }
        // Binary without transferId.
        assertFailsWith<FrameException> { read(0, 0, 0, 3, 1, 0, 0) }
        // Truncated payload.
        assertFailsWith<EOFException> { read(0, 0, 0, 5, 0, 1) }
        // Invalid UTF-8.
        assertFailsWith<FrameException> { read(0, 0, 0, 2, 0, 0xC3) }
    }

    @Test
    fun envelopeRoundTrip() {
        val config = LauncherConfig(revision = 4, showClock = false)
        val envelope = EnvelopeCodec.envelope(9, MessageType.CONFIG_SET, ConfigBody(config))
        val decoded = EnvelopeCodec.decode(EnvelopeCodec.encode(envelope))
        assertEquals(9, decoded.id)
        assertEquals(MessageType.CONFIG_SET, decoded.type)
        assertEquals(config, EnvelopeCodec.body<ConfigBody>(decoded).config)

        val error = EnvelopeCodec.decode(EnvelopeCodec.encode(EnvelopeCodec.error(3, ErrorCode.conflict, "x")))
        assertEquals(ErrorBody(ErrorCode.conflict, "x"), EnvelopeCodec.body<ErrorBody>(error))

        val noBody = EnvelopeCodec.decode("""{"id":1,"type":"ping"}""")
        assertIs<JsonObject>(noBody.body)
        // Unknown keys from newer peers are ignored.
        val future = EnvelopeCodec.decode("""{"id":1,"type":"hello","body":{"protocolVersion":1,"deviceName":"a","appVersion":"1","extra":true},"x":1}""")
        assertEquals("a", EnvelopeCodec.body<HelloBody>(future).deviceName)
        assertFailsWith<Exception> { EnvelopeCodec.decode("""{"type":"ping"}""") }
        assertFailsWith<Exception> { EnvelopeCodec.body<InputKeyBody>(EnvelopeCodec.decode("""{"id":1,"type":"input.key","body":{"key":"NOPE"}}""")) }
    }

    @Test
    fun privateAddresses() {
        val allowed = listOf(
            "10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.254", "192.168.1.20", "169.254.1.1",
            "127.0.0.1", "127.8.8.8", "::1", "fe80::1", "febf::1", "fc00::1", "fd12:3456::1", "::ffff:192.168.1.2",
        )
        val rejected = listOf(
            "8.8.8.8", "172.15.255.255", "172.32.0.1", "192.169.0.1", "100.64.0.1", "0.0.0.0", "255.255.255.255",
            "224.0.0.251", "1.1.1.1", "2001:4860:4860::8888", "fec0::1", "::", "::ffff:8.8.8.8", "ff02::fb",
        )
        allowed.forEach { assertTrue(PrivateAddresses.isPrivate(InetAddress.getByName(it)), it) }
        rejected.forEach { assertFalse(PrivateAddresses.isPrivate(InetAddress.getByName(it)), it) }
    }
}

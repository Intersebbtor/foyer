package app.foyer.protocol

import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.PinningTrustManager
import app.foyer.protocol.crypto.Tls
import app.foyer.protocol.server.PairOutcome
import app.foyer.protocol.server.PairingState
import app.foyer.protocol.crypto.LinkCrypto
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.security.SecureRandom
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Raw JSSE clients that try to get around the TLS policy of the TV server. */
class TlsPolicyTest {
    private val rig = TestRig()

    @After
    fun tearDown() = rig.close()

    private fun rawSocket(context: SSLContext, protocols: Array<String>): SSLSocket {
        val socket = context.socketFactory.createSocket("127.0.0.1", rig.port) as SSLSocket
        socket.enabledProtocols = protocols
        socket.soTimeout = 5_000
        return socket
    }

    /** Handshake and one read; any failure means the server refused us. */
    private fun handshakeAndRead(socket: SSLSocket) {
        socket.use {
            it.startHandshake()
            it.outputStream.write(FrameCodec.encodeJson("""{"id":1,"type":"ping"}"""))
            it.outputStream.flush()
            if (it.inputStream.read() < 0) throw IOException("closed by server")
        }
    }

    @Test
    fun tls12IsRefused() {
        rig.pairing.open()
        val context = Tls.context(DeviceIdentity.generate("p"), PinningTrustManager(rig.tvIdentity.fingerprint))
        assertFailsWith<IOException> { handshakeAndRead(rawSocket(context, arrayOf("TLSv1.2"))) }
    }

    @Test
    fun clientWithoutCertificateIsRefused() {
        rig.pairing.open()
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(PinningTrustManager(rig.tvIdentity.fingerprint)), SecureRandom())
        assertFailsWith<IOException> { handshakeAndRead(rawSocket(context, arrayOf("TLSv1.3"))) }
    }

    @Test
    fun pairedClientPassesRawPolicy() {
        val phone = DeviceIdentity.generate("p")
        rig.devices.add("Pixel", phone.fingerprint)
        val context = Tls.context(phone, PinningTrustManager(rig.tvIdentity.fingerprint))
        handshakeAndRead(rawSocket(context, arrayOf("TLSv1.3"))) // gets a ping.ok frame
    }

    @Test
    fun serverCertificateIsTheTvIdentity() {
        val phone = DeviceIdentity.generate("p")
        rig.devices.add("Pixel", phone.fingerprint)
        val trust = PinningTrustManager(null)
        val socket = rawSocket(Tls.context(phone, trust), arrayOf("TLSv1.3"))
        socket.use {
            it.startHandshake()
            assertEquals("TLSv1.3", it.session.protocol)
            assertEquals(rig.tvIdentity.fingerprint, Tls.peerFingerprint(it))
            assertEquals(rig.tvIdentity.fingerprint, trust.seenFingerprint)
        }
    }

    @Test
    fun secondPhoneIsBusyWhileFirstWaitsForConfirmation() = runBlocking<Unit> {
        rig.pairing.open()
        val code = rig.openState().code
        val tvFp = rig.tvIdentity.fingerprint
        val first = DeviceIdentity.generate("a").fingerprint
        val second = DeviceIdentity.generate("b").fingerprint
        val waiting = async {
            rig.pairing.handle("A", PairMethod.code, LinkCrypto.codeProof(code, tvFp, first), tvFp, first)
        }
        withTimeout(2_000) { rig.pairing.state.first { (it as? PairingState.Open)?.pending != null } }
        val busy = rig.pairing.handle("B", PairMethod.code, LinkCrypto.codeProof(code, tvFp, second), tvFp, second)
        assertIs<PairOutcome.Busy>(busy)
        rig.pairing.confirm(true)
        val outcome = waiting.await()
        assertIs<PairOutcome.Paired>(outcome)
        assertEquals(first, outcome.peer.fingerprint)
        assertTrue(rig.devices.contains(first))
    }

    @Test
    fun reopeningWindowCancelsPendingConfirmation() = runBlocking<Unit> {
        rig.pairing.open()
        val code = rig.openState().code
        val tvFp = rig.tvIdentity.fingerprint
        val phone = DeviceIdentity.generate("a").fingerprint
        val waiting = async { rig.pairing.handle("A", PairMethod.code, LinkCrypto.codeProof(code, tvFp, phone), tvFp, phone) }
        withTimeout(2_000) { rig.pairing.state.first { (it as? PairingState.Open)?.pending != null } }
        rig.pairing.open()
        assertIs<PairOutcome.Denied>(waiting.await())
        rig.pairing.confirm(true) // late confirmation has no effect
        assertTrue(rig.devices.devices.value.isEmpty())
    }
}

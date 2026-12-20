package app.foyer.protocol

import app.foyer.protocol.crypto.Der
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CryptoTest {
    @Test
    fun derPrimitives() {
        assertContentEquals(byteArrayOf(0x02, 0x01, 0x00), Der.integer(0))
        assertContentEquals(byteArrayOf(0x02, 0x02, 0x00, 0x80.toByte()), Der.integer(128), "positive needs leading zero")
        assertContentEquals(byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03), Der.oid("2.5.4.3"))
        assertContentEquals(
            byteArrayOf(0x06, 0x08, 0x2A, 0x86.toByte(), 0x48, 0xCE.toByte(), 0x3D, 0x04, 0x03, 0x02),
            Der.oid("1.2.840.10045.4.3.2"),
        )
        val long = Der.octetString(ByteArray(300))
        assertContentEquals(byteArrayOf(0x04, 0x82.toByte(), 0x01, 0x2C), long.copyOfRange(0, 4), "long-form length")
        assertContentEquals(byteArrayOf(0x03, 0x02, 0x07, 0x80.toByte()), Der.namedBits(0), "KeyUsage digitalSignature")
        assertEquals("170d3236303130313030303030305a", LinkCrypto.hex(Der.time(Instant.parse("2026-01-01T00:00:00Z"))))
        assertEquals(0x18, Der.time(Instant.parse("2050-01-01T00:00:00Z"))[0].toInt(), "GeneralizedTime from 2050")
    }

    @Test
    fun selfSignedCertificateIsValidX509v3() {
        val identity = DeviceIdentity.generate("Foyer TV")
        val cert = identity.certificate
        cert.verify(cert.publicKey) // self-signature
        cert.checkValidity()
        assertEquals(3, cert.version)
        assertEquals("SHA256withECDSA", cert.sigAlgName)
        assertEquals("1.2.840.10045.4.3.2", cert.sigAlgOID)
        assertEquals("CN=Foyer TV", cert.subjectX500Principal.name)
        assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
        assertEquals(-1, cert.basicConstraints, "not a CA")
        assertTrue(cert.keyUsage[0], "digitalSignature")
        assertTrue(cert.serialNumber.signum() > 0)
        assertEquals(Instant.parse("9999-12-31T23:59:59Z"), cert.notAfter.toInstant())
        assertTrue(LinkCrypto.isP256(cert.publicKey))
    }

    @Test
    fun fingerprintIsSha256OfSpkiBase64UrlWithoutPadding() {
        val identity = DeviceIdentity.generate("x")
        val expected = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(identity.certificate.publicKey.encoded))
        assertEquals(expected, identity.fingerprint)
        assertEquals(43, identity.fingerprint.length)
        assertFalse(identity.fingerprint.contains('=') || identity.fingerprint.contains('+') || identity.fingerprint.contains('/'))
        assertTrue(LinkCrypto.isWellFormedFingerprint(identity.fingerprint))
        // SPKI of a P-256 key: SEQUENCE { SEQUENCE { ecPublicKey, prime256v1 }, BIT STRING (66 bytes) } = 91 bytes.
        assertEquals(91, identity.certificate.publicKey.encoded.size)
    }

    @Test
    fun otherCurvesAreNotP256() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }
        assertFalse(LinkCrypto.isP256(gen.generateKeyPair().public))
        val rsa = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        assertFalse(LinkCrypto.isP256(rsa.generateKeyPair().public))
    }

    @Test
    fun identityIsPersistedAsPkcs12() {
        val dir = Files.createTempDirectory("id").toFile()
        try {
            val file = File(dir, "tv.p12")
            val first = DeviceIdentity.loadOrCreate(file, "Foyer TV")
            val second = DeviceIdentity.loadOrCreate(file, "Foyer TV")
            assertEquals(first.fingerprint, second.fingerprint)
            assertContentEquals(first.privateKey.encoded, second.privateKey.encoded)
            assertFalse(File(dir, "tv.p12.tmp").exists())
            val perms = Files.getPosixFilePermissions(file.toPath()).map { it.name }.toSet()
            assertEquals(setOf("OWNER_READ", "OWNER_WRITE"), perms)
            file.writeBytes(byteArrayOf(1, 2, 3)) // corrupt → new identity
            assertNotEquals(first.fingerprint, DeviceIdentity.loadOrCreate(file, "Foyer TV").fingerprint)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun proofsMatchIndependentHmac() {
        val tvFp = DeviceIdentity.generate("tv").fingerprint
        val phoneFp = DeviceIdentity.generate("phone").fingerprint
        val secretBytes = ByteArray(16) { it.toByte() }
        val secret = LinkCrypto.base64Url(secretBytes)
        val msg = "foyer-pair-v1|$tvFp|$phoneFp".toByteArray()
        fun hmac(key: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(msg),
        )
        assertEquals(hmac(secretBytes), LinkCrypto.qrProof(secret, tvFp, phoneFp))
        assertEquals(hmac("123456".toByteArray()), LinkCrypto.codeProof("123456", tvFp, phoneFp))
        assertNotEquals(LinkCrypto.codeProof("123456", tvFp, phoneFp), LinkCrypto.codeProof("123456", phoneFp, tvFp))
    }

    @Test
    fun proofComparison() {
        val p = LinkCrypto.codeProof("000001", "a", "b")
        assertTrue(LinkCrypto.proofMatches(p, p))
        assertFalse(LinkCrypto.proofMatches(LinkCrypto.codeProof("000002", "a", "b"), p))
        assertFalse(LinkCrypto.proofMatches("not base64!", p))
        assertFalse(LinkCrypto.proofMatches("", p))
        assertFalse(LinkCrypto.proofMatches(p + "AA", p))
    }

    @Test
    fun checkCodeKnownAnswer() {
        val hash = MessageDigest.getInstance("SHA-256").digest("foyer-check-v1|tv|phone".toByteArray())
        val expected = BigInteger(1, hash.copyOfRange(0, 8)).mod(BigInteger.valueOf(1_000_000)).toString().padStart(6, '0')
        assertEquals(expected, LinkCrypto.checkCode("tv", "phone"))
        assertTrue(Regex("^[0-9]{6}$").matches(LinkCrypto.checkCode("tv", "phone")))
        assertNotEquals(LinkCrypto.checkCode("tv", "phone"), LinkCrypto.checkCode("tv", "phone2"))
    }

    @Test
    fun secretsAndCodes() {
        val random = SecureRandom()
        val secret = LinkCrypto.newSecret(random)
        assertEquals(22, secret.length)
        assertEquals(16, LinkCrypto.decodeBase64Url(secret)!!.size)
        repeat(100) { assertTrue(Regex("^[0-9]{6}$").matches(LinkCrypto.newCode(random))) }
        assertNull(LinkCrypto.decodeBase64Url("abc="))
        assertNull(LinkCrypto.decodeBase64Url("a+b/"))
        assertNull(LinkCrypto.decodeBase64Url("a"))
    }
}

package app.foyer.protocol.crypto

import java.math.BigInteger
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.interfaces.ECPublicKey
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Encoding, fingerprint, proof and check-code helpers from docs/PROTOCOL.md §1–2. */
object LinkCrypto {
    private const val PROOF_PREFIX = "foyer-pair-v1|"
    private const val CHECK_PREFIX = "foyer-check-v1|"

    /** Length of a fingerprint string: base64url of 32 bytes without padding. */
    const val FINGERPRINT_LENGTH = 43

    /** Number of random bytes in a QR pairing secret. */
    const val SECRET_BYTES = 16

    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val decoder = Base64.getUrlDecoder()
    private val base64UrlChars = Regex("^[A-Za-z0-9_-]*$")

    fun base64Url(bytes: ByteArray): String = encoder.encodeToString(bytes)

    /** Strict base64url decode without padding. Returns null on any invalid input. */
    fun decodeBase64Url(text: String): ByteArray? {
        if (!base64UrlChars.matches(text) || text.length % 4 == 1) return null
        return try {
            decoder.decode(text)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(bytes: ByteArray): String = hex(sha256(bytes))

    fun hex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        bytes.forEachIndexed { i, b ->
            chars[2 * i] = HEX[(b.toInt() ushr 4) and 0xF]
            chars[2 * i + 1] = HEX[b.toInt() and 0xF]
        }
        return String(chars)
    }

    private val HEX = "0123456789abcdef".toCharArray()

    /** Fingerprint = base64url(SHA-256(DER SubjectPublicKeyInfo)). `PublicKey.getEncoded()` is the SPKI. */
    fun fingerprint(publicKey: PublicKey): String = base64Url(sha256(publicKey.encoded))

    fun fingerprint(certificate: Certificate): String = fingerprint(certificate.publicKey)

    fun isWellFormedFingerprint(fp: String): Boolean =
        fp.length == FINGERPRINT_LENGTH && decodeBase64Url(fp)?.size == 32

    /** True for an EC public key on a 256-bit prime curve (P-256 is the only one we generate). */
    fun isP256(publicKey: PublicKey): Boolean {
        val ec = publicKey as? ECPublicKey ?: return false
        return ec.params.curve.field.fieldSize == 256 &&
            ec.params.order == P256_ORDER
    }

    private val P256_ORDER = BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)

    fun newSecret(random: SecureRandom): String = base64Url(ByteArray(SECRET_BYTES).also(random::nextBytes))

    /** Uniform 6-digit code, leading zeros kept. */
    fun newCode(random: SecureRandom): String = "%06d".format(random.nextInt(1_000_000))

    fun proofMessage(tvFp: String, phoneFp: String): ByteArray =
        (PROOF_PREFIX + tvFp + "|" + phoneFp).toByteArray(Charsets.UTF_8)

    /** QR pairing proof. The HMAC key is the decoded 16-byte secret from the QR code. */
    fun qrProof(secret: String, tvFp: String, phoneFp: String): String {
        val key = requireNotNull(decodeBase64Url(secret)) { "invalid secret" }
        return base64Url(hmac(key, proofMessage(tvFp, phoneFp)))
    }

    /** Code pairing proof. The HMAC key is the UTF-8 encoded 6-digit code. */
    fun codeProof(code: String, tvFp: String, phoneFp: String): String =
        base64Url(hmac(code.toByteArray(Charsets.UTF_8), proofMessage(tvFp, phoneFp)))

    /**
     * Check code shown on both devices during code pairing: the first 8 bytes of
     * SHA-256("foyer-check-v1|" + tvFp + "|" + phoneFp) as an unsigned number, modulo 10^6, six digits.
     */
    fun checkCode(tvFp: String, phoneFp: String): String {
        val hash = sha256((CHECK_PREFIX + tvFp + "|" + phoneFp).toByteArray(Charsets.UTF_8))
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (hash[i].toLong() and 0xFF)
        return "%06d".format(java.lang.Long.remainderUnsigned(value, 1_000_000L))
    }

    fun hmac(key: ByteArray, message: ByteArray): ByteArray {
        require(key.isNotEmpty())
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
    }

    /** Constant-time comparison of a received base64url proof against the expected one. */
    fun proofMatches(received: String, expected: String): Boolean {
        val a = decodeBase64Url(received) ?: return false
        val b = decodeBase64Url(expected) ?: return false
        return MessageDigest.isEqual(a, b)
    }

    /** Constant-time string comparison (for fingerprints and other secrets of public length). */
    fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

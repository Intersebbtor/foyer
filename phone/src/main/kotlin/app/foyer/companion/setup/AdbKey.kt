package app.foyer.companion.setup

import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher

/** This phone's adb identity: an RSA-2048 key the TV user allows once. Stored app-private, never backed up. */
class AdbKey private constructor(private val private: RSAPrivateCrtKey) {

    /** Signs the TV's 20-byte token. adbd treats the token as a SHA-1 digest (PKCS#1 v1.5). */
    fun sign(token: ByteArray): ByteArray = Cipher.getInstance("RSA/ECB/PKCS1Padding").run {
        init(Cipher.ENCRYPT_MODE, private)
        doFinal(SHA1_DIGEST_INFO + token)
    }

    /** Public key in adb's own format: base64(struct) + " " + name + NUL. */
    fun publicKeyMessage(name: String): ByteArray {
        val label = name.filter { it.isLetterOrDigit() || it in "@-_." }.ifEmpty { "foyer" }
        return (Base64.getEncoder().encodeToString(encodePublic(private.modulus, private.publicExponent)) + " $label\u0000")
            .toByteArray(Charsets.UTF_8)
    }

    companion object {
        private const val BITS = 2048
        private const val WORDS = BITS / 32
        private val SHA1_DIGEST_INFO = byteArrayOf(
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
        )

        fun generate(): AdbKey =
            AdbKey(KeyPairGenerator.getInstance("RSA").apply { initialize(BITS) }.generateKeyPair().private as RSAPrivateCrtKey)

        fun loadOrCreate(file: File): AdbKey {
            runCatching {
                if (file.exists()) {
                    return AdbKey(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(file.readBytes())) as RSAPrivateCrtKey)
                }
            }
            return generate().also { key ->
                val tmp = File(file.path + ".tmp")
                tmp.writeBytes(key.private.encoded)
                check(tmp.renameTo(file)) { "Could not store the adb key" }
            }
        }

        /** Android's RSAPublicKey struct: word count, n0inv, modulus, R^2 mod n, exponent; little endian. */
        internal fun encodePublic(n: BigInteger, e: BigInteger): ByteArray {
            val word = BigInteger.ONE.shiftLeft(32)
            val n0inv = word - n.mod(word).modInverse(word)
            val rr = BigInteger.ONE.shiftLeft(BITS * 2).mod(n)
            return ByteBuffer.allocate(4 + 4 + BITS / 8 * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(WORDS).putInt(n0inv.toInt())
                .put(littleEndian(n)).put(littleEndian(rr))
                .putInt(e.toInt()).array()
        }

        private fun littleEndian(v: BigInteger): ByteArray {
            val big = v.toByteArray()
            return ByteArray(BITS / 8) { i -> if (i < big.size) big[big.size - 1 - i] else 0 }
        }
    }
}

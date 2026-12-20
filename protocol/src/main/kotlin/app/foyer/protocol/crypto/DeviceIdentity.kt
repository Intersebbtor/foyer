package app.foyer.protocol.crypto

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.temporal.ChronoUnit

/** A device's long-term TLS identity: EC P-256 key pair plus a self-signed certificate. */
class DeviceIdentity(val privateKey: PrivateKey, val certificate: X509Certificate) {
    /** SHA-256 over the SPKI, base64url without padding. */
    val fingerprint: String = LinkCrypto.fingerprint(certificate)

    companion object {
        private const val ALIAS = "foyer"

        /**
         * The PKCS12 file lives in app-private, non-backed-up storage. Its password is not a security
         * boundary (the sandbox is); PKCS12 simply requires one.
         */
        private val STORE_PASSWORD = "foyer-local-identity".toCharArray()

        /** Creates a fresh identity in memory. */
        fun generate(commonName: String, random: SecureRandom = SecureRandom()): DeviceIdentity {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"), random)
            val keyPair = generator.generateKeyPair()
            val cert = SelfSignedCertificate.create(keyPair, commonName, random)
            return DeviceIdentity(keyPair.private, cert)
        }

        /**
         * Loads the identity from [file] (PKCS12) or creates and stores a new one.
         * A corrupt or unreadable file is replaced, which means the device must be paired again.
         */
        @Synchronized
        fun loadOrCreate(file: File, commonName: String): DeviceIdentity {
            if (file.isFile) {
                runCatching { return load(file) }
            }
            val identity = generate(commonName)
            identity.save(file)
            return identity
        }

        fun load(file: File): DeviceIdentity {
            val store = KeyStore.getInstance("PKCS12")
            file.inputStream().use { store.load(it, STORE_PASSWORD) }
            val key = store.getKey(ALIAS, STORE_PASSWORD) as? PrivateKey
                ?: error("no private key in ${file.name}")
            val cert = store.getCertificate(ALIAS) as? X509Certificate
                ?: error("no certificate in ${file.name}")
            require(LinkCrypto.isP256(cert.publicKey)) { "identity is not EC P-256" }
            return DeviceIdentity(key, cert)
        }
    }

    /** Writes the identity atomically (temp file + rename) with owner-only permissions. */
    fun save(file: File) {
        val store = KeyStore.getInstance("PKCS12")
        store.load(null, null)
        store.setKeyEntry(ALIAS, privateKey, STORE_PASSWORD, arrayOf(certificate))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            restrictToOwner(tmp)
            store.store(out, STORE_PASSWORD)
            out.fd.sync()
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        restrictToOwner(file)
    }
}

internal fun restrictToOwner(file: File) {
    file.setReadable(false, false)
    file.setWritable(false, false)
    file.setExecutable(false, false)
    file.setReadable(true, true)
    file.setWritable(true, true)
}

/** Builds a self-signed X.509 v3 certificate (SHA256withECDSA) without any third-party library. */
internal object SelfSignedCertificate {
    private const val OID_ECDSA_WITH_SHA256 = "1.2.840.10045.4.3.2"
    private const val OID_COMMON_NAME = "2.5.4.3"
    private const val OID_BASIC_CONSTRAINTS = "2.5.29.19"
    private const val OID_KEY_USAGE = "2.5.29.15"
    private const val KEY_USAGE_DIGITAL_SIGNATURE = 0

    /** RFC 5280 §4.1.2.5: 99991231235959Z means "no well-defined expiration date". */
    private val NO_EXPIRY: Instant = Instant.parse("9999-12-31T23:59:59Z")

    fun create(keyPair: KeyPair, commonName: String, random: SecureRandom, now: Instant = Instant.now()): X509Certificate {
        require(keyPair.public.algorithm == "EC") { "EC key required" }
        val signatureAlgorithm = Der.sequence(Der.oid(OID_ECDSA_WITH_SHA256))
        val name = Der.sequence(
            Der.set(Der.sequence(Der.oid(OID_COMMON_NAME), Der.utf8String(commonName.take(64)))),
        )
        val serial = BigInteger(1, ByteArray(16).also(random::nextBytes)).setBit(0)
        val validity = Der.sequence(
            Der.time(now.minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS)),
            Der.time(NO_EXPIRY),
        )
        val extensions = Der.explicit(
            3,
            Der.sequence(
                Der.sequence(
                    Der.oid(OID_BASIC_CONSTRAINTS),
                    Der.boolean(true),
                    Der.octetString(Der.sequence()), // cA = FALSE (default, omitted)
                ),
                Der.sequence(
                    Der.oid(OID_KEY_USAGE),
                    Der.boolean(true),
                    Der.octetString(Der.namedBits(KEY_USAGE_DIGITAL_SIGNATURE)),
                ),
            ),
        )
        val spki = keyPair.public.encoded
        val tbs = Der.sequence(
            Der.explicit(0, Der.integer(2)), // v3
            Der.integer(serial),
            signatureAlgorithm,
            name,
            validity,
            name,
            spki,
            extensions,
        )
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(keyPair.private, random)
        signer.update(tbs)
        val signature = signer.sign() // DER ECDSA-Sig-Value
        val der = Der.sequence(tbs, signatureAlgorithm, Der.bitString(signature))
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        check(cert.publicKey.encoded.contentEquals(spki)) { "SPKI changed while parsing" }
        return cert
    }
}

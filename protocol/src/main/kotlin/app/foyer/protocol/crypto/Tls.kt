package app.foyer.protocol.crypto

import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/** TLS 1.3 setup with a single self-signed identity and fingerprint pinning. */
object Tls {
    const val PROTOCOL = "TLSv1.3"

    fun context(identity: DeviceIdentity, trustManager: X509ExtendedTrustManager): SSLContext {
        val context = SSLContext.getInstance("TLS")
        context.init(arrayOf(SingleKeyManager(identity)), arrayOf(trustManager), SecureRandom())
        return context
    }

    /** Restricts the socket to TLS 1.3. Throws if the platform does not support it. */
    fun restrict(socket: SSLSocket) {
        require(PROTOCOL in socket.supportedProtocols) { "TLS 1.3 not supported on this platform" }
        socket.enabledProtocols = arrayOf(PROTOCOL)
    }

    /** Returns the verified peer fingerprint of a finished handshake, re-checking the protocol version. */
    fun peerFingerprint(socket: SSLSocket): String {
        val session = socket.session
        if (session.protocol != PROTOCOL) throw CertificateException("unexpected protocol ${session.protocol}")
        val cert = session.peerCertificates.firstOrNull() as? X509Certificate
            ?: throw CertificateException("no peer certificate")
        if (!LinkCrypto.isP256(cert.publicKey)) throw CertificateException("peer key is not EC P-256")
        return LinkCrypto.fingerprint(cert)
    }
}

/** Offers exactly one EC key and its self-signed certificate. */
internal class SingleKeyManager(private val identity: DeviceIdentity) : X509ExtendedKeyManager() {
    private val chain = arrayOf(identity.certificate)

    private fun isEc(keyType: String?) = keyType == null || keyType.startsWith("EC")

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) =
        if (isEc(keyType)) arrayOf(ALIAS) else null

    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) =
        if (keyType == null || keyType.any { isEc(it) }) ALIAS else null

    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        chooseClientAlias(keyType, issuers, null)

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
        if (isEc(keyType)) arrayOf(ALIAS) else null

    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) =
        if (isEc(keyType)) ALIAS else null

    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) =
        chooseServerAlias(keyType, issuers, null)

    override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
        if (alias == ALIAS) chain.clone() else null

    override fun getPrivateKey(alias: String?): PrivateKey? = if (alias == ALIAS) identity.privateKey else null

    private companion object {
        const val ALIAS = "foyer"
    }
}

/**
 * Base for our trust managers. Extends [X509ExtendedTrustManager] so the platform does not wrap it with
 * extra PKIX/hostname checks; trust is decided by fingerprint only. Chains must hold exactly one P-256 cert.
 */
abstract class FingerprintTrustManager : X509ExtendedTrustManager() {
    protected fun leafFingerprint(chain: Array<out X509Certificate>?): String {
        if (chain == null || chain.size != 1) throw CertificateException("expected exactly one certificate")
        val cert = chain[0]
        if (!LinkCrypto.isP256(cert.publicKey)) throw CertificateException("peer key is not EC P-256")
        return LinkCrypto.fingerprint(cert)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/**
 * Client side (phone): accepts the server only if its fingerprint equals [expectedFingerprint].
 * With `null` (code pairing, trust on first use for one connection) any P-256 key is accepted and
 * [seenFingerprint] records it so the caller can bind the proof and pin it afterwards.
 */
class PinningTrustManager(private val expectedFingerprint: String?) : FingerprintTrustManager() {
    @Volatile
    var seenFingerprint: String? = null
        private set

    /** True if the server presented a key other than the pinned one. */
    @Volatile
    var pinMismatch: Boolean = false
        private set

    private fun checkServer(chain: Array<out X509Certificate>?) {
        val fp = leafFingerprint(chain)
        if (expectedFingerprint != null && !LinkCrypto.constantTimeEquals(fp, expectedFingerprint)) {
            pinMismatch = true
            throw CertificateException("server fingerprint does not match the pinned one")
        }
        seenFingerprint = fp
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = checkServer(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = checkServer(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = checkServer(chain)

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = reject()
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = reject()
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = reject()

    private fun reject(): Nothing = throw CertificateException("client role only")
}

/**
 * Server side (TV): accepts a client certificate if [isAllowed] says so for its fingerprint
 * (paired device, or any device while a pairing window is open).
 */
class ClientTrustManager(private val isAllowed: (String) -> Boolean) : FingerprintTrustManager() {
    private fun checkClient(chain: Array<out X509Certificate>?) {
        val fp = leafFingerprint(chain)
        if (!isAllowed(fp)) throw CertificateException("unknown client")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = checkClient(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = checkClient(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = checkClient(chain)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = reject()
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = reject()
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = reject()

    private fun reject(): Nothing = throw CertificateException("server role only")
}

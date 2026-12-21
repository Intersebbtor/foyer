package app.foyer.protocol.client

import app.foyer.protocol.CodePairing
import app.foyer.protocol.EnvelopeCodec
import app.foyer.protocol.ErrorCode
import app.foyer.protocol.FoyerLink
import app.foyer.protocol.HelloBody
import app.foyer.protocol.HelloOkBody
import app.foyer.protocol.LinkException
import app.foyer.protocol.MessageType
import app.foyer.protocol.PairMethod
import app.foyer.protocol.PairOkBody
import app.foyer.protocol.PairRequestBody
import app.foyer.protocol.PairedTv
import app.foyer.protocol.PairingUri
import app.foyer.protocol.SessionState
import app.foyer.protocol.TvConnector
import app.foyer.protocol.TvSession
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

/**
 * Phone-side [TvConnector] over TLS 1.3 with mutual certificate pinning (docs/PROTOCOL.md).
 *
 * The phone identity (EC P-256 key + self-signed certificate) is stored as PKCS12 in
 * `identityDir/phone_identity.p12`; use an app-private, non-backed-up folder (`noBackupFilesDir`).
 */
class FoyerTvConnector(
    private val identity: DeviceIdentity,
    private val options: ClientOptions = ClientOptions(),
) : TvConnector {

    constructor(identityDir: File, options: ClientOptions = ClientOptions()) :
        this(DeviceIdentity.loadOrCreate(File(identityDir, IDENTITY_FILE), "Foyer Companion"), options)

    /** This phone's fingerprint (what the TV stores when pairing). */
    val fingerprint: String get() = identity.fingerprint

    override suspend fun pairWithQr(uri: PairingUri, deviceName: String): PairedTv {
        val connection = ClientConnection.open(identity, uri.host, uri.port, pin = uri.fingerprint, options = options)
        try {
            val hello = hello(connection, deviceName)
            val proof = LinkCrypto.qrProof(uri.secret, connection.tvFingerprint, identity.fingerprint)
            val response = try {
                connection.request(
                    MessageType.PAIR_REQUEST,
                    EnvelopeCodec.json.encodeToJsonElement(PairRequestBody.serializer(), PairRequestBody(deviceName, PairMethod.qr, proof)),
                )
            } catch (e: LinkException) {
                // Foyer TV 1.0 answers like this when it still knows this phone. The TV's certificate is pinned, so that is fine.
                if (e.code != ErrorCode.busy || e.message != "already paired") throw e
                return PairedTv(name = hello.tvName, host = uri.host, port = uri.port, fingerprint = connection.tvFingerprint)
            }
            val ok = EnvelopeCodec.body(response, PairOkBody.serializer())
            return PairedTv(name = ok.tvName, host = uri.host, port = uri.port, fingerprint = connection.tvFingerprint)
        } finally {
            connection.close("pairing finished")
        }
    }

    override suspend fun startCodePairing(host: String, port: Int, code: String, deviceName: String): CodePairing {
        if (!CODE.matches(code)) throw LinkException(ErrorCode.denied, "code must have 6 digits")
        // Trust on first use for this connection only; the proof binds both fingerprints.
        val connection = ClientConnection.open(identity, host, port, pin = null, options = options)
        try {
            hello(connection, deviceName)
            val tvFp = connection.tvFingerprint
            val proof = LinkCrypto.codeProof(code, tvFp, identity.fingerprint)
            val body = EnvelopeCodec.json.encodeToJsonElement(PairRequestBody.serializer(), PairRequestBody(deviceName, PairMethod.code, proof))
            // Own scope: closing the connection must not swallow the TV's error reply via cancellation.
            // Dispatched start: UNDISPATCHED would run the socket write on the caller's (main) thread,
            // because withContext(IO) inside send() sees the same dispatcher and does not switch.
            val result = CoroutineScope(Dispatchers.IO).async {
                connection.request(MessageType.PAIR_REQUEST, body, PAIR_CONFIRM_TIMEOUT_MS)
            }
            result.invokeOnCompletion { connection.close("pairing finished") }
            val checkCode = LinkCrypto.checkCode(tvFp, identity.fingerprint)
            return object : CodePairing {
                override val checkCode: String = checkCode

                override suspend fun awaitConfirmation(): PairedTv {
                    val response = result.await()
                    val ok = EnvelopeCodec.body(response, PairOkBody.serializer())
                    return PairedTv(name = ok.tvName, host = host, port = port, fingerprint = tvFp)
                }
            }
        } catch (e: Throwable) {
            connection.close("pairing failed")
            throw e
        }
    }

    override suspend fun connect(tv: PairedTv, deviceName: String): TvSession {
        val state = MutableStateFlow<SessionState>(SessionState.Connecting)
        val connection = ClientConnection.open(
            identity, tv.host, tv.port, pin = tv.fingerprint, options = options,
            onClosed = { reason -> state.value = SessionState.Disconnected(reason) },
        )
        try {
            val hello = try {
                hello(connection, deviceName)
            } catch (e: LinkClosedException) {
                // TLS 1.3: the TV rejects an unknown client certificate after our handshake finished.
                throw LinkException(ErrorCode.denied, "TV rejected this phone (not paired?)")
            }
            if (hello.protocolVersion != FoyerLink.PROTOCOL_VERSION) {
                throw LinkException(ErrorCode.unsupported, "TV speaks protocol ${hello.protocolVersion}")
            }
            if (!connection.isClosed) state.value = SessionState.Connected
            return FoyerTvSession(tv.copy(name = hello.tvName), connection, options, state, hello.appVersion)
        } catch (e: Throwable) {
            connection.close("connect failed")
            throw e
        }
    }

    private suspend fun hello(connection: ClientConnection, deviceName: String): HelloOkBody {
        val body = HelloBody(FoyerLink.PROTOCOL_VERSION, deviceName, CLIENT_VERSION)
        val response = connection.request(MessageType.HELLO, EnvelopeCodec.json.encodeToJsonElement(HelloBody.serializer(), body))
        return EnvelopeCodec.body(response, HelloOkBody.serializer())
    }

    companion object {
        const val IDENTITY_FILE = "phone_identity.p12"
        private const val CLIENT_VERSION = "1"
        private val CODE = Regex("^[0-9]{6}$")
        private const val PAIR_CONFIRM_TIMEOUT_MS = (FoyerLink.PAIRING_WINDOW_SECONDS + 15) * 1000L
    }
}

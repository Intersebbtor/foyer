package app.foyer.protocol.server

import app.foyer.protocol.FoyerLink
import app.foyer.protocol.PairMethod
import app.foyer.protocol.crypto.LinkCrypto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

sealed interface PairingState {
    data object Closed : PairingState

    /**
     * Window is open. [secret] goes into the QR code, [code] is shown as text.
     * [pending] is set while a phone with a correct code waits for the TV user's confirmation.
     */
    data class Open(
        val secret: String,
        val code: String,
        val expiresAtEpochMs: Long,
        val pending: PendingConfirmation? = null,
    ) : PairingState
}

data class PendingConfirmation(val deviceName: String, val fingerprint: String, val checkCode: String)

sealed interface PairOutcome {
    data class Paired(val peer: PairedPeer) : PairOutcome
    data class Denied(val reason: String) : PairOutcome
    data object Busy : PairOutcome
}

/**
 * Pairing window state machine (docs/PROTOCOL.md §2).
 *
 * - [open] starts a window of [windowMillis] with a fresh single-use secret and 6-digit code.
 * - After [MAX_WRONG_PROOFS] wrong proofs the secret and code are replaced (the QR code changes);
 *   after [MAX_WRONG_PROOFS_PER_WINDOW] wrong proofs the window closes. This bounds online guessing.
 * - A successful pairing closes the window, so secret and code are single use.
 */
class PairingController(
    private val devices: PairedDeviceStore,
    private val scope: CoroutineScope,
    private val windowMillis: Long = FoyerLink.PAIRING_WINDOW_SECONDS * 1000L,
    private val random: SecureRandom = SecureRandom(),
) {
    private val _state = MutableStateFlow<PairingState>(PairingState.Closed)
    val state: StateFlow<PairingState> = _state.asStateFlow()

    private val lock = Any()
    private var generation = 0L
    /** Set when the window was opened for one known phone (setup over adb): every other phone is denied. */
    private var onlyPeer: String? = null
    private var wrongSinceRotation = 0
    private var wrongInWindow = 0
    private var confirmation: CompletableDeferred<Boolean>? = null
    private var expiryJob: Job? = null

    /**
     * Opens a new window (or restarts the current one) with a fresh secret and code.
     * With [onlyPeer] only the phone with that certificate fingerprint can use the window.
     */
    fun open(onlyPeer: String? = null) {
        synchronized(lock) {
            cancelPendingLocked()
            this.onlyPeer = onlyPeer
            generation++
            wrongSinceRotation = 0
            wrongInWindow = 0
            val expiresAt = System.currentTimeMillis() + windowMillis
            _state.value = PairingState.Open(
                secret = LinkCrypto.newSecret(random),
                code = LinkCrypto.newCode(random),
                expiresAtEpochMs = expiresAt,
            )
            val myGeneration = generation
            expiryJob?.cancel()
            expiryJob = scope.launch {
                delay(windowMillis)
                synchronized(lock) { if (generation == myGeneration) closeLocked() }
            }
        }
    }

    fun close() = synchronized(lock) { closeLocked() }

    /** True while a window is open and not expired. Unknown client certificates are only accepted then. */
    fun isOpen(): Boolean = currentOpen() != null

    /** TV user's answer to the check-code dialog. */
    fun confirm(accept: Boolean) {
        synchronized(lock) { confirmation }?.complete(accept)
    }

    private fun currentOpen(): PairingState.Open? {
        val st = _state.value as? PairingState.Open ?: return null
        return st.takeIf { System.currentTimeMillis() < it.expiresAtEpochMs }
    }

    private fun closeLocked() {
        cancelPendingLocked()
        generation++
        expiryJob?.cancel()
        expiryJob = null
        _state.value = PairingState.Closed
    }

    private fun cancelPendingLocked() {
        confirmation?.complete(false)
        confirmation = null
    }

    /**
     * Verifies a pair.request. [tvFp] and [phoneFp] are the fingerprints seen in the TLS handshake.
     * For the code method this suspends until the TV user confirms, rejects or the window ends.
     */
    suspend fun handle(deviceName: String, method: PairMethod, proof: String, tvFp: String, phoneFp: String): PairOutcome {
        val waitFor: CompletableDeferred<Boolean>
        val myGeneration: Long
        val expiresAt: Long
        synchronized(lock) {
            val st = currentOpen() ?: return PairOutcome.Denied("no pairing window")
            if (onlyPeer != null && onlyPeer != phoneFp) return PairOutcome.Denied("window is for another phone")
            val expected = when (method) {
                PairMethod.qr -> LinkCrypto.qrProof(st.secret, tvFp, phoneFp)
                PairMethod.code -> LinkCrypto.codeProof(st.code, tvFp, phoneFp)
            }
            if (!LinkCrypto.proofMatches(proof, expected)) {
                registerWrongProofLocked(st)
                return PairOutcome.Denied("wrong proof")
            }
            if (method == PairMethod.qr) {
                val peer = devices.add(deviceName, phoneFp)
                closeLocked()
                return PairOutcome.Paired(peer)
            }
            if (st.pending != null) return PairOutcome.Busy
            waitFor = CompletableDeferred()
            confirmation = waitFor
            myGeneration = generation
            expiresAt = st.expiresAtEpochMs
            _state.value = st.copy(
                pending = PendingConfirmation(
                    deviceName = sanitizeDeviceName(deviceName),
                    fingerprint = phoneFp,
                    checkCode = LinkCrypto.checkCode(tvFp, phoneFp),
                ),
            )
        }
        var accepted = false
        try {
            accepted = withTimeoutOrNull((expiresAt - System.currentTimeMillis()).coerceAtLeast(1)) { waitFor.await() } ?: false
        } finally {
            // Also runs when the phone disconnects (cancellation): the dialog must disappear.
            synchronized(lock) {
                if (confirmation === waitFor) confirmation = null
                if (!accepted && generation == myGeneration) {
                    (_state.value as? PairingState.Open)?.let { _state.value = it.copy(pending = null) }
                }
            }
        }
        synchronized(lock) {
            if (!accepted || generation != myGeneration) {
                return PairOutcome.Denied("not confirmed on the TV")
            }
            val peer = devices.add(deviceName, phoneFp)
            closeLocked()
            return PairOutcome.Paired(peer)
        }
    }

    private fun registerWrongProofLocked(st: PairingState.Open) {
        wrongSinceRotation++
        wrongInWindow++
        if (wrongInWindow >= MAX_WRONG_PROOFS_PER_WINDOW) {
            closeLocked()
        } else if (wrongSinceRotation >= MAX_WRONG_PROOFS) {
            wrongSinceRotation = 0
            _state.value = st.copy(secret = LinkCrypto.newSecret(random), code = LinkCrypto.newCode(random))
        }
    }

    companion object {
        const val MAX_WRONG_PROOFS = 5
        const val MAX_WRONG_PROOFS_PER_WINDOW = 15
    }
}

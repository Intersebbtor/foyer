package app.foyer.companion.setup

import android.content.Context
import android.util.Log
import app.foyer.companion.data.describeError
import app.foyer.protocol.PairedTv
import app.foyer.protocol.PairingUri
import app.foyer.protocol.PairingUriCodec
import app.foyer.protocol.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

enum class WizardPage { WELCOME, FIND, DEBUGGING, READY, WORK, DONE }

data class WizardState(
    val open: Boolean = false,
    val page: WizardPage = WizardPage.WELCOME,
    val tv: TvCandidate? = null,
    /** Running step on page WORK; everything before it is done. */
    val step: SetupStep = SetupStep.CONNECT,
    val progress: Float = 0f,
    /** The TV shows its "Allow debugging?" dialog right now. */
    val waitingForTv: Boolean = false,
    val error: String? = null,
)

/**
 * Brings Foyer from this phone onto a TV: find it, connect over network debugging, install the bundled
 * TV app, set the permissions and pair, all inside the home network.
 */
class SetupWizard(
    private val context: Context,
    private val scope: CoroutineScope,
    private val phoneFingerprint: () -> String,
    private val phoneName: () -> String,
    private val bundledApk: suspend () -> Pair<File, String>?,
    private val pair: suspend (PairingUri) -> PairedTv,
    private val onPaired: (PairedTv) -> Unit,
) {
    private val _state = MutableStateFlow(WizardState())
    val state: StateFlow<WizardState> = _state.asStateFlow()
    private var job: Job? = null
    @Volatile private var connection: Closeable? = null

    fun open() { stop(); _state.value = WizardState(open = true) }
    fun close() { stop(); _state.value = WizardState() }

    fun candidates(): Flow<List<TvCandidate>> = TvFinder.find(context)

    fun goTo(page: WizardPage) { stop(); _state.update { it.copy(page = page, error = null) } }

    fun back() {
        when (_state.value.page) {
            WizardPage.WELCOME, WizardPage.DONE -> close()
            WizardPage.FIND -> goTo(WizardPage.WELCOME)
            WizardPage.DEBUGGING, WizardPage.READY, WizardPage.WORK -> goTo(WizardPage.FIND)
        }
    }

    fun choose(tv: TvCandidate) {
        stop()
        _state.update { it.copy(tv = tv, page = if (tv.debugging) WizardPage.READY else WizardPage.DEBUGGING, error = null) }
        if (!tv.debugging) waitForDebugging(tv)
    }

    /** Moves on by itself as soon as the user has switched on debugging on the TV. */
    private fun waitForDebugging(tv: TvCandidate) {
        job = scope.launch {
            while (!withContext(Dispatchers.IO) { TvFinder.isOpen(tv.host, tv.port) }) delay(1_500)
            _state.update { it.copy(tv = tv.copy(debugging = true), page = WizardPage.READY) }
        }
    }

    fun start() {
        val tv = _state.value.tv ?: return
        stop()
        _state.update { it.copy(page = WizardPage.WORK, step = SetupStep.CONNECT, progress = 0f, waitingForTv = false, error = null) }
        job = scope.launch {
            try {
                val link = withContext(Dispatchers.IO) { setUp(tv) }
                val uri = PairingUriCodec.parse(link) ?: throw SetupException(SetupException.Kind.NO_PAIRING)
                // The address that just worked for the setup is the one to keep.
                onPaired(pair(uri.copy(host = tv.host)))
                _state.update { it.copy(page = WizardPage.DONE) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "setup failed at ${_state.value.step}", e)
                _state.update { it.copy(waitingForTv = false, error = explain(e, it.step)) }
            }
        }
    }

    private suspend fun setUp(tv: TvCandidate): String {
        val (apk, version) = bundledApk() ?: throw SetupException(SetupException.Kind.INSTALL_FAILED, "no bundled TV app")
        val key = AdbKey.loadOrCreate(File(context.noBackupFilesDir, "adb_key"))
        val adb = AdbConnection.open(
            tv.host, tv.port, key, "foyer@${phoneName()}",
            onSocket = { connection = it },
            onWaitingForUser = { _state.update { it.copy(waitingForTv = true) } },
        )
        return adb.use {
            val installer = TvInstaller(adb)
            _state.update { it.copy(waitingForTv = false, tv = tv.copy(name = tv.name ?: adb.model.ifBlank { null })) }
            installer.checkDevice()
            step(SetupStep.INSTALL)
            installer.install(apk, version) { p -> _state.update { it.copy(progress = p) } }
            step(SetupStep.PERMISSIONS)
            installer.grantPermissions()
            step(SetupStep.START)
            installer.start()
            step(SetupStep.PAIR)
            installer.pairingLink(phoneFingerprint())
        }
    }

    private fun step(step: SetupStep) = _state.update { it.copy(step = step, progress = 0f) }

    /** Closing the socket is what ends a blocking adb call. */
    private fun stop() {
        job?.cancel()
        job = null
        connection?.let { c -> scope.launch(Dispatchers.IO) { runCatching { c.close() } } }
        connection = null
    }

    private fun explain(e: Throwable, step: SetupStep): String = when {
        e is AdbException -> when (e.reason) {
            AdbException.Reason.NOT_ALLOWED -> tr(
                "Der Fernseher hat die Verbindung nicht erlaubt. Starte neu und wähle am Fernseher „Erlauben“.",
                "The TV did not allow the connection. Try again and choose \"Allow\" on the TV.")
            AdbException.Reason.NEEDS_TLS -> tr(
                "Dieser Fernseher bietet nur „Kabelloses Debugging“ mit Kopplungscode. Das kann Foyer noch nicht. Installiere Foyer stattdessen direkt am Fernseher.",
                "This TV only offers \"Wireless debugging\" with a pairing code. Foyer does not support that yet. Install Foyer directly on the TV instead.")
            AdbException.Reason.PROTOCOL -> tr(
                "Dieses Gerät antwortet nicht wie ein Fernseher mit Netzwerk-Debugging.",
                "This device does not answer like a TV with network debugging.")
        }
        e is SetupException -> when (e.kind) {
            SetupException.Kind.NOT_A_TV -> tr("Das ist kein Android-Fernseher. Bitte wähle ein anderes Gerät.", "This is not an Android TV. Please choose another device.")
            SetupException.Kind.TOO_OLD -> tr("Foyer braucht einen Fernseher mit Android 11 oder neuer.", "Foyer needs a TV with Android 11 or newer.")
            SetupException.Kind.OTHER_SIGNATURE -> tr(
                "Auf dem Fernseher ist ein anders signiertes Foyer installiert. Deinstalliere es dort und versuche es erneut.",
                "The TV has a Foyer with a different signature. Uninstall it there and try again.")
            SetupException.Kind.NO_SPACE -> tr("Auf dem Fernseher ist zu wenig Speicher frei.", "The TV does not have enough free storage.")
            SetupException.Kind.INSTALL_FAILED -> tr("Der Fernseher hat die Installation abgelehnt.", "The TV refused the installation.") +
                (e.message?.takeIf { it.isNotBlank() }?.let { "\n$it" } ?: "")
            SetupException.Kind.NO_PAIRING -> tr(
                "Foyer ist installiert, aber die Kopplung kam nicht zustande. Versuche es erneut oder kopple mit dem QR-Code.",
                "Foyer is installed, but pairing did not work. Try again or pair with the QR code.")
        }
        step == SetupStep.PAIR -> tr("Foyer ist installiert, aber die Kopplung schlug fehl: ", "Foyer is installed, but pairing failed: ") + describeError(e)
        else -> describeError(e)
    }

    private companion object { const val TAG = "FoyerSetup" }
}

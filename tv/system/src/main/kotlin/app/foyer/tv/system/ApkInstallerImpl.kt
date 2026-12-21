package app.foyer.tv.system

import app.foyer.protocol.tr

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.IntentCompat
import app.foyer.protocol.model.InstallState
import app.foyer.protocol.model.InstallStatus
import app.foyer.tv.core.ApkInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext

/** Result events from [InstallResultReceiver] and [ApkInstallerImpl]. */
internal object InstallEvents {
    val flow = MutableSharedFlow<InstallStatus>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
}

internal class ApkInstallerImpl(private val context: Context, private val store: InboxStore, phonePaired: () -> Boolean) : ApkInstaller {
    override val status: SharedFlow<InstallStatus> = InstallEvents.flow

    private val gate = InstallGate(context) { this }
    val selfUpdate = SelfUpdateImpl(context, store, gate, phonePaired)

    override suspend fun request(name: String, whenVisible: Boolean) {
        if (!selfUpdate.take(name, now = !whenVisible)) gate.request(name, whenVisible)
    }

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun permissionSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override suspend fun install(name: String) = withContext(Dispatchers.IO) {
        val file = store.fileEntry(name)
        if (file == null) { fail(name, tr("Datei nicht gefunden", "File not found")); return@withContext }
        if (!file.isApk) { fail(name, tr("Das ist keine APK-Datei", "This is not an APK file")); return@withContext }
        if (!canInstall()) { fail(name, tr("Die Erlaubnis \"Unbekannte Apps installieren\" fehlt", "The permission \"Install unknown apps\" is missing")); return@withContext }

        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(file.size)
                setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                val input = store.openInput(file.name) ?: throw java.io.IOException(tr("Datei nicht lesbar", "File not readable"))
                input.use { src ->
                    session.openWrite("base.apk", 0, file.size).use { out ->
                        src.copyTo(out, 64 * 1024)
                        session.fsync(out)
                    }
                }
                val intent = Intent(InstallResultReceiver.ACTION)
                    .setClass(context, InstallResultReceiver::class.java)
                    .putExtra(InstallResultReceiver.EXTRA_NAME, file.name)
                // Mutable: the system adds status extras. Explicit component keeps it safe.
                val pi = PendingIntent.getBroadcast(
                    context, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pi.intentSender)
            }
            InstallEvents.flow.tryEmit(InstallStatus(file.name, InstallState.PENDING, tr("Installation gestartet", "Installation started")))
        } catch (e: Exception) {
            Log.w(TAG, "install failed", e)
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            fail(file.name, e.message ?: tr("Installation fehlgeschlagen", "Installation failed"))
        }
    }

    private fun fail(name: String, message: String) {
        InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.FAILURE, message))
    }

    private companion object { const val TAG = "FoyerInstall" }
}

/** Receives PackageInstaller session results. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        when (code) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (confirm != null) {
                    runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.FAILURE, tr("Dialog konnte nicht geöffnet werden", "Dialog could not be opened"))) }
                }
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.PENDING, tr("Warte auf Bestätigung am Fernseher", "Waiting for confirmation on the TV")))
            }
            PackageInstaller.STATUS_SUCCESS ->
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.SUCCESS, tr("Installiert", "Installed")))
            else ->
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.FAILURE, describe(code, msg), cancelled = code == PackageInstaller.STATUS_FAILURE_ABORTED))
        }
    }

    private fun describe(code: Int, msg: String): String = when (code) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> tr("Abgebrochen", "Cancelled")
        PackageInstaller.STATUS_FAILURE_BLOCKED -> tr("Vom System blockiert", "Blocked by the system")
        PackageInstaller.STATUS_FAILURE_CONFLICT -> tr("Konflikt mit einer installierten App (andere Signatur?)", "Conflict with an installed app (different signature?)")
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> tr("APK passt nicht zu diesem Gerät", "APK does not fit this device")
        PackageInstaller.STATUS_FAILURE_INVALID -> tr("APK ist ungültig", "APK is invalid")
        PackageInstaller.STATUS_FAILURE_STORAGE -> tr("Zu wenig Speicherplatz", "Not enough storage")
        else -> msg.ifBlank { tr("Installation fehlgeschlagen", "Installation failed") }
    }

    companion object {
        const val ACTION = "app.foyer.tv.system.INSTALL_RESULT"
        const val EXTRA_NAME = "name"
    }
}

package app.foyer.tv.system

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

internal class ApkInstallerImpl(private val context: Context, private val store: InboxStore) : ApkInstaller {
    override val status: SharedFlow<InstallStatus> = InstallEvents.flow

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override fun permissionSettingsIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    override suspend fun install(name: String) = withContext(Dispatchers.IO) {
        val file = store.fileEntry(name)
        if (file == null) { fail(name, "Datei nicht gefunden"); return@withContext }
        if (!file.isApk) { fail(name, "Das ist keine APK-Datei"); return@withContext }
        if (!canInstall()) { fail(name, "Die Erlaubnis \"Unbekannte Apps installieren\" fehlt"); return@withContext }

        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(file.size)
                setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                val input = store.openInput(file.name) ?: throw java.io.IOException("Datei nicht lesbar")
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
            InstallEvents.flow.tryEmit(InstallStatus(file.name, InstallState.PENDING, "Installation gestartet"))
        } catch (e: Exception) {
            Log.w(TAG, "install failed", e)
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            fail(file.name, e.message ?: "Installation fehlgeschlagen")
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
                        .onFailure { InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.FAILURE, "Dialog konnte nicht geöffnet werden")) }
                }
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.PENDING, "Warte auf Bestätigung am Fernseher"))
            }
            PackageInstaller.STATUS_SUCCESS ->
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.SUCCESS, "Installiert"))
            else ->
                InstallEvents.flow.tryEmit(InstallStatus(name, InstallState.FAILURE, describe(code, msg)))
        }
    }

    private fun describe(code: Int, msg: String): String = when (code) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "Abgebrochen"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Vom System blockiert"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Konflikt mit einer installierten App (andere Signatur?)"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "APK passt nicht zu diesem Gerät"
        PackageInstaller.STATUS_FAILURE_INVALID -> "APK ist ungültig"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Zu wenig Speicherplatz"
        else -> msg.ifBlank { "Installation fehlgeschlagen" }
    }

    companion object {
        const val ACTION = "app.foyer.tv.system.INSTALL_RESULT"
        const val EXTRA_NAME = "name"
    }
}

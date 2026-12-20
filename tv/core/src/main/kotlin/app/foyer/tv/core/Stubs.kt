package app.foyer.tv.core

import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.foyer.protocol.ImageKind
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Placeholder implementations, replaced by the owning module's install(). */
internal object Stubs {
    object ConfigStore : LauncherConfigStore {
        override val config = MutableStateFlow(LauncherConfig())
        override suspend fun update(transform: (LauncherConfig) -> LauncherConfig): LauncherConfig {
            config.value = transform(config.value).copy(revision = config.value.revision + 1)
            return config.value
        }
        override suspend fun replaceIfCurrent(newConfig: LauncherConfig): LauncherConfig? =
            if (newConfig.revision != config.value.revision) null
            else newConfig.copy(revision = newConfig.revision + 1).also { config.value = it }
    }

    object Catalog : AppCatalog {
        override val apps: StateFlow<List<AppInfo>> = MutableStateFlow(emptyList())
        override fun launch(packageName: String) = false
        override suspend fun imagePng(packageName: String, kind: ImageKind, maxWidthPx: Int): ByteArray? = null
    }

    object Takeover : HomeTakeover {
        override val serviceEnabled: StateFlow<Boolean> = MutableStateFlow(false)
        override fun accessibilitySettingsIntent() = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    }

    object Input : RemoteInput {
        override val available: StateFlow<Boolean> = MutableStateFlow(false)
        override val focus: SharedFlow<InputFocus> = MutableSharedFlow()
        override fun setText(text: String) {}
        override fun submit() {}
        override fun key(key: RemoteKey) {}
        override fun movePointer(dx: Float, dy: Float) {}
        override fun tap(long: Boolean) {}
        override fun scroll(dx: Float, dy: Float) {}
    }

    object Inbox : FileInbox {
        override val files: StateFlow<List<ReceivedFile>> = MutableStateFlow(emptyList())
        override suspend fun beginWrite(name: String, size: Long, mime: String, target: FileTarget): IncomingFile =
            throw UnsupportedOperationException("FileInbox not installed")
        override suspend fun delete(name: String) = false
        override fun open(name: String) = false
        override fun wallpaperFile(imageName: String): File? = null
    }

    object Installer : ApkInstaller {
        override val status: SharedFlow<InstallStatus> = MutableSharedFlow()
        override fun canInstall() = false
        override fun permissionSettingsIntent() = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
        override suspend fun install(name: String) {}
    }

    object Content : ContentRowsSource {
        override val availability: StateFlow<ContentAvailability> = MutableStateFlow(ContentAvailability.UNKNOWN)
        override val rows: StateFlow<List<ContentRow>> = MutableStateFlow(emptyList())
        override fun refresh() {}
        override fun open(item: ContentItem) = false
    }

    object Link : LinkService {
        override val pairedDevices: StateFlow<List<PairedDevice>> = MutableStateFlow(emptyList())
        override val connectedDevices: StateFlow<List<PairedDevice>> = MutableStateFlow(emptyList())
        override fun pairingIntent(context: Context) = Intent()
        override suspend fun unpair(fingerprint: String) {}
    }

    object Stremio : StremioService {
        override val status: StateFlow<StremioStatus> =
            MutableStateFlow(StremioStatus(installed = false, packageName = null, accountLinked = false, accountEmail = null, lastError = null))
        override val continueWatching: StateFlow<List<ContentItem>> = MutableStateFlow(emptyList())
        override fun refresh() {}
        override fun open(item: ContentItem) = false
        override fun openTarget(target: String) = false
        override suspend fun login(email: String, password: String): Result<Unit> =
            Result.failure(UnsupportedOperationException("Stremio not installed"))
        override suspend fun logout() {}
    }
}

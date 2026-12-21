package app.foyer.tv.core

import android.content.Context
import android.content.Intent
import app.foyer.protocol.ImageKind
import app.foyer.protocol.model.AppInfo
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.ReceivedFile
import app.foyer.protocol.model.RemoteKey
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.OutputStream

/*
 * Contracts between the TV feature modules. Owners:
 *   LauncherConfigStore, AppCatalog            -> :tv:home    (task B)
 *   HomeTakeover, RemoteInput, FileInbox, ApkInstaller -> :tv:system (task C)
 *   ContentRowsSource                          -> :tv:channels (task D)
 *   LinkService                                -> :tv:link    (task A)
 *   StremioService                             -> :tv:stremio (task S)
 * Changing a signature here needs the architect's approval.
 */

/** Persistent launcher layout. Thread-safe. */
interface LauncherConfigStore {
    val config: StateFlow<LauncherConfig>

    /** Applies [transform], increments revision, persists. Returns the stored config. */
    suspend fun update(transform: (LauncherConfig) -> LauncherConfig): LauncherConfig

    /**
     * Replaces the config if [newConfig].revision equals the current revision.
     * Returns the stored config (revision + 1) or null on conflict.
     */
    suspend fun replaceIfCurrent(newConfig: LauncherConfig): LauncherConfig?
}

/** Installed, launchable apps. */
interface AppCatalog {
    /** Every launchable app (TV and non-TV), hidden flag from the config. Sorted by label. */
    val apps: StateFlow<List<AppInfo>>

    fun launch(packageName: String): Boolean

    /** Encoded PNG, scaled to at most [maxWidthPx]. Null if missing. */
    suspend fun imagePng(packageName: String, kind: ImageKind, maxWidthPx: Int = 640): ByteArray?
}

/** Detects the stock launcher and brings Foyer to front. Backed by the accessibility service. */
interface HomeTakeover {
    /** True if the Foyer accessibility service is enabled and connected. */
    val serviceEnabled: StateFlow<Boolean>

    fun accessibilitySettingsIntent(): Intent
}

/** Remote control from the phone. All calls are no-ops if the accessibility service is off. */
interface RemoteInput {
    val available: StateFlow<Boolean>

    /** Emits when an editable field gains or loses focus, and when its text changes on the TV. */
    val focus: SharedFlow<InputFocus>

    fun setText(text: String)
    fun submit()
    fun key(key: RemoteKey)
    fun movePointer(dx: Float, dy: Float)
    fun tap(long: Boolean)
    fun scroll(dx: Float, dy: Float)
}

/** Files received from the phone. Inbox = Download/Foyer, wallpaper = app-private folder. */
interface FileInbox {
    val files: StateFlow<List<ReceivedFile>>

    /** Starts a write. The caller streams bytes and then calls [IncomingFile.commit] or [IncomingFile.abort]. */
    suspend fun beginWrite(name: String, size: Long, mime: String, target: FileTarget): IncomingFile

    suspend fun delete(name: String): Boolean

    /** Opens the file with a matching app on the TV. */
    fun open(name: String): Boolean

    /** Local file for a stored wallpaper image, null if missing. */
    fun wallpaperFile(imageName: String): File?
}

interface IncomingFile {
    val output: OutputStream

    /** Verifies [expectedSha256] (hex, lowercase), stores the file, returns its metadata. Throws on mismatch. */
    suspend fun commit(expectedSha256: String): ReceivedFile
    suspend fun abort()
}

interface ApkInstaller {
    val status: SharedFlow<InstallStatus>

    /** True if Foyer may install packages (REQUEST_INSTALL_PACKAGES granted by the user). */
    fun canInstall(): Boolean

    fun permissionSettingsIntent(): Intent

    /** Starts a PackageInstaller session for an inbox file; the system shows its confirm dialog. */
    suspend fun install(name: String)

    /**
     * [install] at the right moment. A newer Foyer becomes a [SelfUpdate] offer; with [whenVisible] nothing
     * opens before Foyer is on screen. Throws [SecurityException] while Foyer may not install.
     */
    suspend fun request(name: String, whenVisible: Boolean) = install(name)
}

/** Preview channels and watch-next from other apps. */
interface ContentRowsSource {
    val availability: StateFlow<ContentAvailability>
    val rows: StateFlow<List<ContentRow>>

    /**
     * Everything the apps publish, one entry per channel plus one "watch next" list per app
     * (id [WATCH_NEXT_APP_PREFIX] + package). Independent of the per-app switches: a row the user
     * created for one app stays filled when that app is off in the shared rows.
     */
    val feeds: StateFlow<List<ContentRow>> get() = rows

    fun refresh()
    fun open(item: ContentItem): Boolean
}

enum class ContentAvailability { UNKNOWN, AVAILABLE, NO_PERMISSION, NOT_SUPPORTED }

data class ContentRow(val id: String, val packageName: String, val title: String, val items: List<ContentItem>)

data class ContentItem(
    val id: String,
    val packageName: String,
    val title: String,
    val subtitle: String?,
    /** Poster image URI (content://, file://, android.resource:// or https://). */
    val posterUri: String?,
    val aspectRatio: Float,
    /** 0..1 watch progress or null. */
    val progress: Float?,
    val intentUri: String?,
    /** Wide background image for the hero area, null = use posterUri. */
    val backdropUri: String? = null,
)

/** Phone link (server side). */
interface LinkService {
    val pairedDevices: StateFlow<List<PairedDevice>>
    val connectedDevices: StateFlow<List<PairedDevice>>

    /** Activity that shows QR code + code and handles confirmation. */
    fun pairingIntent(context: Context): Intent
    suspend fun unpair(fingerprint: String)
}

data class PairedDevice(val name: String, val fingerprint: String, val pairedAtEpochMs: Long)

/** Stremio integration (task S). Local Watch Next always; account library only if the user linked an account. */
interface StremioService {
    val status: StateFlow<StremioStatus>

    /** Continue-watching items, newest first. Empty if Stremio is not installed. */
    val continueWatching: StateFlow<List<ContentItem>>

    fun refresh()
    fun open(item: ContentItem): Boolean

    /**
     * Opens a Stremio target in the Stremio app: a stremio:// link, an IMDb id/URL or a web.stremio.com link.
     * Returns false if it cannot be parsed or Stremio is missing.
     */
    fun openTarget(target: String): Boolean

    /** Logs in at the Stremio API; stores only the auth key, never the password. */
    suspend fun login(email: String, password: String): Result<Unit>
    suspend fun logout()
}

data class StremioStatus(
    val installed: Boolean,
    val packageName: String?,
    val accountLinked: Boolean,
    val accountEmail: String?,
    /** Last API error in German, null if fine or not linked. */
    val lastError: String?,
)

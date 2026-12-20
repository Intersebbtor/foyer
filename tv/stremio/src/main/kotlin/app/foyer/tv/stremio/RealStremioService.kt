package app.foyer.tv.stremio

import app.foyer.protocol.tr

import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.StremioService
import app.foyer.tv.core.StremioStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Platform hooks, so the service logic runs in plain JVM tests. */
interface StremioPlatform {
    /** Package of the installed Stremio TV app, null if missing. */
    fun detectPackage(): String?
    fun readLocal(packageName: String): LocalResult
    /** Starts [link] (stremio:// URI or `intent:` URI) in [packageName]. */
    fun launch(link: String, packageName: String): Boolean
}

class RealStremioService(
    private val platform: StremioPlatform,
    private val api: StremioApi,
    private val store: AccountStore,
    private val scope: CoroutineScope,
    private val refreshIntervalMs: Long = 10 * 60 * 1000L,
) : StremioService {

    private val _status = MutableStateFlow(StremioStatus(false, null, false, null, null))
    override val status: StateFlow<StremioStatus> = _status.asStateFlow()
    private val _items = MutableStateFlow<List<ContentItem>>(emptyList())
    override val continueWatching: StateFlow<List<ContentItem>> = _items.asStateFlow()

    private val mutex = Mutex()
    @Volatile private var library: List<LibraryItem> = emptyList()
    private var loop: Job? = null

    /** Starts the periodic refresh. */
    fun start() {
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (true) {
                doRefresh()
                delay(refreshIntervalMs)
            }
        }
    }

    override fun refresh() {
        scope.launch { doRefresh() }
    }

    internal suspend fun doRefresh() = mutex.withLock {
        val pkg = try { platform.detectPackage() } catch (e: Exception) { null }
        val account = store.load()
        var error: String? = null

        if (account != null) {
            try {
                library = api.libraryItems(account.authKey)
            } catch (e: StremioException) {
                error = e.message
            } catch (e: Exception) {
                error = StremioApi.MSG_BAD_RESPONSE
            }
        } else {
            library = emptyList()
        }

        var local: List<WatchNextEntry> = emptyList()
        if (pkg != null) {
            when (val r = platform.readLocal(pkg)) {
                is LocalResult.Ok -> local = r.entries
                LocalResult.NoPermission -> if (error == null && account == null) {
                    error = tr("Foyer darf den Stremio-Verlauf nicht lesen. Berechtigung am Computer erteilen: adb shell pm grant app.foyer.tv android.permission.READ_TV_LISTINGS", "Foyer may not read the Stremio history. Grant the permission from a computer: adb shell pm grant app.foyer.tv android.permission.READ_TV_LISTINGS")
                }
                is LocalResult.Failed -> if (error == null && account == null) error = tr("Der Stremio-Verlauf konnte nicht gelesen werden.", "The Stremio history could not be read.")
            }
        }

        _items.value = if (pkg == null) emptyList() else StremioMapping.merge(local, library, pkg)
        _status.value = StremioStatus(
            installed = pkg != null,
            packageName = pkg,
            accountLinked = account != null,
            accountEmail = account?.email,
            lastError = error,
        )
    }

    override fun open(item: ContentItem): Boolean {
        val pkg = _status.value.packageName ?: return false
        val link = item.intentUri ?: return false
        return platform.launch(link, pkg)
    }

    override fun openTarget(target: String): Boolean {
        val pkg = _status.value.packageName ?: platform.detectPackage() ?: return false
        val parsed = StremioTargetParser.parse(target) ?: return false
        val hint = parsed.id?.let { id -> library.firstOrNull { it.id == id }?.type }
        val link = parsed.toDeepLink(hint) ?: return false
        return platform.launch(link, pkg)
    }

    override suspend fun login(email: String, password: String): Result<Unit> {
        if (email.isBlank() || password.isEmpty()) return Result.failure(StremioException(tr("E-Mail und Passwort eingeben.", "Enter email and password.")))
        return try {
            val r = api.login(email.trim(), password)
            store.save(StoredAccount(r.authKey, r.email ?: email.trim()))
            doRefresh()
            Result.success(Unit)
        } catch (e: StremioException) {
            Result.failure(e)
        } catch (e: Exception) {
            Result.failure(StremioException(StremioApi.MSG_BAD_RESPONSE))
        }
    }

    override suspend fun logout() {
        store.clear()
        library = emptyList()
        doRefresh()
    }
}

package app.foyer.tv.system

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import app.foyer.protocol.model.InstallState
import app.foyer.protocol.tr
import app.foyer.tv.core.SelfUpdate
import app.foyer.tv.core.UpdateOffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Remembers a newer Foyer from the phone until it is installed. "Later" holds until the TV goes to sleep;
 * the screensaver does not count, because Android only reports SCREEN_OFF for real standby.
 * State is touched on the main thread only.
 */
internal class SelfUpdateImpl(
    private val context: Context,
    private val store: InboxStore,
    private val gate: InstallGate,
    private val phonePaired: () -> Boolean,
) : SelfUpdate, Application.ActivityLifecycleCallbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("self_update", Context.MODE_PRIVATE)
    private val _offer = MutableStateFlow<UpdateOffer?>(null)
    override val offer: StateFlow<UpdateOffer?> = _offer
    private val github = GithubUpdates(context, store)
    private val _checksGithub = MutableStateFlow(github.enabled)
    override val checksGithub: StateFlow<Boolean> = _checksGithub
    private var checking: Job? = null
    private var fileName: String? = null
    private var leftDialog: Job? = null

    private class Candidate(val version: String, val code: Long, val required: Boolean)

    init {
        restore()
        (context as? Application)?.registerActivityLifecycleCallbacks(this)
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = change { it.nextUse() }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            InstallEvents.flow.collect { s ->
                if (s.name != fileName || s.state != InstallState.FAILURE) return@collect
                // Deleted on the TV: nothing left to offer, the phone will send it again.
                if (withContext(Dispatchers.IO) { store.fileEntry(s.name) } == null) return@collect forget()
                change { if (s.cancelled) it.cancelled() else it.failed(s.message) }
            }
        }
    }

    /**
     * True if the inbox file [name] is a newer Foyer; it is then kept as the offer.
     * [now]: somebody pressed "update" on the phone, so Android's dialog opens at once.
     */
    suspend fun take(name: String, now: Boolean): Boolean {
        val c = withContext(Dispatchers.IO) { inspect(name) } ?: return false
        withContext(Dispatchers.Main.immediate) {
            // The phone sends the same version again now and then; that must not undo a "later".
            val known = _offer.value?.takeIf { it.version == c.version }
            fileName = name
            prefs.edit().putString(NAME, name).putString(VERSION, c.version).putLong(CODE, c.code)
                .putBoolean(REQUIRED, c.required).apply()
            _offer.value = known?.copy(required = c.required) ?: UpdateOffer(c.version, c.required)
            save()
            if (now) start(name, tellCaller = true)
        }
        return true
    }

    override fun installNow() {
        val name = fileName ?: return
        scope.launch { start(name, tellCaller = false) }
    }

    override fun setChecksGithub(on: Boolean) {
        github.enabled = on
        _checksGithub.value = on
    }

    override fun later() = change { it.later() }

    private suspend fun start(name: String, tellCaller: Boolean) {
        change { it.started() }
        try {
            gate.request(name, whenVisible = false)
        } catch (e: SecurityException) {
            // The gate opened the setting and goes on by itself once the user is back.
            if (!gate.settingOpened) change { it.failed(tr("Die Erlaubnis „Unbekannte Apps installieren“ fehlt", "The permission \"Install unknown apps\" is missing")) }
            if (tellCaller) throw e
        }
    }

    private fun inspect(name: String): Candidate? {
        val copy = File(context.cacheDir, "self-update-check.apk")
        return try {
            if (store.fileEntry(name)?.isApk != true) return null
            val input = store.openInput(name) ?: return null
            input.use { src -> copy.outputStream().use { src.copyTo(it) } }
            val info = context.packageManager.getPackageArchiveInfo(copy.path, PackageManager.GET_META_DATA) ?: return null
            if (info.packageName != context.packageName || info.longVersionCode <= ownCode()) return null
            val requiredBelow = info.applicationInfo?.metaData?.getInt(REQUIRED_BELOW, 0) ?: 0
            Candidate(info.versionName ?: "?", info.longVersionCode, ownCode() < requiredBelow)
        } catch (e: Exception) {
            Log.w("FoyerUpdate", "cannot read $name", e)
            null
        } finally {
            copy.delete()
        }
    }

    private fun ownCode(): Long = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    private fun restore() {
        val name = prefs.getString(NAME, null) ?: return
        if (prefs.getLong(CODE, 0) <= ownCode()) {
            reopen = prefs.getBoolean(RUNNING, false)
            prefs.edit().clear().apply()
            scope.launch { store.delete(name) } // installed, the file has done its job
            return
        }
        fileName = name
        _offer.value = UpdateOffer(
            prefs.getString(VERSION, null) ?: "?", prefs.getBoolean(REQUIRED, false),
            ask = prefs.getInt(SNOOZED_BOOT, -1) != bootCount(),
        )
    }

    private fun forget() {
        prefs.edit().clear().apply()
        fileName = null
        _offer.value = null
    }

    private fun change(f: (UpdateOffer) -> UpdateOffer) {
        _offer.value = _offer.value?.let(f) ?: return
        save()
    }

    private fun save() {
        val snoozed = _offer.value?.ask == false
        prefs.edit().putBoolean(RUNNING, _offer.value?.running == true).putInt(SNOOZED_BOOT, if (snoozed) bootCount() else -1).apply()
    }

    private fun bootCount() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    private fun checkGithub() {
        if (checking?.isActive == true || phonePaired() || _offer.value?.running == true || !github.due()) return
        checking = scope.launch {
            val known = _offer.value?.version ?: ownVersion()
            github.fetchNewer(known)?.let { take(it, now = false) }
        }
    }

    private fun ownVersion() = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"

    /** Leaving Android's dialog with Home gives no result: back in Foyer and still the old version after a while means "no". */
    override fun onActivityResumed(activity: Activity) {
        checkGithub()
        if (_offer.value?.running != true) return
        leftDialog?.cancel()
        leftDialog = scope.launch { delay(20_000); change { if (it.running) it.cancelled() else it } }
    }

    override fun onActivityPaused(activity: Activity) { leftDialog?.cancel() }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}

    companion object {
        /**
         * True once after an update the user started here. Android brings up whatever app was used before
         * Foyer then; the accessibility service opens Foyer instead.
         */
        var reopen = false

        private const val NAME = "name"
        private const val VERSION = "version"
        private const val CODE = "code"
        private const val REQUIRED = "required"
        private const val SNOOZED_BOOT = "snoozed_boot"
        private const val RUNNING = "running"
        private const val REQUIRED_BELOW = "app.foyer.tv.REQUIRED_BELOW"
    }
}

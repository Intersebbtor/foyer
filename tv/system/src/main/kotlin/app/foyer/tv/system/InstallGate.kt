package app.foyer.tv.system

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import app.foyer.tv.core.ApkInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Decides when Android's install dialog may appear. An update the phone sends on its own waits until
 * Foyer is on screen, so it never covers a film. If the permission "install unknown apps" is missing,
 * the matching setting opens once and the install goes on when the user comes back.
 * State is touched on the main thread only.
 */
internal class InstallGate(private val context: Context, private val installer: () -> ApkInstaller) :
    Application.ActivityLifecycleCallbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var visible = false
    private var pending: String? = null
    private var askedForPermission = false

    /** False if the TV has no screen for this permission. */
    var settingOpened = false
        private set

    init { (context as? Application)?.registerActivityLifecycleCallbacks(this) }

    /** Throws [SecurityException] if Foyer is on screen (or need not be) but may not install. */
    suspend fun request(name: String, whenVisible: Boolean) = withContext(Dispatchers.Main.immediate) {
        askedForPermission = false
        when {
            whenVisible && !visible -> pending = name
            installer().canInstall() -> { pending = null; installer().install(name) }
            else -> { pending = name; askForPermission(); throw SecurityException("installing apps is not allowed") }
        }
    }

    override fun onActivityResumed(activity: Activity) {
        visible = true
        val name = pending ?: return
        when {
            installer().canInstall() -> { pending = null; scope.launch { installer().install(name) } }
            !askedForPermission -> askForPermission()
            else -> pending = null // the user came back without allowing it
        }
    }

    override fun onActivityPaused(activity: Activity) { visible = false }

    private fun askForPermission() {
        askedForPermission = true
        settingOpened = runCatching { context.startActivity(installer().permissionSettingsIntent()) }.isSuccess
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityStarted(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}

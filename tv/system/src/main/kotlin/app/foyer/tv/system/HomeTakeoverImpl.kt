package app.foyer.tv.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import app.foyer.tv.core.HomeTakeover
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * [serviceEnabled] is true while the service is connected or listed as enabled in system settings.
 * Updates live through a settings observer and the service connection state.
 */
internal class HomeTakeoverImpl(private val context: Context) : HomeTakeover {
    private val component = ComponentName(context, FoyerAccessibilityService::class.java)
    private val state = MutableStateFlow(computeListed())
    override val serviceEnabled: StateFlow<Boolean> = state

    init {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { recompute() }
        }
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer,
        )
        context.contentResolver.registerContentObserver(
            Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, observer,
        )
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            SystemBridge.service.collect { recompute() }
        }
    }

    private fun recompute() { state.value = SystemBridge.service.value != null || computeListed() }

    private fun computeListed(): Boolean {
        val cr = context.contentResolver
        if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) return false
        val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any {
            val c = ComponentName.unflattenFromString(it)
            c == component
        }
    }

    /**
     * Some Android TV builds (e.g. SHIELD on Android 11) route ACCESSIBILITY_SETTINGS to a
     * framework stub that only says "no app can do this". Then open the main settings instead;
     * the onboarding text names the path (Geräteeinstellungen → Bedienungshilfen).
     */
    override fun accessibilitySettingsIntent(): Intent {
        val direct = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        val target = direct.resolveActivity(context.packageManager)?.packageName
        val usable = target != null && target !in STUB_PACKAGES
        return (if (usable) direct else Intent(Settings.ACTION_SETTINGS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private companion object {
        val STUB_PACKAGES = setOf("com.google.android.tv.frameworkpackagestubs", "com.android.tv.frameworkpackagestubs")
    }
}

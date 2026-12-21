package app.foyer.tv

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.foyer.tv.home.HomeModule
import app.foyer.tv.link.LinkModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Lets the companion's setup wizard finish the setup over adb. The manifest requires
 * `android.permission.DUMP`, which the adb shell holds and installed apps do not.
 *
 * - [ACTION_PREPARE]: skip the on-screen onboarding, the wizard did the same steps.
 * - [ACTION_PAIR] with [EXTRA_PHONE] = certificate fingerprint of the phone: opens a pairing window
 *   for exactly this phone and returns the pairing link as broadcast result data.
 */
class SetupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PREPARE -> {
                HomeModule.skipOnboarding()
                resultCode = Activity.RESULT_OK
            }
            ACTION_PAIR -> {
                val phone = intent.getStringExtra(EXTRA_PHONE)?.takeIf { it.isNotBlank() } ?: return
                val pending = goAsync()
                CoroutineScope(Dispatchers.Default).launch {
                    try {
                        val link = LinkModule.pairingLinkFor(phone)
                        if (link != null) pending.setResult(Activity.RESULT_OK, link, null)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_PREPARE = "app.foyer.tv.setup.PREPARE"
        const val ACTION_PAIR = "app.foyer.tv.setup.PAIR"
        const val EXTRA_PHONE = "phone"
    }
}

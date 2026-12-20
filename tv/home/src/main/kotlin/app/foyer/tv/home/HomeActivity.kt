package app.foyer.tv.home

import app.foyer.protocol.tr

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import app.foyer.tv.home.onboarding.OnboardingActivity
import app.foyer.tv.home.settings.SettingsActivity
import app.foyer.tv.home.ui.HomeScreen
import app.foyer.tv.home.ui.HomeState

/** The launcher. HOME + LEANBACK_LAUNCHER entry point. */
class HomeActivity : ComponentActivity() {
    private val state = HomeState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { app.foyer.tv.core.Localized {
            BackHandler { state.requestReset() }
            HomeScreen(
                state = state,
                onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                onLaunchFailed = { label ->
                    Toast.makeText(this, tr("„$label“ lässt sich nicht öffnen.", "\"$label\" cannot be opened."), Toast.LENGTH_SHORT).show()
                },
            )
        } }
        if (savedInstanceState == null && !HomeModule.prefs.onboardingDone) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while Foyer is in front: back to the first tile, close menus.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            state.menu = null
            state.requestReset()
        }
    }

    override fun onResume() {
        super.onResume()
        HomeModule.catalog.refresh()
        HomeModule.content.refresh()
    }
}

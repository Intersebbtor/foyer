package app.foyer.tv.home.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

/** TV settings (MVP §3.1). Opened from the gear on the home screen. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { app.foyer.tv.core.Localized { SettingsScreen(onClose = ::finish) } }
    }
}

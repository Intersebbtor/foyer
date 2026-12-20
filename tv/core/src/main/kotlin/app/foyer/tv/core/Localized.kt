package app.foyer.tv.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import app.foyer.protocol.I18n

/** Redraws everything below when the UI language changes. */
@Composable
fun Localized(content: @Composable () -> Unit) {
    val german by I18n.german.collectAsState()
    key(german) { content() }
}

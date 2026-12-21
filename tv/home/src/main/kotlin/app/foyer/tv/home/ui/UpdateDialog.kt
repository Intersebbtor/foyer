package app.foyer.tv.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.foyer.protocol.tr
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.UpdateOffer

/** Asks on the home screen whether the update from the phone may go in now. */
@Composable
fun UpdateDialog(offer: UpdateOffer) {
    val updates = FoyerGraph.selfUpdate
    FoyerDialog(
        tr("Foyer ${offer.version} ist da", "Foyer ${offer.version} is here"),
        onDismiss = updates::later,
        subtitle = when {
            offer.error != null -> tr("Das Update hat nicht geklappt: ${offer.error}", "The update did not work: ${offer.error}")
            offer.required -> tr("Dieses Update ist nötig, damit Foyer weiter funktioniert.", "Foyer needs this update to keep working.")
            else -> null
        },
    ) { first ->
        SettingItem(
            if (offer.error != null) tr("Nochmal versuchen", "Try again") else tr("Jetzt aktualisieren", "Update now"),
            Modifier.firstFocus(first, true),
            subtitle = tr("Im nächsten Fenster bestätigen, dort ist „Abbrechen“ vorgewählt", "Confirm in the next window, \"Cancel\" is preselected there"),
            onClick = updates::installNow,
        )
        if (offer.canPostpone) {
            SettingItem(
                tr("Später", "Later"),
                subtitle = tr("Foyer fragt beim nächsten Einschalten wieder. Selbst starten: Einstellungen → Update", "Foyer asks again the next time you turn on the TV. Start it yourself: Settings → Update"),
                onClick = updates::later,
            )
        }
    }
}

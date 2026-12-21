package app.foyer.companion.ui

import app.foyer.protocol.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Tab
import app.foyer.companion.setup.SetupStep
import app.foyer.companion.setup.TvCandidate
import app.foyer.companion.setup.TvFinder
import app.foyer.companion.setup.WizardPage
import app.foyer.companion.setup.WizardState

/** Brings Foyer onto a TV without a computer. All steps live in [app.foyer.companion.setup.SetupWizard]. */
@Composable
fun SetupScreen(vm: AppViewModel, s: WizardState) {
    val w = vm.wizard
    BackHandler { w.back() }
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(w::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Zurück", "Back")) }
            Text(tr("Foyer einrichten", "Set up Foyer"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (s.page) {
                WizardPage.WELCOME -> Welcome(vm)
                WizardPage.FIND -> Find(vm)
                WizardPage.DEBUGGING -> Debugging(s)
                WizardPage.READY -> Ready(vm, s)
                WizardPage.WORK -> Work(vm, s)
                WizardPage.DONE -> Done(vm, s)
            }
            Spacer(Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Headline(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
private fun Numbered(n: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(26.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f).padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Welcome(vm: AppViewModel) {
    Headline(
        tr("Foyer auf deinen Fernseher bringen", "Bring Foyer to your TV"),
        tr("Diese App installiert Foyer auf dem Fernseher und richtet alles ein. Ohne Computer, ohne Konto, nur im Heimnetz.",
            "This app installs Foyer on your TV and sets everything up. No computer, no account, home network only."),
    )
    Panel {
        Text(tr("Das brauchst du", "What you need"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Numbered(1, tr("Einen eingeschalteten Android-Fernseher oder eine TV-Box, mit Android 11 oder neuer", "An Android TV or TV box, switched on, with Android 11 or newer"))
        Numbered(2, tr("Handy und Fernseher im selben Heimnetz", "Phone and TV in the same home network"))
        Numbered(3, tr("Die Fernbedienung, für zwei kurze Schritte am Fernseher", "The remote, for two short steps on the TV"))
        Numbered(4, tr("Andere Launcher (z. B. Projectivy) und Tasten-Apps (z. B. Button Mapper) am Fernseher ausschalten, falls vorhanden. Sie können die Einrichtung stören", "Other launchers (e.g. Projectivy) and button apps (e.g. Button Mapper) switched off on the TV, if you have any. They can get in the way of the setup"))
    }
    PrimaryButton(tr("Los geht's", "Get started"), { vm.wizard.goTo(WizardPage.FIND) })
    OutlinedButton(vm::openPairingInstead, Modifier.fillMaxWidth()) {
        Text(tr("Foyer ist schon auf dem Fernseher", "Foyer is already on the TV"))
    }
}

@Composable
private fun Find(vm: AppViewModel) {
    var found by remember { mutableStateOf<List<TvCandidate>>(emptyList()) }
    var manual by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.wizard.candidates().collect { found = it } }

    Headline(
        tr("Welcher Fernseher?", "Which TV?"),
        tr("Schalte den Fernseher ein. Er erscheint dann hier.", "Switch the TV on. It then shows up here."),
    )
    found.forEach { tv ->
        Card(Modifier.fillMaxWidth().clickable { vm.wizard.choose(tv) }, shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(tv.name ?: tr("Gerät ohne Namen", "Unnamed device"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${tv.host} · " + if (tv.debugging) tr("bereit", "ready") else tr("ein Schritt am Fernseher fehlt noch", "one step on the TV left"),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (tv.debugging) FoyerColors.Success else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(tr("Suche im Heimnetz …", "Searching your home network …"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (!manual) {
        TextButton({ manual = true }) { Text(tr("Nicht dabei? Adresse eingeben", "Not listed? Enter the address")) }
    } else {
        val parsed = TvFinder.parseAddress(address)
        OutlinedTextField(
            address, { address = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(tr("Adresse, z. B. 192.168.1.20", "Address, e.g. 192.168.1.20")) },
            supportingText = { Text(tr("Am Fernseher unter Einstellungen → Netzwerk", "On the TV under Settings → Network")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        PrimaryButton(tr("Weiter", "Next"), {
            parsed?.let { (host, port) -> vm.wizard.choose(TvCandidate(host, null, debugging = false, port = port)) }
        }, enabled = parsed != null)
    }
}

@Composable
private fun Debugging(s: WizardState) {
    Headline(
        tr("Netzwerk-Debugging einschalten", "Switch on network debugging"),
        tr("So darf dein Handy Foyer installieren. Nimm die Fernbedienung und öffne am Fernseher die Einstellungen:",
            "This lets your phone install Foyer. Take the remote and open the settings on the TV:"),
    )
    Panel {
        Numbered(1, tr("Geräteeinstellungen (oder „System“) → Info", "Device Preferences (or \"System\") → About"))
        Numbered(2, tr("Ganz unten 7-mal auf „Build“ drücken, bis „Du bist jetzt Entwickler“ erscheint", "At the bottom, press \"Build\" 7 times until \"You are now a developer\" appears"))
        Numbered(3, tr("Eine Ebene zurück → Entwickleroptionen", "Go back one level → Developer options"))
        Numbered(4, tr("„Netzwerk-Debugging“ einschalten. Gibt es das nicht, dann „USB-Debugging“.", "Switch on \"Network debugging\". If there is none, \"USB debugging\"."))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(tr("Warte auf ${s.tv?.name ?: s.tv?.host}. Hier geht es von selbst weiter.", "Waiting for ${s.tv?.name ?: s.tv?.host}. This continues by itself."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        tr("Bietet der Fernseher nur „Kabelloses Debugging“ mit Kopplungscode, installiere Foyer direkt am Fernseher. Die Anleitung steht auf der GitHub-Seite von Foyer.",
            "If the TV only offers \"Wireless debugging\" with a pairing code, install Foyer directly on the TV. Foyer's GitHub page explains how."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Ready(vm: AppViewModel, s: WizardState) {
    Headline(
        tr("${s.tv?.name ?: s.tv?.host} ist bereit", "${s.tv?.name ?: s.tv?.host} is ready"),
        tr("Das richtet diese App jetzt am Fernseher ein:", "This app now sets up the following on the TV:"),
    )
    Panel {
        Numbered(1, tr("Foyer installieren", "Install Foyer"))
        Numbered(2, tr("Bedienungshilfe „Foyer“ einschalten, damit die Home-Taste Foyer öffnet und dein Handy als Fernbedienung wirkt", "Switch on the accessibility service \"Foyer\", so that the Home button opens Foyer and your phone works as a remote"))
        Numbered(3, tr("Foyer erlauben, TV-Programme zu lesen (für „Weiterschauen“) und Apps zu installieren, die du vom Handy schickst", "Allow Foyer to read TV programs (for \"continue watching\") and to install apps you send from the phone"))
        Numbered(4, tr("Dieses Handy koppeln", "Pair this phone"))
    }
    Text(tr("Dein bisheriger Startbildschirm bleibt installiert. Deinstallierst du Foyer, ist alles wie vorher.", "Your current home screen stays installed. Uninstall Foyer and everything is as before."),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    PrimaryButton(tr("Jetzt einrichten", "Set up now"), vm.wizard::start)
}

@Composable
private fun Work(vm: AppViewModel, s: WizardState) {
    Headline(tr("Foyer wird eingerichtet", "Setting up Foyer"), tr("Lass die App offen, bis alles fertig ist.", "Keep the app open until everything is done."))
    if (s.waitingForTv) {
        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("Jetzt am Fernseher bestätigen", "Now confirm on the TV"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(tr("Der Fernseher fragt, ob er Debugging zulassen soll. Wähle dort „Erlauben“ oder „Zulassen“.", "The TV asks whether to allow debugging. Choose \"Allow\" or \"OK\" there."), style = MaterialTheme.typography.bodyLarge)
                Text(tr("Erscheint nichts, verdeckt vielleicht ein anderer Launcher wie Projectivy die Frage. Schalte ihn aus: Einstellungen → Bedienungshilfen.", "If nothing shows up, another launcher such as Projectivy may block the question. Switch it off under Settings → Accessibility."),
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(vm.wizard::start, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(tr("Keine Frage zu sehen? Nochmal fragen", "No question on the TV? Ask again"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    Panel {
        listOf(
            SetupStep.CONNECT to tr("Mit dem Fernseher verbinden", "Connect to the TV"),
            SetupStep.INSTALL to tr("Foyer installieren", "Install Foyer"),
            SetupStep.PERMISSIONS to tr("Home-Taste und Erlaubnisse einrichten", "Set up the Home button and permissions"),
            SetupStep.START to tr("Foyer starten", "Start Foyer"),
            SetupStep.PAIR to tr("Handy koppeln", "Pair the phone"),
        ).forEach { (step, label) ->
            val running = step == s.step && s.error == null
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    when {
                        step < s.step -> Icon(Icons.Rounded.Check, tr("Fertig", "Done"), tint = FoyerColors.Success)
                        running -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                        else -> Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge,
                        color = if (step <= s.step) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (running && s.progress > 0f && s.progress < 1f) {
                        LinearProgressIndicator({ s.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                    }
                }
            }
        }
    }
    s.error?.let {
        ErrorCard(it)
        PrimaryButton(tr("Nochmal versuchen", "Try again"), vm.wizard::start)
        if (s.step == SetupStep.PAIR) OutlinedButton(vm::openPairingInstead, Modifier.fillMaxWidth()) {
            Text(tr("Mit QR-Code koppeln", "Pair with QR code"))
        }
    }
}

@Composable
private fun Done(vm: AppViewModel, s: WizardState) {
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Text(tr("Fertig!", "All done!"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(tr("Foyer läuft auf „${s.tv?.name ?: s.tv?.host}“ und ist mit diesem Handy gekoppelt.", "Foyer runs on \"${s.tv?.name ?: s.tv?.host}\" and is paired with this phone."),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
    }
    Panel {
        Text(tr("Zum Schluss", "One last thing"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(tr("Schalte das Debugging in den Entwickleroptionen am Fernseher wieder aus. Foyer braucht es nicht mehr, auch nicht für Updates.",
            "Switch debugging off again in the TV's developer options. Foyer no longer needs it, not even for updates."),
            style = MaterialTheme.typography.bodyLarge)
    }
    PrimaryButton(tr("Startseite anpassen", "Customize the home screen"), { vm.wizard.close(); vm.selectTab(Tab.Launcher) })
    OutlinedButton({ vm.wizard.close(); vm.selectTab(Tab.Remote) }, Modifier.fillMaxWidth()) {
        Text(tr("Fernbedienung öffnen", "Open the remote"))
    }
}

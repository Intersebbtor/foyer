package app.foyer.companion.ui

import app.foyer.protocol.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Button
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Conn
import app.foyer.companion.data.ConnectorProvider
import app.foyer.protocol.PairedTv

@Composable
fun DevicesScreen(vm: AppViewModel) {
    val tvs by vm.tvs.collectAsState()
    val active by vm.activeFingerprint.collectAsState()
    val conn by vm.conn.collectAsState()
    val deviceName by vm.deviceName.collectAsState()
    val activeSession by vm.activeSession.collectAsState()
    val tvUpdate by vm.tvUpdate.collectAsState()
    var confirmRemove by remember { mutableStateOf<PairedTv?>(null) }
    var editName by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle(tr("Fernseher", "TV"), Modifier.padding(horizontal = 0.dp)) }

        if (activeSession != null) tvUpdate?.let { u ->
            item(key = "tv-update") {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(tr("Update für den Fernseher", "Update for the TV"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (u.sent) tr("Foyer ${u.to} liegt am Fernseher bereit. Öffne dort Foyer und wähle „Aktualisieren“.", "Foyer ${u.to} is ready on the TV. Open Foyer there and choose \"Update\".")
                            else tr("Foyer ${u.from} → ${u.to}. Das Update steckt in dieser App und geht direkt an den Fernseher, ohne Internet.",
                            "Foyer ${u.from} → ${u.to}. The update ships inside this app and goes straight to the TV, no internet needed."),
                            style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = { vm.updateTv() }, enabled = !u.running) {
                            Text(if (u.running) tr("Wird gesendet …", "Sending …") else if (u.sent) tr("Nochmal senden", "Send again") else tr("Fernseher aktualisieren", "Update TV"))
                        }
                    }
                }
            }
        }

        activeSession?.let { live ->
            item(key = "stremio") { app.foyer.companion.stremio.StremioSettingsSection(live) }
        }

        if (tvs.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Tv, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(tr("Noch kein Fernseher gekoppelt", "No TV paired yet"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            tr("Diese App bringt Foyer auf deinen Fernseher. Ist Foyer dort schon installiert, kopple es mit dem QR-Code.", "This app brings Foyer to your TV. If Foyer is already installed there, pair it with the QR code."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        items(tvs, key = { it.fingerprint }) { tv ->
            val isActive = tv.fingerprint == active
            TvCard(tv, isActive, if (isActive) conn else null,
                onConnect = { vm.connectTo(tv) }, onRemove = { confirmRemove = tv }, onRetry = vm::retryNow)
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(tr("Foyer auf einem Fernseher einrichten", "Set up Foyer on a TV"), vm.wizard::open)
                OutlinedButton(vm::openPairing, Modifier.fillMaxWidth().height(52.dp)) {
                    Text(tr("Mit QR-Code oder Code koppeln", "Pair with QR code or code"))
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)); SectionLabel(tr("Dieses Handy", "This phone")) }
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Gerätename", "Device name"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(deviceName, style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton({ editName = true }) { Text(tr("Ändern", "Change")) }
                }
            }
        }
        item {
            Text(
                tr("So heißt dieses Handy auf dem Fernseher. Alles bleibt im Heimnetz, es gibt kein Konto und keine Cloud.", "This is the phone's name on the TV. Everything stays in your home network: no account, no cloud."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        item {
            val language by vm.language.collectAsState()
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Sprache dieser App", "Language of this app"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            app.foyer.protocol.AppLanguage.SYSTEM to tr("Wie Handy", "Like phone"),
                            app.foyer.protocol.AppLanguage.DE to "Deutsch",
                            app.foyer.protocol.AppLanguage.EN to "English",
                        ).forEach { (value, label) ->
                            FilterChip(selected = language == value, onClick = { vm.setLanguage(value) }, label = { Text(label) })
                        }
                    }
                    Text(tr("Die Sprache am Fernseher stellst du dort ein: Einstellungen → Darstellung.", "Set the TV's language on the TV: Settings → Appearance."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (ConnectorProvider.isFake) {
            item { Spacer(Modifier.height(8.dp)); SectionLabel(tr("Demo (Fake-Fernseher)", "Demo (fake TV)")) }
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ vm.demoFocus(true) }, Modifier.weight(1f)) { Text(tr("Textfeld ein", "Text field on")) }
                            OutlinedButton({ vm.demoFocus(false) }, Modifier.weight(1f)) { Text(tr("Textfeld aus", "Text field off")) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(vm::demoConflict, Modifier.weight(1f)) { Text(tr("Konflikt", "Conflict")) }
                            OutlinedButton(vm::demoDisconnect, Modifier.weight(1f)) { Text(tr("Trennen", "Disconnect")) }
                        }
                        Text(
                            tr("Fehlerfälle beim Koppeln: Code 000000 falsch, 111111 abgelehnt, IP 192.0.2.1 nicht erreichbar.", "Pairing error cases: code 000000 wrong, 111111 declined, IP 192.0.2.1 unreachable."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(4.dp),
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    confirmRemove?.let { tv ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(tr("„${tv.name}“ entfernen?", "Remove \"${tv.name}\"?")) },
            text = { Text(tr("Dieses Handy wird nicht mehr automatisch verbunden. Zum erneuten Verbinden musst du neu koppeln.", "This phone will no longer connect automatically. To connect again, you need to pair again.")) },
            confirmButton = { TextButton({ vm.removeTv(tv); confirmRemove = null }) { Text(tr("Entfernen", "Remove"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirmRemove = null }) { Text(tr("Abbrechen", "Cancel")) } },
        )
    }
    if (editName) {
        var text by remember { mutableStateOf(deviceName) }
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text(tr("Gerätename", "Device name")) },
            text = {
                OutlinedTextField(text, { text = it.take(40) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
            },
            confirmButton = { TextButton({ vm.setDeviceName(text); editName = false }) { Text(tr("Speichern", "Save")) } },
            dismissButton = { TextButton({ editName = false }) { Text(tr("Abbrechen", "Cancel")) } },
        )
    }
}

@Composable
private fun TvCard(tv: PairedTv, isActive: Boolean, conn: Conn?, onConnect: () -> Unit, onRemove: () -> Unit, onRetry: () -> Unit) {
    val (statusText, statusColor) = when (conn) {
        is Conn.Connected -> tr("Verbunden", "Connected") to Color(0xFF6FCF97)
        is Conn.Connecting -> tr("Verbinde …", "Connecting …") to MaterialTheme.colorScheme.primary
        is Conn.Failed -> (if (conn.repair) tr("Neu koppeln nötig", "Needs pairing again") else tr("Nicht erreichbar", "Not reachable")) to MaterialTheme.colorScheme.error
        else -> tr("Nicht verbunden", "Not connected") to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(tv.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("${tv.host}:${tv.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onRemove) { Icon(Icons.Rounded.DeleteOutline, tr("Entfernen", "Remove"), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(statusColor, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(statusText, color = statusColor, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (!isActive) TextButton(onConnect) { Text(tr("Verbinden", "Connect")) }
                else if (conn is Conn.Failed && !conn.repair) TextButton(onRetry) { Text(tr("Erneut versuchen", "Try again")) }
            }
        }
    }
}
package app.foyer.companion.ui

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
    var confirmRemove by remember { mutableStateOf<PairedTv?>(null) }
    var editName by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle("Fernseher", Modifier.padding(horizontal = 0.dp)) }

        activeSession?.let { live ->
            item(key = "stremio") { app.foyer.companion.stremio.StremioSettingsSection(live) }
        }

        if (tvs.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Tv, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Noch kein Fernseher gekoppelt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Öffne am Fernseher in Foyer „Mit Handy koppeln“ und scanne den QR-Code mit der Kamera-App.",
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
            PrimaryButton("Neuen Fernseher koppeln", vm::openPairing)
        }

        item { Spacer(Modifier.height(8.dp)); SectionLabel("Dieses Handy") }
        item {
            Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Gerätename", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(deviceName, style = MaterialTheme.typography.bodyLarge)
                    }
                    TextButton({ editName = true }) { Text("Ändern") }
                }
            }
        }
        item {
            Text(
                "So heißt dieses Handy auf dem Fernseher. Alles bleibt im Heimnetz, es gibt kein Konto und keine Cloud.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (ConnectorProvider.isFake) {
            item { Spacer(Modifier.height(8.dp)); SectionLabel("Demo (Fake-Fernseher)") }
            item {
                Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ vm.demoFocus(true) }, Modifier.weight(1f)) { Text("Textfeld ein") }
                            OutlinedButton({ vm.demoFocus(false) }, Modifier.weight(1f)) { Text("Textfeld aus") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(vm::demoConflict, Modifier.weight(1f)) { Text("Konflikt") }
                            OutlinedButton(vm::demoDisconnect, Modifier.weight(1f)) { Text("Trennen") }
                        }
                        Text(
                            "Fehlerfälle beim Koppeln: Code 000000 falsch, 111111 abgelehnt, IP 192.0.2.1 nicht erreichbar.",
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
            title = { Text("„${tv.name}“ entfernen?") },
            text = { Text("Dieses Handy wird nicht mehr automatisch verbunden. Zum erneuten Verbinden musst du neu koppeln.") },
            confirmButton = { TextButton({ vm.removeTv(tv); confirmRemove = null }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirmRemove = null }) { Text("Abbrechen") } },
        )
    }
    if (editName) {
        var text by remember { mutableStateOf(deviceName) }
        AlertDialog(
            onDismissRequest = { editName = false },
            title = { Text("Gerätename") },
            text = {
                OutlinedTextField(text, { text = it.take(40) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
            },
            confirmButton = { TextButton({ vm.setDeviceName(text); editName = false }) { Text("Speichern") } },
            dismissButton = { TextButton({ editName = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun TvCard(tv: PairedTv, isActive: Boolean, conn: Conn?, onConnect: () -> Unit, onRemove: () -> Unit, onRetry: () -> Unit) {
    val (statusText, statusColor) = when (conn) {
        is Conn.Connected -> "Verbunden" to Color(0xFF6FCF97)
        is Conn.Connecting -> "Verbinde …" to MaterialTheme.colorScheme.primary
        is Conn.Failed -> (if (conn.repair) "Neu koppeln nötig" else "Nicht erreichbar") to MaterialTheme.colorScheme.error
        else -> "Nicht verbunden" to MaterialTheme.colorScheme.onSurfaceVariant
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
                IconButton(onRemove) { Icon(Icons.Rounded.DeleteOutline, "Entfernen", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(statusColor, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(statusText, color = statusColor, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (!isActive) TextButton(onConnect) { Text("Verbinden") }
                else if (conn is Conn.Failed && !conn.repair) TextButton(onRetry) { Text("Erneut versuchen") }
            }
        }
    }
}
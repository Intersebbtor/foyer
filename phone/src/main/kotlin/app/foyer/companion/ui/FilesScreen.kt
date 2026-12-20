package app.foyer.companion.ui

import app.foyer.protocol.tr

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Conn
import app.foyer.companion.Transfer
import app.foyer.companion.TransferState
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InstallState
import app.foyer.protocol.model.InstallStatus
import app.foyer.protocol.model.ReceivedFile

@Composable
fun FilesScreen(vm: AppViewModel) {
    val conn by vm.conn.collectAsState()
    val files by vm.files.collectAsState()
    val transfers by vm.transfers.collectAsState()
    val install by vm.installStatus.collectAsState()
    val share by vm.pendingShare.collectAsState()
    val ctx = LocalContext.current
    val connected = conn is Conn.Connected
    var deleting by remember { mutableStateOf<ReceivedFile?>(null) }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.upload(uris, FileTarget.INBOX)
    }
    val pickWallpaper = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.upload(listOf(uri), FileTarget.WALLPAPER)
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            ScreenTitle(tr("Dateien", "Files"), Modifier.padding(horizontal = 0.dp)) {
                IconButton(vm::refreshFiles, enabled = connected) { Icon(Icons.Rounded.Refresh, tr("Aktualisieren", "Refresh")) }
            }
        }
        if (!connected) item { ErrorCard(tr("Nicht mit dem Fernseher verbunden. Dateien lassen sich erst senden, wenn die Verbindung steht.", "Not connected to the TV. You can send files once the connection is up.")) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    { pickFiles.launch(arrayOf("*/*")) }, Modifier.weight(1f).height(56.dp), enabled = connected,
                    shape = MaterialTheme.shapes.medium,
                ) { Icon(Icons.Rounded.UploadFile, null); Spacer(Modifier.width(8.dp)); Text(tr("Dateien senden", "Send files")) }
                FilledTonalButton(
                    { pickWallpaper.launch(arrayOf("image/*")) }, Modifier.weight(1f).height(56.dp), enabled = connected,
                    shape = MaterialTheme.shapes.medium,
                ) { Icon(Icons.Rounded.Wallpaper, null); Spacer(Modifier.width(8.dp)); Text(tr("Als Hintergrund", "As wallpaper")) }
            }
        }
        item {
            Text(tr("Tipp: In jeder App über „Teilen“ und „Foyer“ direkt an den Fernseher senden.", "Tip: in any app, use \"Share\" → \"Foyer\" to send straight to the TV."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp))
        }

        if (transfers.isNotEmpty()) {
            item {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionLabel(tr("Übertragungen", "Transfers")) }
                    if (transfers.any { it.state == TransferState.Done || it.state == TransferState.Failed })
                        TextButton(vm::clearFinishedTransfers) { Text(tr("Fertige entfernen", "Clear finished")) }
                }
            }
            items(transfers.reversed(), key = { it.id }) { TransferCard(it) }
        }

        item { Spacer(Modifier.height(4.dp)); SectionLabel(tr("Auf dem Fernseher (Download/Foyer)", "On the TV (Download/Foyer)")) }
        if (files.isEmpty()) {
            item {
                Text(if (connected) tr("Noch keine Dateien empfangen.", "No files received yet.") else tr("Keine Daten.", "No data."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp))
            }
        }
        items(files, key = { it.name }) { f ->
            FileCard(f, install[f.name], connected, onInstall = { vm.installFile(f) }, onOpen = { vm.openFile(f) }, onDelete = { deleting = f })
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr("„${f.name}“ löschen?", "Delete \"${f.name}\"?")) },
            text = { Text(tr("Die Datei wird vom Fernseher gelöscht. Auf dem Handy bleibt sie erhalten.", "The file is deleted from the TV. It stays on your phone.")) },
            confirmButton = { TextButton({ vm.deleteFile(f); deleting = null }) { Text(tr("Löschen", "Delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr("Abbrechen", "Cancel")) } },
        )
    }

    if (share.isNotEmpty()) {
        val firstIsImage = remember(share) { ctx.contentResolver.getType(share.first())?.startsWith("image/") == true }
        AlertDialog(
            onDismissRequest = vm::dismissShare,
            title = { Text(if (share.size == 1) tr("Datei an Fernseher senden?", "Send file to the TV?") else tr("${share.size} Dateien an Fernseher senden?", "Send ${share.size} files to the TV?")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!connected) ErrorCard(tr("Nicht mit dem Fernseher verbunden.", "Not connected to the TV."))
                    Text(tr("Sie landen im Ordner Download/Foyer auf dem Fernseher.", "They go to the Download/Foyer folder on the TV."))
                }
            },
            confirmButton = { TextButton({ vm.sendShared(FileTarget.INBOX) }, enabled = connected) { Text(tr("Senden", "Send")) } },
            dismissButton = {
                Row {
                    if (share.size == 1 && firstIsImage) TextButton({ vm.sendShared(FileTarget.WALLPAPER) }, enabled = connected) { Text(tr("Als Hintergrund", "As wallpaper")) }
                    TextButton(vm::dismissShare) { Text(tr("Abbrechen", "Cancel")) }
                }
            },
        )
    }
}

@Composable
private fun TransferCard(t: Transfer) {
    val progress = if (t.size > 0) (t.sent.toFloat() / t.size).coerceIn(0f, 1f) else 0f
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.name, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                when (t.state) {
                    TransferState.Done -> Icon(Icons.Rounded.CheckCircle, tr("Fertig", "Done"), tint = FoyerColors.Success)
                    else -> {}
                }
            }
            when (t.state) {
                TransferState.Queued -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tr("Wartet …", "Waiting …"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TransferState.Running -> {
                    if (t.size > 0) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(
                        if (t.size > 0) tr("${formatSize(t.sent)} von ${formatSize(t.size)} (${(progress * 100).toInt()} %)", "${formatSize(t.sent)} of ${formatSize(t.size)} (${(progress * 100).toInt()} %)") else formatSize(t.sent),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TransferState.Done -> Text(
                    (if (t.target == FileTarget.WALLPAPER) tr("Als Hintergrund gesetzt", "Set as wallpaper") else tr("Gesendet", "Sent")) + " · ${formatSize(if (t.size > 0) t.size else t.sent)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TransferState.Failed -> Text(t.error ?: tr("Fehlgeschlagen", "Failed"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun FileCard(f: ReceivedFile, status: InstallStatus?, connected: Boolean, onInstall: () -> Unit, onOpen: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val icon = when {
        f.isApk -> Icons.Rounded.Android
        f.mime.startsWith("image/") -> Icons.Rounded.Image
        f.mime.startsWith("video/") -> Icons.Rounded.Movie
        else -> Icons.Rounded.InsertDriveFile
    }
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(f.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                Text(
                    "${formatSize(f.size)} · " + DateUtils.getRelativeTimeSpanString(f.receivedAtEpochMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (status?.state) {
                    InstallState.PENDING -> Text(tr("Installation läuft … am Fernseher bestätigen", "Installing … confirm on the TV"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    InstallState.SUCCESS -> Text(tr("Installiert", "Installed"), style = MaterialTheme.typography.bodySmall, color = FoyerColors.Success)
                    InstallState.FAILURE -> Text(tr("Installation fehlgeschlagen", "Installation failed"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    null -> {}
                }
            }
            if (f.isApk) TextButton(onInstall, enabled = connected && status?.state != InstallState.PENDING) { Text(tr("Installieren", "Install")) }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, tr("Mehr", "More")) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text(tr("Am Fernseher öffnen", "Open on the TV")) }, enabled = connected, onClick = { menu = false; onOpen() })
                    DropdownMenuItem(
                        text = { Text(tr("Löschen", "Delete"), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                        enabled = connected, onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

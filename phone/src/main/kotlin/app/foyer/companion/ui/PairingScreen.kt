package app.foyer.companion.ui

import app.foyer.protocol.tr

import android.content.Intent
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.foyer.companion.AppViewModel
import app.foyer.companion.PairState
import app.foyer.companion.data.DiscoveredTv
import app.foyer.protocol.FoyerLink

@Composable
fun PairingScreen(vm: AppViewModel) {
    val state by vm.pair.collectAsState()
    BackHandler { if (state is PairState.Idle) vm.closePairing() else vm.openPairing() }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(vm::closePairing) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Zurück", "Back")) }
            Text(tr("Fernseher koppeln", "Pair TV"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        when (val s = state) {
            is PairState.Working -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) { BusyBox(s.text) }
            is PairState.Check -> CheckCode(s.checkCode)
            is PairState.Failed -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ErrorCard(s.message)
                PrimaryButton(tr("Nochmal versuchen", "Try again"), vm::openPairing)
            }
            PairState.Idle -> PairingForm(vm)
        }
    }
}

@Composable
private fun CheckCode(code: String) {
    val spaced = code.chunked(3).joinToString(" ")
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(tr("Prüfcode", "Verification code"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(spaced, fontSize = 52.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, letterSpacing = 4.sp)
        Spacer(Modifier.height(24.dp))
        Text(
            tr("Auf dem Fernseher muss derselbe Code stehen. Bestätige ihn dort mit der Fernbedienung.", "The TV must show the same code. Confirm it there with the remote."),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(32.dp))
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(tr("Warte auf Bestätigung am Fernseher …", "Waiting for confirmation on the TV …"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PairingForm(vm: AppViewModel) {
    val ctx = LocalContext.current
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(FoyerLink.DEFAULT_PORT.toString()) }
    var code by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<DiscoveredTv>>(emptyList()) }
    var cameraFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.discovery().collect { found = it } }

    val portValue = port.toIntOrNull()
    val canPair = host.isNotBlank() && code.length == 6 && portValue != null && portValue in 1..65535

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.QrCodeScanner, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Mit QR-Code (am schnellsten)", "With QR code (fastest)"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    tr("Am Fernseher: Foyer, Einstellungen, „Mit Handy koppeln“. Dann den QR-Code mit der Kamera-App scannen und den Link öffnen.", "On the TV: Foyer, Settings, \"Pair with phone\". Then scan the QR code with your camera app and open the link."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton({
                    cameraFailed = !runCatching {
                        ctx.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.isSuccess
                }) { Text(tr("Kamera öffnen", "Open camera")) }
                if (cameraFailed) Text(tr("Keine Kamera-App gefunden. Öffne sie selbst.", "No camera app found. Please open it yourself."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }

        Spacer(Modifier.height(4.dp))
        SectionLabel(tr("Oder mit Code", "Or with a code"))
        Text(tr("Im Heimnetz gefundene Fernseher", "TVs found in your home network"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp))
        if (found.isEmpty()) {
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(tr("Suche läuft … Wird nichts gefunden, gib die IP-Adresse unten ein.", "Searching … If nothing shows up, enter the IP address below."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        found.forEach { tv ->
            val selected = host == tv.host && port == tv.port.toString()
            Card(
                Modifier.fillMaxWidth().clickable { host = tv.host; port = tv.port.toString() },
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(tv.name, fontWeight = FontWeight.SemiBold)
                        Text("${tv.host}:${tv.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text(tr("IP-Adresse", "IP address"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                host, { host = it.trim() }, Modifier.weight(1f), label = { Text(tr("Adresse, z. B. 192.168.1.20", "Address, e.g. 192.168.1.20")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            OutlinedTextField(
                port, { port = it.filter(Char::isDigit).take(5) }, Modifier.width(96.dp), label = { Text("Port") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
        OutlinedTextField(
            code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(),
            label = { Text(tr("6-stelliger Code vom Fernseher", "6-digit code from the TV")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        PrimaryButton(tr("Koppeln", "Pair"), { vm.pairViaCode(host, portValue ?: FoyerLink.DEFAULT_PORT, code) }, enabled = canPair)
        Spacer(Modifier.height(24.dp))
    }
}

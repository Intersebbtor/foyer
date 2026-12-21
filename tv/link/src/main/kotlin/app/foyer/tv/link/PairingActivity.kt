package app.foyer.tv.link

import app.foyer.protocol.tr
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import app.foyer.protocol.server.PairingState
import app.foyer.protocol.server.PendingConfirmation
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.core.PairedDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/**
 * Pairing screen: QR code + 6-digit code with countdown, check-code confirmation dialog and the
 * list of paired phones. The pairing window is open only while this screen is visible.
 */
class PairingActivity : ComponentActivity() {
    private var startedAtMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val controller = LinkModule.controller ?: run {
            finish()
            return
        }
        setContent {
            app.foyer.tv.core.Localized {
                MaterialTheme(colorScheme = foyerColors()) {
                    PairingScreen(controller, startedAtMs = { startedAtMs })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        startedAtMs = System.currentTimeMillis()
        LinkModule.startService(applicationContext)
        LinkModule.controller?.pairing?.open()
    }

    override fun onStop() {
        // Leaving the screen ends the window; a pending confirmation counts as rejected.
        LinkModule.controller?.pairing?.close()
        super.onStop()
    }
}

@Composable
private fun foyerColors() = darkColorScheme(
    primary = FoyerTokens.AccentDefault,
    onPrimary = FoyerTokens.Background,
    background = FoyerTokens.Background,
    onBackground = FoyerTokens.Text,
    surface = FoyerTokens.Surface,
    onSurface = FoyerTokens.Text,
    onSurfaceVariant = FoyerTokens.TextMuted,
    error = FoyerTokens.Error,
)

@Composable
private fun PairingScreen(controller: LinkController, startedAtMs: () -> Long) {
    val state by controller.pairing.state.collectAsState()
    val serverInfo by controller.serverInfo.collectAsState()
    val devices by controller.pairedDevices.collectAsState()
    val connected by controller.connectedDevices.collectAsState()
    val scope = rememberCoroutineScope()

    Box(
        Modifier
            .fillMaxSize()
            .background(FoyerTokens.Background)
            .padding(horizontal = FoyerTokens.OverscanHorizontal, vertical = FoyerTokens.OverscanVertical),
    ) {
        Column(Modifier.fillMaxSize()) {
            Text(
                tr("Mit Handy koppeln", "Pair with phone"),
                color = FoyerTokens.Text,
                fontSize = FoyerTokens.TitleSize,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                Box(Modifier.weight(2.2f)) {
                    when (val st = state) {
                        is PairingState.Open -> OpenWindow(controller, st, serverInfo != null)
                        PairingState.Closed -> {
                            val newest = devices.filter { it.pairedAtEpochMs >= startedAtMs() }.maxByOrNull { it.pairedAtEpochMs }
                            ClosedWindow(newest) { controller.pairing.open() }
                        }
                    }
                }
                DeviceList(
                    devices = devices,
                    connected = connected.map { it.fingerprint }.toSet(),
                    onRemove = { fp -> scope.launch { controller.unpair(fp) } },
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
        val pending = (state as? PairingState.Open)?.pending
        if (pending != null) {
            ConfirmDialog(pending, onAnswer = { controller.pairing.confirm(it) })
        }
    }
}

@Composable
private fun OpenWindow(controller: LinkController, state: PairingState.Open, serverReady: Boolean) {
    val uri = if (serverReady) controller.pairingUri(state.secret) else null
    LaunchedEffect(serverReady, state.secret, state.code) {
        // Debug builds only: lets end-to-end tests (adb port forward) read the pairing data from logcat.
        if (controller.isDebuggable && serverReady) {
            Log.d(LinkController.TAG, "pairing uri=${controller.pairingUri(state.secret, "127.0.0.1")} code=${state.code}")
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.expiresAtEpochMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    val remainingS = ((state.expiresAtEpochMs - now) / 1000).coerceAtLeast(0)

    Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Box(Modifier.size(252.dp), contentAlignment = Alignment.Center) {
            if (uri != null) {
                QrCode(uri, 220.dp, tr("QR-Code zum Koppeln", "QR code for pairing"))
            } else {
                Text(
                    if (serverReady) tr("Kein Heimnetz gefunden. Verbinde den Fernseher mit dem WLAN oder LAN.", "No home network found. Connect the TV to Wi-Fi or Ethernet.") else tr("Verbindung wird vorbereitet …", "Preparing the connection …"),
                    color = FoyerTokens.TextMuted,
                    fontSize = FoyerTokens.TileLabelSize,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Scanne den QR-Code mit der Kamera deines Handys.", "Scan the QR code with your phone's camera."), color = FoyerTokens.Text, fontSize = 18.sp, lineHeight = 24.sp)
            Text(tr("Oder wähle in der Foyer-App „Mit Code koppeln“ und gib diesen Code ein:", "Or choose \"Pair with code\" in the Foyer app and enter this code:"), color = FoyerTokens.TextMuted, fontSize = 16.sp, lineHeight = 22.sp)
            Text(
                formatCode(state.code),
                color = FoyerTokens.AccentDefault,
                fontSize = 48.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                tr("Gültig noch ${"%d:%02d".format(remainingS / 60, remainingS % 60)}", "Valid for ${"%d:%02d".format(remainingS / 60, remainingS % 60)}"),
                color = FoyerTokens.TextMuted,
                fontSize = FoyerTokens.TileLabelSize,
            )
            controller.serverInfo.value?.let { info ->
                val host = NetworkAddresses.lanAddress(controller.context) ?: "–"
                Text(
                    tr("${controller.tvName()} · ${"$host:${info.port}"}", "${controller.tvName()} · ${"$host:${info.port}"}"),
                    color = FoyerTokens.TextMuted,
                    fontSize = FoyerTokens.TileLabelSize,
                )
            }
        }
    }
}

@Composable
private fun ClosedWindow(newlyPaired: PairedDevice?, onReopen: () -> Unit) {
    val focus = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            if (newlyPaired != null) tr("Gekoppelt mit ${newlyPaired.name}.", "Paired with ${newlyPaired.name}.") else tr("Der Code ist abgelaufen.", "The code has expired."),
            color = if (newlyPaired != null) FoyerTokens.AccentDefault else FoyerTokens.Text,
            fontSize = 24.sp,
        )
        FoyerButton(
            if (newlyPaired != null) tr("Weiteres Handy koppeln", "Pair another phone") else tr("Neuen Code anzeigen", "Show a new code"),
            onClick = onReopen,
            modifier = Modifier.focusRequester(focus),
        )
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun DeviceList(devices: List<PairedDevice>, connected: Set<String>, onRemove: (String) -> Unit, modifier: Modifier) {
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM, app.foyer.protocol.I18n.locale) }
    Column(
        modifier
            .background(FoyerTokens.Surface, RoundedCornerShape(FoyerTokens.DialogCorner))
            .padding(24.dp),
    ) {
        Text(tr("Gekoppelte Geräte", "Paired devices"), color = FoyerTokens.Text, fontSize = FoyerTokens.RowTitleSize)
        Spacer(Modifier.height(16.dp))
        if (devices.isEmpty()) {
            Text(tr("Noch keine Geräte gekoppelt.", "No devices paired yet."), color = FoyerTokens.TextMuted, fontSize = FoyerTokens.TileLabelSize)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(devices.sortedByDescending { it.pairedAtEpochMs }, key = { it.fingerprint }) { device ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(FoyerTokens.SurfaceHigh, RoundedCornerShape(FoyerTokens.TileCorner))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                device.name, color = FoyerTokens.Text, fontSize = 18.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                            )
                            if (device.fingerprint in connected) {
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.size(8.dp).background(FoyerTokens.AccentDefault, CircleShape))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("verbunden", "connected"), color = FoyerTokens.AccentDefault, fontSize = 12.sp)
                            }
                        }
                        Text(
                            tr("Gekoppelt am ${dateFormat.format(Date(device.pairedAtEpochMs))}", "Paired on ${dateFormat.format(Date(device.pairedAtEpochMs))}"),
                            color = FoyerTokens.TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                    FoyerButton(tr("Entfernen", "Remove"), onClick = { onRemove(device.fingerprint) })
                }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(pending: PendingConfirmation, onAnswer: (Boolean) -> Unit) {
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = { onAnswer(false) }) {
        Column(
            Modifier
                .background(FoyerTokens.SurfaceHigh, RoundedCornerShape(FoyerTokens.DialogCorner))
                .padding(32.dp)
                .widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(tr("Kopplung bestätigen", "Confirm pairing"), color = FoyerTokens.Text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("„${pending.deviceName}“ möchte sich mit dem Fernseher verbinden.", "\"${pending.deviceName}\" wants to connect to this TV."), color = FoyerTokens.Text, fontSize = 18.sp)
            Text(tr("Steht dieser Code auf dem Handy?", "Does the phone show this code?"), color = FoyerTokens.TextMuted, fontSize = 16.sp)
            Text(
                formatCode(pending.checkCode),
                color = FoyerTokens.AccentDefault,
                fontSize = 48.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                maxLines = 1,
                softWrap = false,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                FoyerButton(tr("Bestätigen", "Confirm"), onClick = { onAnswer(true) }, modifier = Modifier.focusRequester(focus))
                FoyerButton(tr("Ablehnen", "Decline"), onClick = { onAnswer(false) })
            }
        }
    }
    LaunchedEffect(pending) { runCatching { focus.requestFocus() } }
}

@Composable
private fun FoyerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            containerColor = FoyerTokens.SurfaceHigh,
            contentColor = FoyerTokens.Text,
            focusedContainerColor = FoyerTokens.AccentDefault,
            focusedContentColor = FoyerTokens.Background,
        ),
    ) {
        Text(label, fontSize = FoyerTokens.TileLabelSize)
    }
}

private fun formatCode(code: String) = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code

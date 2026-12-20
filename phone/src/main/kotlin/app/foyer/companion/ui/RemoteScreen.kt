package app.foyer.companion.ui

import app.foyer.protocol.tr

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.foyer.companion.AppViewModel
import app.foyer.companion.Conn
import app.foyer.protocol.model.RemoteKey
import kotlin.math.hypot

@Composable
fun RemoteScreen(vm: AppViewModel) {
    val conn by vm.conn.collectAsState()
    val focus by vm.focus.collectAsState()
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var keyboardOpen by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    val enabled = conn is Conn.Connected

    // The TV tells us when a text field gets focus: open the keyboard by itself, close it on blur.
    LaunchedEffect(focus?.seq) {
        val f = focus?.focus ?: return@LaunchedEffect
        if (f.editable) {
            field = TextFieldValue(f.text, TextRange(f.text.length))
            keyboardOpen = true
            kotlinx.coroutines.delay(150)
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        } else {
            keyboardOpen = false
            keyboard?.hide()
        }
    }

    fun key(k: RemoteKey) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); vm.sendKey(k) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ScreenTitle(tr("Fernbedienung", "Remote"), Modifier.padding(horizontal = 0.dp))

        Touchpad(
            enabled = enabled,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onMove = vm::movePointer,
            onScroll = vm::scroll,
            onTap = { long ->
                haptic.performHapticFeedback(if (long) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                vm.tap(long)
            },
        )
        Spacer(Modifier.height(12.dp))

        AnimatedVisibility(keyboardOpen, enter = expandVertically(), exit = shrinkVertically()) {
            Column {
                val hint = focus?.focus?.hint?.takeIf { it.isNotBlank() } ?: tr("Text für den Fernseher", "Text for the TV")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = field,
                        onValueChange = {
                            val textChanged = it.text != field.text
                            field = it
                            if (textChanged) vm.typeText(it.text)
                        },
                        modifier = Modifier.weight(1f).focusRequester(focusRequester),
                        placeholder = { Text(hint) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { vm.submitText(field.text) }),
                    )
                    FilledIconButton({ vm.submitText(field.text) }, Modifier.size(52.dp)) {
                        Icon(Icons.Rounded.Send, tr("Senden", "Send"))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        // Quick keys
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            PillKey(Icons.AutoMirrored.Rounded.ArrowBack, tr("Zurück", "Back"), enabled) { key(RemoteKey.BACK) }
            PillKey(Icons.Rounded.Home, "Home", enabled) { key(RemoteKey.HOME) }
            PillKey(Icons.Rounded.Keyboard, tr("Tastatur", "Keyboard"), true, selected = keyboardOpen) {
                keyboardOpen = !keyboardOpen
                if (!keyboardOpen) keyboard?.hide()
            }
            PillKey(Icons.Rounded.PlayArrow, tr("Wiedergabe", "Play"), enabled) { key(RemoteKey.PLAY_PAUSE) }
        }
        Spacer(Modifier.height(12.dp))

        // D-pad and volume
        // Thumb-friendly: the big D-pad right of center. No volume keys: the TV remote drives the
        // sound system over IR, so phone volume does nothing in typical setups (PO decision 2026-12-16).
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            DPad(enabled, ::key)
            Spacer(Modifier.width(24.dp))
        }
        Spacer(Modifier.height(12.dp))
    }
    LaunchedEffect(keyboardOpen) { if (keyboardOpen) { runCatching { focusRequester.requestFocus() }; keyboard?.show() } }
}

@Composable
private fun PillKey(icon: ImageVector, label: String, enabled: Boolean, selected: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(
            onClick, Modifier.size(width = 72.dp, height = 52.dp), enabled = enabled,
            shape = RoundedCornerShape(18.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            ),
        ) { Icon(icon, label) }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun DPad(enabled: Boolean, onKey: (RemoteKey) -> Unit) {
    val ring = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(Modifier.size(250.dp).background(ring, CircleShape), contentAlignment = Alignment.Center) {
        DPadArrow(Icons.Rounded.KeyboardArrowUp, tr("Hoch", "Up"), enabled, Alignment.TopCenter) { onKey(RemoteKey.DPAD_UP) }
        DPadArrow(Icons.Rounded.KeyboardArrowDown, tr("Runter", "Down"), enabled, Alignment.BottomCenter) { onKey(RemoteKey.DPAD_DOWN) }
        DPadArrow(Icons.Rounded.KeyboardArrowLeft, tr("Links", "Left"), enabled, Alignment.CenterStart) { onKey(RemoteKey.DPAD_LEFT) }
        DPadArrow(Icons.Rounded.KeyboardArrowRight, tr("Rechts", "Right"), enabled, Alignment.CenterEnd) { onKey(RemoteKey.DPAD_RIGHT) }
        FilledIconButton({ onKey(RemoteKey.DPAD_CENTER) }, Modifier.size(100.dp), enabled = enabled) {
            Text("OK", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.DPadArrow(
    icon: ImageVector, label: String, enabled: Boolean, at: Alignment, onClick: () -> Unit,
) {
    IconButton(onClick, Modifier.align(at).size(76.dp), enabled = enabled) {
        Icon(icon, label, Modifier.size(42.dp))
    }
}

@Composable
private fun VolumeRocker(enabled: Boolean, onKey: (RemoteKey) -> Unit) {
    Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton({ onKey(RemoteKey.VOLUME_UP) }, Modifier.size(64.dp), enabled = enabled) { Icon(Icons.Rounded.Add, tr("Lauter", "Volume up")) }
            IconButton({ onKey(RemoteKey.MUTE) }, Modifier.size(48.dp), enabled = enabled) {
                Icon(Icons.AutoMirrored.Rounded.VolumeOff, tr("Stumm", "Mute"), Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ onKey(RemoteKey.VOLUME_DOWN) }, Modifier.size(64.dp), enabled = enabled) { Icon(Icons.Rounded.Remove, tr("Leiser", "Volume down")) }
        }
    }
}

private const val LONG_TAP_MS = 450L

/**
 * One finger drag = move pointer, short tap = click, hold = long click, two fingers = scroll.
 * Scroll values are finger movement inverted, so dragging up scrolls down like on a phone (positive dy = down).
 */
@Composable
private fun Touchpad(
    enabled: Boolean,
    modifier: Modifier,
    onMove: (Float, Float) -> Unit,
    onScroll: (Float, Float) -> Unit,
    onTap: (Boolean) -> Unit,
) {
    var active by remember { mutableStateOf(false) }
    val move by rememberUpdatedState(onMove)
    val scroll by rememberUpdatedState(onScroll)
    val tap by rememberUpdatedState(onTap)
    val accent = MaterialTheme.colorScheme.primary

    Surface(
        modifier = modifier
            .border(BorderStroke(if (active) 2.dp else 1.dp, if (active) accent else MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(24.dp))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    active = true
                    var moved = false
                    var maxPointers = 1
                    var travelled = 0f
                    var lastTime = down.uptimeMillis
                    do {
                        val event = awaitPointerEvent()
                        lastTime = event.changes.maxOf { it.uptimeMillis }
                        val pressed = event.changes.filter { it.pressed }
                        maxPointers = maxOf(maxPointers, pressed.size)
                        if (pressed.size >= 2) {
                            val dx = pressed.map { it.positionChange().x }.average().toFloat()
                            val dy = pressed.map { it.positionChange().y }.average().toFloat()
                            travelled += hypot(dx, dy)
                            if (travelled > slop) { moved = true; scroll(-dx * 1.5f, -dy * 1.5f) }
                        } else if (pressed.size == 1) {
                            val d = pressed[0].positionChange()
                            travelled += hypot(d.x, d.y)
                            if (travelled > slop) { moved = true; move(d.x * 1.1f, d.y * 1.1f) }
                        }
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    active = false
                    if (!moved && maxPointers == 1) tap(lastTime - down.uptimeMillis >= LONG_TAP_MS)
                }
            },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                if (enabled) tr("Touchpad\nWischen = Zeiger, Tippen = Klick,\nHalten = langer Klick, 2 Finger = Scrollen", "Touchpad\nSwipe = pointer, tap = click,\nhold = long click, 2 fingers = scroll")
                else tr("Nicht verbunden", "Not connected"),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

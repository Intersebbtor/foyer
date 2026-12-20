package app.foyer.tv.home.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import app.foyer.tv.core.FoyerTokens

private val ItemShape = RoundedCornerShape(12.dp)

/** One focusable line in settings: title, optional subtitle, optional trailing content. */
@Composable
fun SettingItem(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit = {},
    trailing: (@Composable (focused: Float) -> Unit)? = null,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Row(
        modifier
            .fillMaxWidth()
            .dpadClickable(focus, { if (enabled) onClick() }, onFocus = onFocus)
            .clip(ItemShape)
            .background(lerpColor(Color.Transparent, FoyerTokens.SurfaceHigh, focus.value))
            .padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(3.dp, 20.dp).clip(RoundedCornerShape(2.dp)).background(accent.copy(alpha = focus.value)),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val base = if (enabled) FoyerTokens.Text else FoyerTokens.TextMuted
            Text(title, style = FoyerType.Label.copy(color = lerpColor(base.copy(alpha = 0.85f), base, focus.value)))
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = FoyerType.Small)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            trailing(focus.value)
        }
    }
}

@Composable
fun ToggleItem(
    title: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    SettingItem(title, modifier, subtitle, enabled, onClick = { onToggle(!checked) }) {
        Toggle(checked, enabled)
    }
}

@Composable
fun Toggle(checked: Boolean, enabled: Boolean = true) {
    val accent = LocalAccent.current
    val track = when {
        !enabled -> FoyerTokens.SurfaceHigh
        checked -> accent
        else -> Color.White.copy(alpha = 0.16f)
    }
    Box(Modifier.size(44.dp, 26.dp).clip(RoundedCornerShape(13.dp)).background(track)) {
        Box(
            Modifier
                .offset(x = if (checked) 21.dp else 3.dp, y = 3.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) FoyerTokens.Background else FoyerTokens.Text.copy(alpha = if (enabled) 0.9f else 0.4f)),
        )
    }
}

/** Value item: Left/Right change the value in [steps] between 0 and 1. */
@Composable
fun SliderItem(
    title: String,
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    step: Float = 0.05f,
    max: Float = 0.8f,
) {
    val accent = LocalAccent.current
    SettingItem(
        title,
        modifier.onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) {
                Key.DirectionLeft -> { onChange((value - step).coerceIn(0f, max)); true }
                Key.DirectionRight -> { onChange((value + step).coerceIn(0f, max)); true }
                else -> false
            }
        },
        subtitle,
    ) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("◀", style = FoyerType.Small.copy(color = FoyerTokens.TextMuted.copy(alpha = focused)))
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(140.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.14f))) {
                Box(Modifier.fillMaxWidth((value / max).coerceIn(0f, 1f)).height(6.dp).background(accent))
            }
            Spacer(Modifier.width(10.dp))
            Text("▶", style = FoyerType.Small.copy(color = FoyerTokens.TextMuted.copy(alpha = focused)))
            Spacer(Modifier.width(12.dp))
            Text("${(value * 100).toInt()} %", style = FoyerType.Label, modifier = Modifier.width(56.dp))
        }
    }
}

/** Round color swatch or gradient chip with focus ring and a "selected" dot. */
@Composable
fun Swatch(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 48.dp,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    corner: androidx.compose.ui.unit.Dp = 24.dp,
    onFocus: (() -> Unit)? = null,
    centerDot: Boolean = false,
    content: @Composable () -> Unit,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Box(
        modifier
            .size(width, height)
            .dpadClickable(focus, onClick, onFocus = onFocus)
            .focusVisual(focus, accent, corner = corner, glow = false)
            .clip(RoundedCornerShape(corner))
            .then(if (selected) Modifier.border(2.dp, FoyerTokens.Text, RoundedCornerShape(corner)) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (selected) {
            Box(
                Modifier.align(if (centerDot) Alignment.Center else Alignment.BottomEnd)
                    .padding(if (centerDot) 0.dp else 6.dp).size(10.dp).clip(CircleShape)
                    .background(if (centerDot) FoyerTokens.Background else FoyerTokens.Text),
            )
        }
    }
}

@Composable
fun FoyerButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    val bg = if (primary) lerpColor(accent.copy(alpha = 0.85f), accent, focus.value)
    else lerpColor(Color.White.copy(alpha = 0.08f), FoyerTokens.Text, focus.value)
    val fg = if (primary) FoyerTokens.Background else lerpColor(FoyerTokens.Text, FoyerTokens.Background, focus.value)
    Box(
        modifier
            .dpadClickable(focus, onClick)
            .focusVisual(focus, accent, corner = 24.dp, scale = 1.05f, glow = primary)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .padding(horizontal = 26.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = FoyerType.Label.copy(color = fg))
    }
}

/** Centered modal card. Focus starts on the first element that uses [LocalDialogFocus]. */
@Composable
fun FoyerDialog(
    title: String,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    content: @Composable ColumnScope.(first: FocusRequester) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val first = remember { FocusRequester() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .width(500.dp)
                    .clip(RoundedCornerShape(FoyerTokens.DialogCorner))
                    .background(FoyerTokens.Surface)
                    .padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(title, style = FoyerType.Title.copy(fontSize = FoyerTokens.RowTitleSize * 1.2f))
                if (subtitle != null) Text(subtitle, style = FoyerType.BodyMuted)
                Spacer(Modifier.height(14.dp))
                content(first)
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
}

fun Modifier.firstFocus(requester: FocusRequester, isFirst: Boolean) =
    if (isFirst) this.focusRequester(requester) else this

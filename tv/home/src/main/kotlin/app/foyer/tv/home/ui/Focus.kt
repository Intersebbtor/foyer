package app.foyer.tv.home.ui

import android.graphics.BlurMaskFilter
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.foyer.tv.core.FoyerTokens
import kotlinx.coroutines.flow.collectLatest

val EaseOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Animated 0..1 focus progress, 150 ms ease-out (MVP §4). */
class FocusState {
    var focused by mutableStateOf(false)
        internal set
    internal val progress = Animatable(0f)
    val value: Float get() = progress.value
}

@Composable
fun rememberFocusState(): FocusState {
    val state = remember { FocusState() }
    // Observed as a flow: focus that comes and goes before the first frame must not leave a lit item behind.
    LaunchedEffect(state) {
        snapshotFlow { state.focused }.collectLatest {
            state.progress.animateTo(if (it) 1f else 0f, tween(FoyerTokens.FOCUS_ANIM_MS, easing = EaseOut))
        }
    }
    return state
}

/**
 * Focusable + OK/Enter click + long-press (OK held). Long press fires once on the first key repeat
 * or the system long-press flag; the following key-up does not click.
 */
@Composable
fun Modifier.dpadClickable(
    state: FocusState,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
): Modifier {
    val handler = remember { ClickKeyHandler() }
    handler.onClick = onClick
    handler.onLongClick = onLongClick
    return this.onFocusChanged {
        val now = it.isFocused
        if (now != state.focused) {
            state.focused = now
            if (now) onFocus?.invoke()
        }
    }
    .onKeyEvent(handler::handle)
    .semantics {
        role = Role.Button
        onClick { onClick(); true }
        if (onLongClick != null) onLongClick { onLongClick(); true }
    }
    .focusable(interactionSource = interactionSource)
}

private class ClickKeyHandler {
    var onClick: () -> Unit = {}
    var onLongClick: (() -> Unit)? = null
    private var down = false
    private var longFired = false

    fun handle(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (event.key != Key.DirectionCenter && event.key != Key.Enter && event.key != Key.NumPadEnter) return false
        val native = event.nativeKeyEvent
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (native.repeatCount == 0) {
                    down = true
                    longFired = false
                } else if (down && !longFired && (native.isLongPress || native.repeatCount >= 1)) {
                    val long = onLongClick
                    if (long != null) {
                        longFired = true
                        long()
                    }
                }
                return true
            }
            KeyEventType.KeyUp -> {
                val wasDown = down
                down = false
                if (wasDown && !longFired && (native.flags and NativeKeyEvent.FLAG_CANCELED) == 0) onClick()
                longFired = false
                return wasDown
            }
        }
        return false
    }
}

/** Scale 1.1, accent border, soft accent glow. Draw order: glow behind, border on top. */
@Composable
fun Modifier.focusVisual(
    state: FocusState,
    accent: Color,
    corner: Dp = FoyerTokens.TileCorner,
    scale: Float = FoyerTokens.FOCUS_SCALE,
    glow: Boolean = true,
): Modifier = this
    .graphicsLayer {
        val s = 1f + (scale - 1f) * state.value
        scaleX = s
        scaleY = s
    }
    .then(if (glow) Modifier.focusGlow(state, accent, corner) else Modifier)
    .drawWithContent {
        drawContent()
        val p = state.value
        if (p > 0f) {
            val stroke = FoyerTokens.FocusBorder.toPx()
            val r = corner.toPx()
            drawRoundRect(
                color = accent.copy(alpha = p),
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(r - stroke / 2),
                style = Stroke(stroke),
            )
        }
    }

private class GlowPaint {
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    var blurPx = -1f
}

@Composable
private fun Modifier.focusGlow(state: FocusState, accent: Color, corner: Dp): Modifier {
    val glow = remember { GlowPaint() }
    val paint = glow.paint
    return drawBehind {
        val p = state.value
        if (p <= 0f) return@drawBehind
        val radius = FoyerTokens.FocusGlow.toPx()
        if (glow.blurPx != radius) {
            paint.maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
            glow.blurPx = radius
        }
        paint.color = accent.copy(alpha = 0.4f * p).toArgb()
        val r = corner.toPx()
        drawIntoCanvas {
            it.nativeCanvas.drawRoundRect(0f, 2.dp.toPx(), size.width, size.height + 2.dp.toPx(), r, r, paint)
        }
    }
}

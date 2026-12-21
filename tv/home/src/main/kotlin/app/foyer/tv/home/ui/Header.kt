package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.weather.Weather
import app.foyer.tv.home.weather.WeatherParser
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
private val DateFormat: DateTimeFormatter
    get() = DateTimeFormatter.ofPattern(tr("EEEE, d. MMMM", "EEEE, MMMM d"), app.foyer.protocol.I18n.locale)

/** Current time, re-read at every full minute. */
@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000 - now % 60_000 + 50)
        }
    }
    return now
}

/** "☁️ 4°" from the latest reading; nothing while there is none (off, no place, offline). */
@Composable
fun WeatherLabel(style: androidx.compose.ui.text.TextStyle, symbolSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier) {
    val reading by Weather.current.collectAsState()
    val w = reading ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(WeatherParser.symbol(w.code, w.isDay), style = style.copy(fontSize = symbolSize))
        Text("${w.temperature}°", style = style)
    }
}

@Composable
fun Header(
    showClock: Boolean,
    connectedName: String?,
    gearModifier: Modifier,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(
            start = FoyerTokens.OverscanHorizontal,
            end = FoyerTokens.OverscanHorizontal,
            top = FoyerTokens.OverscanVertical,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showClock) {
            val now = rememberNow()
            val time = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
            Row(verticalAlignment = Alignment.Bottom) {
                Text(TimeFormat.format(time), style = FoyerType.Clock)
                Spacer(Modifier.width(14.dp))
                Text(DateFormat.format(time), style = FoyerType.BodyMuted, modifier = Modifier.padding(bottom = 5.dp))
            }
            Spacer(Modifier.width(22.dp))
        }
        WeatherLabel(FoyerType.Label.copy(fontSize = 22.sp, fontWeight = FontWeight.Light), symbolSize = 20.sp)
        Spacer(Modifier.weight(1f))
        if (connectedName != null) {
            ConnectedBadge(connectedName)
            Spacer(Modifier.width(16.dp))
        }
        GearButton(onSettings, gearModifier)
    }
}

@Composable
private fun ConnectedBadge(name: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.25f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF7BD389)))
        Text(name, style = FoyerType.Small.copy(color = FoyerTokens.Text))
    }
}

@Composable
private fun GearButton(onClick: () -> Unit, modifier: Modifier) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Box(
        modifier
            .size(44.dp)
            .dpadClickable(focus, onClick)
            .focusVisual(focus, accent, corner = 22.dp, glow = true)
            .clip(CircleShape)
            .background(lerpColor(Color.Black.copy(alpha = 0.2f), FoyerTokens.SurfaceHigh, focus.value)),
        contentAlignment = Alignment.Center,
    ) {
        GearIcon(lerpColor(FoyerTokens.TextMuted, FoyerTokens.Text, focus.value), Modifier.size(22.dp))
    }
}

/** Gear drawn from primitives (no icon library): ring plus eight rounded teeth. */
@Composable
fun GearIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val c = Offset(size.width / 2, size.height / 2)
        val outer = size.minDimension / 2
        val tooth = Size(outer * 0.42f, outer * 0.5f)
        for (i in 0 until 8) {
            rotate(i * 45f, c) {
                drawRoundRect(
                    color,
                    topLeft = Offset(c.x - tooth.width / 2, c.y - outer),
                    size = tooth,
                    cornerRadius = CornerRadius(tooth.width * 0.25f),
                )
            }
        }
        drawCircle(color, radius = outer * 0.72f, center = c)
        drawCircle(Color.Black, radius = outer * 0.3f, center = c, blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
    }
}

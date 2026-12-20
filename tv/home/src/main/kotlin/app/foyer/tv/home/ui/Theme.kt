package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import app.foyer.tv.core.FoyerTokens

val LocalAccent = staticCompositionLocalOf { FoyerTokens.AccentDefault }

fun parseAccent(value: String): Color = try {
    Color(android.graphics.Color.parseColor(value))
} catch (e: IllegalArgumentException) {
    FoyerTokens.AccentDefault
}

fun Color.toHex(): String {
    val argb = android.graphics.Color.argb(alpha, red, green, blue)
    return String.format("#%06X", argb and 0xFFFFFF)
}

/** Accent choices offered on the TV. First = default amber. */
val AccentChoices = listOf(
    "#F2A65A" to tr("Bernstein", "Amber"),
    "#EE8A6F" to tr("Koralle", "Coral"),
    "#E59BB5" to "Rosé",
    "#B5A2EC" to tr("Lavendel", "Lavender"),
    "#73B9CB" to tr("Meer", "Sea"),
    "#9CC59A" to tr("Salbei", "Sage"),
    "#E8D9B5" to "Sand",
)

@Composable
fun FoyerTheme(accent: Color, content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = accent,
        onPrimary = FoyerTokens.Background,
        background = FoyerTokens.Background,
        onBackground = FoyerTokens.Text,
        surface = FoyerTokens.Surface,
        onSurface = FoyerTokens.Text,
        surfaceVariant = FoyerTokens.SurfaceHigh,
        onSurfaceVariant = FoyerTokens.TextMuted,
        error = FoyerTokens.Error,
        border = FoyerTokens.SurfaceHigh,
    )
    CompositionLocalProvider(LocalAccent provides accent) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

object FoyerType {
    val Title = TextStyle(fontSize = FoyerTokens.TitleSize, fontWeight = FontWeight.Medium, color = FoyerTokens.Text, letterSpacing = (-0.2).sp)
    val Clock = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Light, color = FoyerTokens.Text, letterSpacing = 0.5.sp)
    val RowTitle = TextStyle(fontSize = FoyerTokens.RowTitleSize, fontWeight = FontWeight.Medium, color = FoyerTokens.TextMuted)
    val Tile = TextStyle(fontSize = FoyerTokens.TileLabelSize, fontWeight = FontWeight.Medium, color = FoyerTokens.Text)
    val Body = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, color = FoyerTokens.Text, lineHeight = 23.sp)
    val BodyMuted = Body.copy(color = FoyerTokens.TextMuted)
    val Small = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = FoyerTokens.TextMuted)
    val Label = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = FoyerTokens.Text)
}

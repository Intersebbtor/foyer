package app.foyer.companion.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Design tokens from docs/MVP.md section 4. */
object FoyerColors {
    val Background = Color(0xFF0E0F12)
    val Surface = Color(0xFF1A1C21)
    val SurfaceHigh = Color(0xFF24272E)
    val Text = Color(0xFFF4F1EC)
    val TextMuted = Color(0xFFA8A39B)
    val Accent = Color(0xFFF2A65A)
    val Error = Color(0xFFE5484D)
    val Success = Color(0xFF6FCF97)
}

private val scheme = darkColorScheme(
    primary = FoyerColors.Accent,
    onPrimary = Color(0xFF241505),
    primaryContainer = Color(0xFF4A3118),
    onPrimaryContainer = Color(0xFFFFDDBA),
    secondary = FoyerColors.Accent,
    onSecondary = Color(0xFF241505),
    background = FoyerColors.Background,
    onBackground = FoyerColors.Text,
    surface = FoyerColors.Background,
    onSurface = FoyerColors.Text,
    surfaceVariant = FoyerColors.SurfaceHigh,
    onSurfaceVariant = FoyerColors.TextMuted,
    surfaceContainerLowest = FoyerColors.Background,
    surfaceContainerLow = FoyerColors.Surface,
    surfaceContainer = FoyerColors.Surface,
    surfaceContainerHigh = FoyerColors.SurfaceHigh,
    surfaceContainerHighest = Color(0xFF2D3139),
    outline = Color(0xFF4A4D55),
    outlineVariant = Color(0xFF30333A),
    error = FoyerColors.Error,
    onError = Color.White,
    errorContainer = Color(0xFF4A1C1E),
    onErrorContainer = Color(0xFFFFD9DA),
)

private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun FoyerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}

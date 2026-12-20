package app.foyer.tv.core

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared visual tokens, see docs/MVP.md §4. */
object FoyerTokens {
    val Background = Color(0xFF0E0F12)
    val Surface = Color(0xFF1A1C21)
    val SurfaceHigh = Color(0xFF24272E)
    val Text = Color(0xFFF4F1EC)
    val TextMuted = Color(0xFFA8A39B)
    val AccentDefault = Color(0xFFF2A65A)
    val Error = Color(0xFFE5484D)

    val TileCorner = 12.dp
    val DialogCorner = 20.dp
    val OverscanHorizontal = 48.dp
    val OverscanVertical = 27.dp
    val FocusBorder = 3.dp
    val FocusGlow = 16.dp
    const val FOCUS_SCALE = 1.1f
    const val FOCUS_ANIM_MS = 150
    const val HERO_CROSSFADE_MS = 400

    val TitleSize = 34.sp
    val RowTitleSize = 20.sp
    val TileLabelSize = 14.sp
}

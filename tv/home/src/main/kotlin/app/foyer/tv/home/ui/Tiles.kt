package app.foyer.tv.home.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.foyer.protocol.model.AppInfo
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.data.TileStyle
import app.foyer.tv.home.image.ImageLoader
import app.foyer.tv.home.image.ImageRequest
import app.foyer.tv.home.image.LoadedImage
import app.foyer.tv.home.image.rememberImage

object TileSizes {
    val Large = DpSize(224.dp, 126.dp)
    val Small = DpSize(168.dp, 94.5.dp)
    val PosterHeight = 126.dp

    fun height(style: TileStyle): Dp = when (style) {
        TileStyle.LARGE -> Large.height
        TileStyle.SMALL -> Small.height
        TileStyle.POSTER -> PosterHeight
    }

    fun app(style: TileStyle): DpSize = if (style == TileStyle.LARGE) Large else Small

    fun poster(aspect: Float): DpSize {
        val a = if (aspect.isFinite() && aspect > 0f) aspect.coerceIn(0.5f, 2.4f) else 16f / 9f
        return DpSize(PosterHeight * a, PosterHeight)
    }
}

private val TileShape = RoundedCornerShape(FoyerTokens.TileCorner)

@Composable
fun AppTile(
    app: AppInfo,
    size: DpSize,
    moving: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    Box(
        modifier
            .size(size)
            .dpadClickable(focus, onClick, onLongClick, onFocus)
            .focusVisual(focus, accent)
            .clip(TileShape)
            .background(FoyerTokens.SurfaceHigh)
            .restDim(focus, moving),
    ) {
        AppArtwork(app, size)
        if (moving) MoveHint(accent)
    }
}

/** Banner if the app has one, otherwise its icon on a calm color taken from the icon. */
@Composable
fun AppArtwork(app: AppInfo, size: DpSize, showLabel: Boolean = true, loadSize: DpSize = size) {
    val density = LocalDensity.current
    if (app.hasBanner) {
        val widthPx = with(density) { loadSize.width.roundToPx() }
        val banner = rememberImage(ImageRequest.AppBanner(app.packageName, widthPx))
        if (banner != null) {
            Image(banner.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            return
        }
    }
    val iconPx = with(density) { (loadSize.height * 0.5f).roundToPx() }
    val icon = rememberImage(ImageRequest.AppIcon(app.packageName, iconPx.coerceAtLeast(48)))
    IconFace(icon, app.label, size, showLabel)
}

@Composable
private fun IconFace(icon: LoadedImage?, label: String, size: DpSize, showLabel: Boolean) {
    val base = icon?.let { Color(it.tileColor) } ?: FoyerTokens.SurfaceHigh
    val brush = remember(base) {
        Brush.verticalGradient(listOf(lerpColor(base, Color.White, 0.06f), lerpColor(base, Color.Black, 0.25f)))
    }
    Box(Modifier.fillMaxSize().background(brush)) {
        val iconSize = size.height * if (showLabel) 0.44f else 0.56f
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            if (icon != null) {
                Image(icon.bitmap, null, Modifier.size(iconSize), contentScale = ContentScale.Fit)
            } else {
                Spacer(Modifier.size(iconSize))
            }
            Spacer(Modifier.weight(if (showLabel) 0.6f else 1f))
            if (showLabel) {
                Text(
                    label,
                    style = FoyerType.Tile.copy(fontSize = if (size.height < 100.dp) 13.sp else FoyerTokens.TileLabelSize),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun ContentTile(
    item: ContentItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = rememberFocusState()
    val accent = LocalAccent.current
    val size = TileSizes.poster(item.aspectRatio)
    Box(
        modifier
            .size(size)
            .dpadClickable(focus, onClick, onLongClick, onFocus)
            .focusVisual(focus, accent)
            .clip(TileShape)
            .background(FoyerTokens.SurfaceHigh)
            .restDim(focus, false),
    ) {
        ContentArtwork(item, size, showTitle = true)
        item.progress?.let { p ->
            Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp)
                    .background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(4.dp).background(accent))
            }
        }
    }
}

/** Poster, or a fallback (app artwork + title) when the URI cannot or could not be loaded. */
@Composable
fun BoxScope.ContentArtwork(item: ContentItem, size: DpSize, showTitle: Boolean) {
    val widthPx = with(LocalDensity.current) { size.width.roundToPx() }
    val loadable = ImageLoader.canLoadPoster(item.posterUri)
    val poster = if (loadable) rememberImage(ImageRequest.Poster(item.posterUri!!, widthPx)) else null
    if (poster != null) {
        Image(poster.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return
    }
    if (item.packageName.isNotEmpty()) {
        val app = remember(item.packageName) {
            FoyerGraph.appCatalog.apps.value.firstOrNull { it.packageName == item.packageName }
                ?: AppInfo(item.packageName, item.title, isTvApp = true, isSystem = false, hidden = false, hasBanner = false)
        }
        Box(Modifier.fillMaxSize().drawWithContent { drawContent(); drawRect(Color.Black.copy(alpha = 0.45f)) }) {
            AppArtwork(app, size, showLabel = false)
        }
    }
    if (showTitle) {
        Text(
            item.title,
            style = FoyerType.Tile,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
        )
    }
}

/** Unfocused tiles sit slightly darker, so the focused one reads as lit. */
private fun Modifier.restDim(focus: FocusState, moving: Boolean) = drawWithContent {
    drawContent()
    val a = if (moving) 0f else 0.16f * (1f - focus.value)
    if (a > 0f) drawRect(Color.Black.copy(alpha = a))
}

@Composable
private fun BoxScope.MoveHint(accent: Color) {
    for ((align, glyph) in listOf(Alignment.CenterStart to "‹", Alignment.CenterEnd to "›")) {
        Box(
            Modifier.align(align).padding(horizontal = 6.dp).size(26.dp).clip(CircleShape).background(accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, style = FoyerType.Label.copy(color = FoyerTokens.Background, fontSize = 20.sp, lineHeight = 20.sp))
        }
    }
}

fun lerpColor(a: Color, b: Color, t: Float): Color = androidx.compose.ui.graphics.lerp(a, b, t)

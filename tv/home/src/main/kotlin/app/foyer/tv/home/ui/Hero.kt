package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.foyer.tv.core.FoyerTokens
import app.foyer.tv.home.data.heroImageUri
import app.foyer.tv.home.image.ImageLoader
import app.foyer.tv.home.image.ImageRequest
import app.foyer.tv.home.image.rememberImage
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

/**
 * Backdrop of the focused item, right-aligned and faded into the wallpaper on the left and bottom.
 * Changes are debounced (fast scrolling does not decode every passed banner) and crossfade in 400 ms.
 */
@Composable
fun HeroBackdrop(state: HomeState, height: Dp, modifier: Modifier = Modifier) {
    val shown = rememberDebouncedHero(state)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Transparent, 0.3f to Color.Transparent,
                        0.62f to Color.Black.copy(alpha = 0.68f), 1f to Color.Black.copy(alpha = 0.8f),
                    ),
                    blendMode = BlendMode.DstIn,
                )
                drawRect(
                    Brush.verticalGradient(0f to Color.Black, 0.55f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        val imageWidth = maxWidth * 0.7f
        Crossfade(
            targetState = shown,
            animationSpec = tween(FoyerTokens.HERO_CROSSFADE_MS),
            label = "hero",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxHeight(),
        ) { target ->
            Box(Modifier.size(imageWidth, height)) {
                if (target != null) HeroImage(target, DpSize(imageWidth, height))
            }
        }
    }
}

@Composable
private fun HeroImage(target: HeroTarget, size: DpSize) {
    val widthPx = with(LocalDensity.current) { size.width.roundToPx() }
    when (target) {
        is HeroTarget.App -> {
            val app = target.app
            val banner = if (app.hasBanner) rememberImage(ImageRequest.AppBanner(app.packageName, widthPx)) else null
            if (banner != null) {
                // Banners are made for small tiles and are often bright; dim them so the room stays dark.
                Image(
                    banner.bitmap, null,
                    Modifier.fillMaxSize().drawWithContent {
                        drawContent()
                        drawRect(Color.Black.copy(alpha = 0.18f + 0.42f * banner.luminance))
                    },
                    contentScale = ContentScale.Crop,
                )
            } else if (!app.hasBanner) {
                IconHero(app.packageName)
            }
        }
        is HeroTarget.Content -> {
            val uri = heroImageUri(target.item)
            val poster = if (ImageLoader.canLoadPoster(uri)) rememberImage(ImageRequest.Poster(uri!!, widthPx)) else null
            if (poster != null) {
                Image(poster.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (target.item.packageName.isNotEmpty()) {
                IconHero(target.item.packageName)
            }
        }
    }
}

/** For apps without banner: the icon, large, in a pool of its own color. */
@Composable
private fun IconHero(packageName: String) {
    val icon = rememberImage(ImageRequest.AppIcon(packageName, 256))
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (icon != null) {
            val glow = lerpColor(Color(icon.tileColor), Color.White, 0.15f)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent)),
                ),
            )
            Image(icon.bitmap, null, Modifier.size(128.dp).padding(top = 8.dp))
        }
    }
}

@Composable
private fun rememberDebouncedHero(state: HomeState): HeroTarget? {
    var shown by remember { mutableStateOf(state.hero) }
    LaunchedEffect(state) {
        snapshotFlow { state.hero }.collectLatest {
            if (shown != null) delay(90)
            shown = it
        }
    }
    return shown
}

/** Title + subtitle, bottom-left of the hero. */
@Composable
fun HeroText(state: HomeState, modifier: Modifier = Modifier) {
    val target = state.hero
    val moving = state.moving
    Box(modifier.padding(horizontal = FoyerTokens.OverscanHorizontal)) {
        AnimatedContent(
            targetState = target,
            contentKey = { it?.id },
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
            label = "heroText",
        ) { t ->
            Column(Modifier.widthIn(max = 520.dp)) {
                if (t != null) {
                    val (title, subtitle) = heroLines(t, moving != null)
                    Text(
                        title,
                        style = FoyerType.Title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (subtitle != null) {
                        Text(subtitle, style = FoyerType.BodyMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    val progress = (t as? HeroTarget.Content)?.item?.progress
                    if (progress != null) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier.size(180.dp, 4.dp).clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.18f)),
                        ) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(LocalAccent.current))
                        }
                    }
                }
            }
        }
    }
}

private fun heroLines(t: HeroTarget, moving: Boolean): Pair<String, String?> = when (t) {
    is HeroTarget.App -> t.app.label to when {
        moving -> tr("Mit ◀ ▶ verschieben · OK oder Zurück zum Abschließen", "Move with ◀ ▶ · OK or Back to finish")
        !t.app.isTvApp -> tr("Nicht für TV optimiert · OK halten für Optionen", "Not optimized for TV · hold OK for options")
        else -> tr("${t.rowTitle} · OK halten für Optionen", "${t.rowTitle} · hold OK for options")
    }
    is HeroTarget.Content -> t.item.title to listOfNotNull(t.item.subtitle, t.rowTitle.takeIf { t.item.subtitle == null })
        .joinToString(" · ").ifEmpty { null }
}

package app.foyer.tv.home.ui

import app.foyer.protocol.tr

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import app.foyer.protocol.model.WallpaperConfig
import app.foyer.protocol.model.WallpaperKind
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.home.image.ImageLoader
import app.foyer.tv.home.image.ImageRequest
import app.foyer.tv.home.image.LoadedImage
import app.foyer.tv.home.image.rememberImage
import app.foyer.tv.home.wallpaper.CommonsWallpaper
import app.foyer.tv.home.wallpaper.RedditWallpaper
import java.io.File

/** A dark base gradient plus one soft light source, like a lamp somewhere in the room. */
data class GradientPreset(
    val id: String,
    val label: String,
    val stops: List<Color>,
    val glow: Color,
    /** Glow center as fraction of width/height. */
    val glowAt: Offset,
)

val GradientPresets = listOf(
    GradientPreset("dusk", tr("Dämmerung", "Twilight"), listOf(Color(0xFF231C30), Color(0xFF15131C), Color(0xFF0C0C10)), Color(0x33F2A65A), Offset(0.85f, 0.05f)),
    GradientPreset("ember", tr("Glut", "Ember"), listOf(Color(0xFF2C1913), Color(0xFF180F0D), Color(0xFF0B0908)), Color(0x40E2753C), Offset(0.12f, 0.95f)),
    GradientPreset("ocean", tr("Ozean", "Ocean"), listOf(Color(0xFF0E2230), Color(0xFF0B161E), Color(0xFF080B0F)), Color(0x2E3E9AB5), Offset(0.8f, 0.9f)),
    GradientPreset("graphite", tr("Graphit", "Graphite"), listOf(Color(0xFF23252B), Color(0xFF16171B), Color(0xFF0E0F12)), Color(0x14FFFFFF), Offset(0.5f, 0.0f)),
)

fun presetFor(id: String): GradientPreset = GradientPresets.firstOrNull { it.id == id } ?: GradientPresets.first()

/** The local wallpaper image file, or null. Falls back to the folder task C writes into. */
fun wallpaperFile(name: String?): File? {
    if (name.isNullOrBlank()) return null
    FoyerGraph.fileInbox.wallpaperFile(name)?.let { if (it.exists()) return it }
    val local = File(File(FoyerGraph.appContext.filesDir, "wallpaper"), File(name).name)
    return local.takeIf { it.exists() }
}

@Composable
fun Wallpaper(config: WallpaperConfig, modifier: Modifier = Modifier, extraDim: Float = 0f) {
    Box(modifier.fillMaxSize()) {
        GradientBackground(presetFor(config.gradientPreset), Modifier.fillMaxSize())
        if (config.kind == WallpaperKind.IMAGE) {
            val file = remember(config.imageName) { wallpaperFile(config.imageName) }
            if (file != null) {
                val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.toFloat() * density }.toInt()
                val image = rememberImage(ImageRequest.Wallpaper(file, widthPx.coerceIn(640, 1920), config.blur))
                if (image != null) {
                    Image(
                        bitmap = image.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(Modifier.fillMaxSize().dim(config.dim.coerceIn(0f, 0.95f)))
                }
            }
        }
        if (config.kind == WallpaperKind.REDDIT || config.kind == WallpaperKind.COMMONS) PhotoWallpaper(config)
        if (extraDim > 0f) Box(Modifier.fillMaxSize().dim(extraDim))
    }
}

/** Current Reddit photo (or Wikimedia photo as fallback), crossfaded when it changes. Shows nothing (gradient stays) until one is ready. */
@Composable
private fun PhotoWallpaper(config: WallpaperConfig) {
    val reddit by RedditWallpaper.current.collectAsState()
    val commons by CommonsWallpaper.current.collectAsState()
    val photo = reddit ?: commons
    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.toFloat() * density }.toInt().coerceIn(640, 1920)
    // Swap only after the new image is decoded, so the fade never dips to the gradient.
    var shown by remember { mutableStateOf<LoadedImage?>(null) }
    LaunchedEffect(photo?.file, config.blur, widthPx) {
        val file = photo?.file ?: return@LaunchedEffect
        ImageLoader.load(ImageRequest.Wallpaper(file, widthPx, config.blur))?.let { shown = it }
    }
    Crossfade(shown, animationSpec = tween(1500), label = "redditWallpaper", modifier = Modifier.fillMaxSize()) { image ->
        if (image != null) {
            Box(Modifier.fillMaxSize()) {
                Image(bitmap = image.bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().dim(config.dim.coerceIn(0f, 0.95f)))
            }
        }
    }
}

private fun Modifier.dim(amount: Float) = drawBehind { drawRect(Color.Black.copy(alpha = amount)) }

@Composable
fun GradientBackground(preset: GradientPreset, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        drawRect(
            Brush.linearGradient(
                colors = preset.stops,
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height),
            ),
        )
        val center = Offset(size.width * preset.glowAt.x, size.height * preset.glowAt.y)
        drawRect(
            Brush.radialGradient(
                colors = listOf(preset.glow, Color.Transparent),
                center = center,
                radius = size.maxDimension * 0.65f,
            ),
        )
    }
}

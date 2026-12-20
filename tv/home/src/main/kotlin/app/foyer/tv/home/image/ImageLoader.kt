package app.foyer.tv.home.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.io.File
import kotlin.math.roundToInt

/** A decoded image plus a calm tile color derived from it (used behind icons). */
@Immutable
class LoadedImage(
    val bitmap: ImageBitmap,
    val tileColor: Int,
    /** Average brightness 0..1, lets the hero dim bright banners more. */
    val luminance: Float = 0.3f,
)

/** What to load. [key] identifies the cached result. */
sealed class ImageRequest {
    abstract val key: String

    data class AppBanner(val packageName: String, val widthPx: Int) : ImageRequest() {
        override val key get() = "banner|$packageName|$widthPx"
    }

    data class AppIcon(val packageName: String, val widthPx: Int) : ImageRequest() {
        override val key get() = "icon|$packageName|$widthPx"
    }

    data class Poster(val uri: String, val widthPx: Int) : ImageRequest() {
        override val key get() = "uri|$uri|$widthPx"
    }

    data class Wallpaper(val file: File, val widthPx: Int, val blurred: Boolean) : ImageRequest() {
        override val key get() = "wall|${file.path}|${file.lastModified()}|$widthPx|$blurred"
    }
}

/**
 * Small async image loader without third-party code: LruCache sized to 1/8 of the heap,
 * request de-duplication, at most 3 decodes in parallel, hardware bitmaps for cheap drawing.
 */
object ImageLoader {
    private lateinit var appContext: Context
    private lateinit var appImages: AppImages

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(3))
    private val inflight = HashMap<String, Deferred<LoadedImage?>>()
    private val misses = LruCache<String, Boolean>(256)

    private val cache = object : LruCache<String, LoadedImage>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt(),
    ) {
        override fun sizeOf(key: String, value: LoadedImage): Int =
            (value.bitmap.width * value.bitmap.height * 4 / 1024).coerceAtLeast(1)
    }

    /** Bumped when cached images become stale (app updated); composables reload on change. */
    var generation by mutableIntStateOf(0)
        private set

    /**
     * Poster sources by URI scheme. Only local schemes: Foyer TV makes no internet connections,
     * so http(s) posters stay unloaded and the UI shows its fallback tile. A network fetcher
     * could be registered here later without touching the UI.
     */
    private val posterFetchers = HashMap<String, PosterFetcher>().apply {
        val local = PosterFetcher { uri, width -> decodeUri(uri, width) }
        put("content", local)
        put("file", local)
        put("android.resource", local)
    }

    fun registerPosterFetcher(scheme: String, fetcher: PosterFetcher) {
        posterFetchers[scheme.lowercase()] = fetcher
    }

    /** Forget failed loads (e.g. after the online-poster setting changed) and reload visible images. */
    fun retryMisses() {
        misses.evictAll()
        generation++
    }

    /** True if a poster URI can be loaded at all (otherwise show the fallback right away). */
    fun canLoadPoster(uri: String?): Boolean =
        uri != null && Uri.parse(uri).scheme?.lowercase() in posterFetchers

    fun init(context: Context) {
        appContext = context.applicationContext
        appImages = AppImages(appContext)
    }

    fun peek(key: String): LoadedImage? = cache.get(key)

    suspend fun load(request: ImageRequest): LoadedImage? {
        val key = request.key
        cache.get(key)?.let { return it }
        if (misses.get(key) != null) return null
        val job = synchronized(inflight) {
            inflight.getOrPut(key) {
                scope.async {
                    val result = runCatching { decode(request) }.getOrNull()
                    if (result != null) cache.put(key, result) else misses.put(key, true)
                    synchronized(inflight) { inflight.remove(key) }
                    result
                }
            }
        }
        return job.await()
    }

    /** Drops every cached image of [packageName] (after install/update/removal). */
    fun invalidatePackage(packageName: String) {
        val needle = "|$packageName|"
        cache.snapshot().keys.filter { needle in it }.forEach { cache.remove(it) }
        misses.snapshot().keys.filter { needle in it }.forEach { misses.remove(it) }
        generation++
    }

    /** Blocking. Used by AppCatalog.imagePng. */
    internal fun renderAppImage(packageName: String, banner: Boolean, widthPx: Int): Bitmap? {
        val drawable = (if (banner) appImages.banner(packageName) else appImages.icon(packageName)) ?: return null
        return AppImages.render(drawable, widthPx, if (banner) 16f / 9f else 1f)
    }

    private fun decode(request: ImageRequest): LoadedImage? = when (request) {
        is ImageRequest.AppBanner -> renderAppImage(request.packageName, true, request.widthPx)
            ?.let { finish(it, AppImages.NEUTRAL_TILE, AppImages.averageLuminance(it)) }
        is ImageRequest.AppIcon -> renderAppImage(request.packageName, false, request.widthPx)
            ?.let { finish(it, AppImages.dominantTileColor(it)) }
        is ImageRequest.Poster -> {
            val uri = Uri.parse(request.uri)
            posterFetchers[uri.scheme?.lowercase()]?.fetch(uri, request.widthPx)
                ?.let { LoadedImage(it.asImageBitmap().also { b -> b.prepareToDraw() }, AppImages.NEUTRAL_TILE) }
        }
        is ImageRequest.Wallpaper -> decodeWallpaper(request)
    }

    private fun finish(bitmap: Bitmap, color: Int, luminance: Float = 0.3f): LoadedImage {
        val hw = bitmap.copy(Bitmap.Config.HARDWARE, false)
        if (hw != null) bitmap.recycle()
        val out = hw ?: bitmap
        return LoadedImage(out.asImageBitmap().also { it.prepareToDraw() }, color, luminance)
    }

    private fun decodeUri(uri: Uri, widthPx: Int): Bitmap? {
        val source = ImageDecoder.createSource(appContext.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (w > widthPx && w > 0) decoder.setTargetSize(widthPx, (h * widthPx.toFloat() / w).roundToInt().coerceAtLeast(1))
        }
    }

    private fun decodeWallpaper(request: ImageRequest.Wallpaper): LoadedImage? {
        if (!request.file.exists()) return null
        val source = ImageDecoder.createSource(request.file)
        val full = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            if (w > request.widthPx && w > 0) {
                decoder.setTargetSize(request.widthPx, (h * request.widthPx.toFloat() / w).roundToInt().coerceAtLeast(1))
            }
        }
        val out = if (request.blurred) Blur.blurredThumbnail(full).also { full.recycle() } else full
        return finish(out, AppImages.NEUTRAL_TILE)
    }
}

/** Decodes a poster for one URI scheme. Blocking, runs on the loader's IO threads. */
fun interface PosterFetcher {
    fun fetch(uri: Uri, widthPx: Int): Bitmap?
}

/** Loads [request] asynchronously; returns null until the image is ready (or if it does not exist). */
@Composable
fun rememberImage(request: ImageRequest?): LoadedImage? {
    val key = request?.key
    val generation = ImageLoader.generation
    var image by remember(key, generation) { mutableStateOf(key?.let { ImageLoader.peek(it) }) }
    if (request != null && image == null) {
        LaunchedEffect(key, generation) { image = ImageLoader.load(request) }
    }
    return image
}

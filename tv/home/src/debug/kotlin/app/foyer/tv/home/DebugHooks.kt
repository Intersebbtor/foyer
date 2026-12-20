package app.foyer.tv.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.Log
import androidx.core.graphics.ColorUtils
import app.foyer.tv.core.ContentAvailability
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import app.foyer.tv.core.ContentRowsSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Debug build only. `adb shell run-as app.foyer.tv touch files/debug_fake_content` switches the
 * home screen to sample content rows, so the CONTENT layout can be checked before task D lands.
 */
internal object DebugHooks {
    @Volatile private var fake: FakeContentRows? = null

    fun contentOverride(context: Context): ContentRowsSource? {
        if (!File(context.filesDir, "debug_fake_content").exists()) return null
        return fake ?: synchronized(this) { fake ?: FakeContentRows(context).also { fake = it } }
    }
}

private class FakeContentRows(context: Context) : ContentRowsSource {
    override val availability: StateFlow<ContentAvailability> = MutableStateFlow(ContentAvailability.AVAILABLE)
    override val rows: StateFlow<List<ContentRow>>

    init {
        val dir = File(context.cacheDir, "fake-posters").apply { mkdirs() }
        val watch = listOf(
            "Stille Wasser" to "Staffel 2 · Folge 4",
            "Die letzte Fähre" to "Noch 38 Min.",
            "Nordlicht" to "Dokumentation",
            "Küchengeschichten" to "Folge 11",
            "Unter Sternen" to "Noch 1 Std. 12 Min.",
            "Der Leuchtturm" to "Staffel 1 · Folge 1",
        )
        val watchItems = watch.mapIndexed { i, (title, sub) ->
            val file = poster(dir, "w$i", 640, 360, 25f + i * 47f)
            ContentItem(
                id = "w$i", packageName = "app.foyer.sample", title = title, subtitle = sub,
                posterUri = "file://" + file.absolutePath, aspectRatio = 16f / 9f,
                progress = listOf(0.35f, 0.8f, null, 0.15f, 0.55f, null)[i], intentUri = null,
            )
        }
        val films = listOf("Abendrot", "Glut", "Halbmond", "Laternen", "Zugvögel", "Kaminfeuer", "Seeblick")
        val filmItems = films.mapIndexed { i, title ->
            val file = poster(dir, "p$i", 360, 540, 200f + i * 31f)
            ContentItem(
                id = "p$i", packageName = "app.foyer.sample2", title = title, subtitle = "Spielfilm · ${2019 + i}",
                posterUri = "file://" + file.absolutePath, aspectRatio = 2f / 3f, progress = null, intentUri = null,
            )
        }
        rows = MutableStateFlow(
            listOf(
                ContentRow("watch", "app.foyer.sample", "Weiterschauen", watchItems),
                ContentRow("films", "app.foyer.sample2", "Filme für heute Abend", filmItems),
            ),
        )
    }

    override fun refresh() {}
    override fun open(item: ContentItem): Boolean {
        Log.i("FoyerDebug", "open content ${item.id}")
        return true
    }

    private fun poster(dir: File, name: String, w: Int, h: Int, hue: Float): File {
        val file = File(dir, "$name.png")
        if (file.exists()) return file
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val top = ColorUtils.HSLToColor(floatArrayOf(hue % 360f, 0.45f, 0.30f))
        val bottom = ColorUtils.HSLToColor(floatArrayOf((hue + 30f) % 360f, 0.35f, 0.08f))
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        })
        val sun = ColorUtils.HSLToColor(floatArrayOf((hue + 15f) % 360f, 0.85f, 0.65f))
        val cx = w * 0.62f
        val cy = h * 0.48f
        val r = minOf(w, h) * 0.22f
        c.drawCircle(cx, cy, r * 2.4f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, r * 2.4f, ColorUtils.setAlphaComponent(sun, 110), 0, Shader.TileMode.CLAMP)
        })
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = sun })
        val hill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ColorUtils.HSLToColor(floatArrayOf((hue + 40f) % 360f, 0.3f, 0.06f)) }
        val path = android.graphics.Path().apply {
            moveTo(0f, h * 0.70f)
            cubicTo(w * 0.3f, h * 0.58f, w * 0.6f, h * 0.78f, w.toFloat(), h * 0.64f)
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }
        c.drawPath(path, hill)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }
}

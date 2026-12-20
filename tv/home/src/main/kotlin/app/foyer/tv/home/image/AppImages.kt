package app.foyer.tv.home.image

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

/** Renders app banners and icons into bitmaps. All calls block; run them off the main thread. */
internal class AppImages(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    fun banner(packageName: String): Drawable? {
        val leanback = leanbackComponent(packageName)
        return try {
            leanback?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(packageName)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
    }

    fun icon(packageName: String): Drawable? = try {
        val info = pm.getApplicationInfo(packageName, 0)
        val res = pm.getResourcesForApplication(info)
        val hiRes = if (info.icon != 0) {
            runCatching { res.getDrawableForDensity(info.icon, DisplayMetrics.DENSITY_XXXHIGH, null) }.getOrNull()
        } else null
        hiRes ?: pm.getApplicationIcon(info)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } catch (e: Exception) {
        null
    }

    private fun leanbackComponent(packageName: String): ComponentName? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(packageName)
        val ri = pm.queryIntentActivities(intent, 0).firstOrNull() ?: return null
        return ComponentName(ri.activityInfo.packageName, ri.activityInfo.name)
    }

    companion object {
        /** Draws [drawable] into a software bitmap [width] wide, keeping its aspect ratio (fallback [fallbackAspect]). */
        fun render(drawable: Drawable, width: Int, fallbackAspect: Float): Bitmap {
            val iw = drawable.intrinsicWidth
            val ih = drawable.intrinsicHeight
            val aspect = if (iw > 0 && ih > 0) iw.toFloat() / ih else fallbackAspect
            val w = if (drawable is BitmapDrawable && iw > 0) minOf(width, iw * 2) else width
            val h = (w / aspect).roundToInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val old = drawable.copyBounds()
            drawable.setBounds(0, 0, w, h)
            drawable.draw(canvas)
            drawable.bounds = old
            return bmp
        }

        /**
         * Dominant hue of an icon, returned as a calm, dark tile color (ARGB).
         * Builds a hue histogram weighted by saturation and brightness; grey icons get a neutral tone.
         */
        fun dominantTileColor(bitmap: Bitmap): Int {
            val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            val bins = FloatArray(24)
            val hueSum = FloatArray(24)
            val hsl = FloatArray(3)
            for (y in 0 until small.height) for (x in 0 until small.width) {
                val c = small.getPixel(x, y)
                if (android.graphics.Color.alpha(c) < 128) continue
                ColorUtils.colorToHSL(c, hsl)
                val sat = hsl[1]
                val light = hsl[2]
                if (sat < 0.25f || light < 0.12f || light > 0.9f) continue
                val weight = sat * (1f - kotlin.math.abs(light - 0.5f) * 2f).coerceAtLeast(0.1f)
                val bin = ((hsl[0] / 360f) * bins.size).toInt().coerceIn(0, bins.size - 1)
                bins[bin] += weight
                hueSum[bin] += hsl[0] * weight
            }
            if (small !== bitmap) small.recycle()
            val best = bins.indices.maxBy { bins[it] }
            if (bins[best] < 0.8f) return NEUTRAL_TILE
            val hue = hueSum[best] / bins[best]
            return ColorUtils.HSLToColor(floatArrayOf(hue, 0.38f, 0.22f))
        }

        fun averageLuminance(bitmap: Bitmap): Float {
            val small = Bitmap.createScaledBitmap(bitmap, 16, 9, true)
            var sum = 0.0
            for (y in 0 until small.height) for (x in 0 until small.width) {
                sum += ColorUtils.calculateLuminance(small.getPixel(x, y))
            }
            if (small !== bitmap) small.recycle()
            return (sum / (small.width * small.height)).toFloat()
        }

        const val NEUTRAL_TILE = 0xFF2A2C33.toInt()
    }
}

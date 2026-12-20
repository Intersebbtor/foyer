package app.foyer.tv.home.image

import android.graphics.Bitmap

/**
 * Pre-computed blur, works on API 30 (no RenderEffect) and costs nothing per frame.
 * The image is shrunk to 1/8, blurred with three box passes (close to a Gaussian),
 * and later drawn scaled up, which smooths it further.
 */
internal object Blur {
    private const val DOWNSCALE = 8
    private const val RADIUS = 4

    fun blurredThumbnail(source: Bitmap): Bitmap {
        val w = (source.width / DOWNSCALE).coerceAtLeast(1)
        val h = (source.height / DOWNSCALE).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(px.size)
        repeat(3) {
            boxPass(px, tmp, w, h, horizontal = true)
            boxPass(tmp, px, w, h, horizontal = false)
        }
        val out = if (small.isMutable) small else small.copy(Bitmap.Config.ARGB_8888, true)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }

    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = RADIUS * 2 + 1
        for (line in 0 until lines) {
            var r = 0; var g = 0; var b = 0
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            for (i in -RADIUS..RADIUS) {
                val p = src[idx(i)]
                r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                val out = src[idx(i - RADIUS)]
                val inn = src[idx(i + RADIUS + 1)]
                r += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}

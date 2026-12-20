package app.foyer.tv.home.image

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlin.math.roundToInt

/**
 * Loads content-row posters over HTTPS. Deliberately minimal: plain GET, no cookies, only a generic
 * User-Agent, https-only redirects, 5 s / 10 s timeouts, 2 MB cap per image, disk LRU cache (~50 MB).
 * With [enabled] off only already cached files are used.
 */
internal class HttpsPosterFetcher(
    private val cacheDir: File,
    private val enabled: () -> Boolean,
) : PosterFetcher {

    override fun fetch(uri: Uri, widthPx: Int): Bitmap? {
        val url = uri.toString()
        val file = File(cacheDir, sha256(url))
        if (file.exists()) {
            file.setLastModified(System.currentTimeMillis())
        } else {
            if (!enabled()) return null
            if (!download(url, file)) return null
            trimCache()
        }
        return try {
            decode(file, widthPx)
        } catch (e: IOException) {
            file.delete()
            null
        }
    }

    private fun download(start: String, target: File): Boolean {
        var url = start
        repeat(MAX_REDIRECTS + 1) {
            if (!url.startsWith("https://", ignoreCase = true)) return false
            val conn = URL(url).openConnection() as? HttpsURLConnection ?: return false
            try {
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = CONNECT_TIMEOUT_MS
                conn.readTimeout = READ_TIMEOUT_MS
                conn.setRequestProperty("User-Agent", "Foyer")
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location") ?: return false
                    url = URL(URL(url), location).toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) return false
                if (conn.contentLengthLong > MAX_BYTES) return false
                cacheDir.mkdirs()
                val tmp = File(cacheDir, target.name + ".part")
                var total = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_BYTES) {
                                out.close(); tmp.delete(); return false
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                return tmp.renameTo(target)
            } catch (e: Exception) {
                return false
            } finally {
                conn.disconnect()
            }
        }
        return false
    }

    private fun decode(file: File, widthPx: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (w > widthPx && w > 0) decoder.setTargetSize(widthPx, (h * widthPx.toFloat() / w).roundToInt().coerceAtLeast(1))
        }

    private fun trimCache() {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_CACHE_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_CACHE_BYTES * 8 / 10) break
            total -= f.length()
            f.delete()
        }
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_REDIRECTS = 3
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 10_000
        const val MAX_BYTES = 2L * 1024 * 1024
        const val MAX_CACHE_BYTES = 50L * 1024 * 1024
    }
}

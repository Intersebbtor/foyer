package app.foyer.tv.home.wallpaper

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommonsParserTest {
    private fun page(
        title: String = "File:Lake view.jpg",
        mime: String = "image/jpeg",
        w: Int = 4000,
        h: Int = 2500,
        thumb: String? = "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Lake_view.jpg/1920px-Lake_view.jpg",
    ): String {
        val thumbPart = thumb?.let { ""","thumburl":"$it"""" } ?: ""
        return """{"pageid":1,"ns":6,"title":"$title","imageinfo":[{"width":$w,"height":$h,"mime":"$mime"$thumbPart}]}"""
    }

    private fun response(vararg pages: String) =
        """{"batchcomplete":"","query":{"pages":{${pages.mapIndexed { i, p -> "\"${i + 1}\":$p" }.joinToString(",")}}}}"""

    @Test
    fun acceptsLandscapePhoto() {
        val photos = CommonsParser.parse(response(page()))
        assertEquals(1, photos.size)
        assertEquals("Lake view", photos[0].title)
        assertEquals(4000, photos[0].width)
        assertTrue(photos[0].url.startsWith("https://upload.wikimedia.org/"))
    }

    @Test
    fun acceptsThumbHost() {
        assertEquals(1, CommonsParser.parse(response(page(thumb = "https://thumb.wikimedia.org/x/1920px-a.jpg"))).size)
    }

    @Test
    fun acceptsPng() = assertEquals(1, CommonsParser.parse(response(page(mime = "image/png"))).size)

    @Test
    fun rejectsOtherMime() {
        listOf("image/svg+xml", "image/tiff", "image/gif", "application/pdf", "image/webp").forEach {
            assertEquals(0, CommonsParser.parse(response(page(mime = it))).size, it)
        }
    }

    @Test
    fun rejectsPortraitSquareAndNearSquare() {
        assertEquals(0, CommonsParser.parse(response(page(w = 2000, h = 3000), page(w = 2000, h = 2000), page(w = 2400, h = 2000))).size)
        assertEquals(1, CommonsParser.parse(response(page(w = 2401, h = 2000))).size)
    }

    @Test
    fun rejectsSmallWidth() = assertEquals(0, CommonsParser.parse(response(page(w = 1919, h = 1000))).size)

    @Test
    fun rejectsMissingOrForeignThumb() {
        assertEquals(0, CommonsParser.parse(response(page(thumb = null))).size)
        assertEquals(0, CommonsParser.parse(response(page(thumb = "https://evil.com/a.jpg"))).size)
        assertEquals(0, CommonsParser.parse(response(page(thumb = "http://upload.wikimedia.org/a.jpg"))).size)
    }

    @Test
    fun malformedJsonGivesEmpty() {
        assertEquals(0, CommonsParser.parse("not json").size)
        assertEquals(0, CommonsParser.parse("""{"batchcomplete":""}""").size)
        assertEquals(0, CommonsParser.parse("""{"query":{"pages":{"1":5,"2":{"imageinfo":[]},"3":{"imageinfo":[7]}}}}""").size)
    }

    @Test
    fun hostAllowlist() {
        assertTrue(CommonsParser.isAllowedUrl("https://commons.wikimedia.org/w/api.php?x=1"))
        assertTrue(CommonsParser.isAllowedUrl("https://upload.wikimedia.org/x.jpg"))
        assertTrue(CommonsParser.isAllowedUrl("https://thumb.wikimedia.org/x.jpg"))
        assertTrue(CommonsParser.isAllowedUrl("HTTPS://UPLOAD.WIKIMEDIA.ORG/x.jpg"))
        listOf(
            "http://upload.wikimedia.org/x.jpg",
            "https://wikimedia.org/x",
            "https://en.wikipedia.org/x",
            "https://upload.wikimedia.org.evil.com/x.jpg",
            "https://evil.com/upload.wikimedia.org/x.jpg",
            "https://upload.wikimedia.org@evil.com/x.jpg",
            "https://evil.com@upload.wikimedia.org/x.jpg",
            "https://upload.wikimedia.org:8443/x.jpg",
            "https://evilupload.wikimedia.org/x.jpg",
            "ftp://upload.wikimedia.org/x",
            "file:///etc/passwd",
            "//upload.wikimedia.org/x.jpg",
            "",
        ).forEach { assertFalse(CommonsParser.isAllowedUrl(it), it) }
    }

    @Test
    fun searchUrlEncodesTheme() {
        val url = CommonsParser.searchUrl("Nebel Wald")!!
        assertTrue(url.startsWith("https://commons.wikimedia.org/w/api.php?"))
        assertTrue(url.contains("gsrsearch=Nebel%20Wald%20incategory%3AQuality_images%20filew%3A%3E1919"), url)
        assertTrue(url.contains("iiurlwidth=1920"))
        assertTrue(CommonsParser.isAllowedUrl(url))
        assertTrue(CommonsParser.searchUrl("Alpen", "Featured_pictures")!!.contains("Featured_pictures"))
    }

    @Test
    fun searchUrlRejectsInvalidTheme() {
        assertNull(CommonsParser.searchUrl("a:b"))
        assertNull(CommonsParser.searchUrl(""))
        assertNull(CommonsParser.searchUrl("x&action=delete"))
    }

    @Test
    fun busyErrorIsRetryable() {
        assertTrue(CommonsParser.isRetryableError("""{"error":{"code":"cirrussearch-too-busy-error","info":"busy"}}"""))
        assertFalse(CommonsParser.isRetryableError("""{"error":{"code":"badvalue"}}"""))
        assertFalse(CommonsParser.isRetryableError("""{"batchcomplete":""}"""))
        assertFalse(CommonsParser.isRetryableError("not json"))
    }
}

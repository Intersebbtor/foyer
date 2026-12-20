package app.foyer.tv.home.wallpaper

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedditParserTest {
    private fun post(
        id: String, url: String, w: Int = 4000, h: Int = 2500, nsfw: Boolean = false,
        preview: String = "https://preview.redd.it/$id.jpg?width=4000&amp;s=abc", extra: String = "",
    ) = """{"kind":"t3","data":{"id":"$id","title":"Title $id","url":"$url","over_18":$nsfw$extra,
        "preview":{"images":[{"source":{"url":"$preview","width":$w,"height":$h}}]}}}"""

    private fun listing(vararg posts: String, after: String? = "t3_abc123") =
        """{"kind":"Listing","data":{"after":${after?.let { "\"$it\"" } ?: "null"},"children":[${posts.joinToString(",")}]}}"""

    @Test fun keepsOrderAndFiltersPortraitNsfwVideoGallerySmall() {
        val page = RedditParser.parse(listing(
            post("a1", "https://i.redd.it/a1.jpg"),
            post("p1", "https://i.redd.it/p1.jpg", w = 2000, h = 3000),
            post("n1", "https://i.redd.it/n1.jpg", nsfw = true),
            post("v1", "https://v.redd.it/v1", extra = ""","is_video":true"""),
            post("g1", "https://www.reddit.com/gallery/g1", extra = ""","is_gallery":true"""),
            post("s1", "https://i.redd.it/s1.jpg", w = 1000, h = 600),
            post("b2", "https://i.imgur.com/b2.png"),
        ))
        assertEquals(listOf("a1", "b2"), page.photos.map { it.id })
        assertEquals("https://i.redd.it/a1.jpg", page.photos[0].url)
        assertEquals("t3_abc123", page.after)
    }

    @Test fun nonImageLinkFallsBackToPreview() {
        val page = RedditParser.parse(listing(post("f1", "https://www.flickr.com/photos/x/1", preview = "https://preview.redd.it/f1.jpg?s=1")))
        assertEquals("https://preview.redd.it/f1.jpg?s=1", page.photos.single().url)
    }

    @Test fun foreignPreviewHostIsDropped() {
        val page = RedditParser.parse(listing(post("x1", "https://evil.example/x.jpg", preview = "https://evil.example/p.jpg")))
        assertTrue(page.photos.isEmpty())
    }

    @Test fun malformedAndEndOfListing() {
        assertTrue(RedditParser.parse("not json").photos.isEmpty())
        assertNull(RedditParser.parse(listing(after = null)).after)
        assertNull(RedditParser.parse(listing(after = "x&y=1")).after)
    }

    @Test fun urls() {
        assertEquals("https://oauth.reddit.com/r/EarthPorn/top?t=all&limit=100&raw_json=1&after=t3_zz9", RedditParser.listingUrl("EarthPorn", "t3_zz9", true))
        assertEquals("https://www.reddit.com/r/EarthPorn/top.json?t=all&limit=100&raw_json=1", RedditParser.listingUrl("EarthPorn", "bad cursor", false))
        assertNull(RedditParser.listingUrl("../x", null, true))
        assertTrue(RedditParser.isAllowedUrl("https://i.redd.it/a.jpg"))
        assertFalse(RedditParser.isAllowedUrl("http://i.redd.it/a.jpg"))
        assertFalse(RedditParser.isAllowedUrl("https://i.redd.it.evil.com/a.jpg"))
        assertFalse(RedditParser.isAllowedUrl("https://user@i.redd.it/a.jpg"))
    }

    @Test fun token() {
        assertEquals("abc", RedditParser.parseToken("""{"access_token":"abc","token_type":"bearer"}"""))
        assertNull(RedditParser.parseToken("""{"error":"unauthorized_client"}"""))
    }
}

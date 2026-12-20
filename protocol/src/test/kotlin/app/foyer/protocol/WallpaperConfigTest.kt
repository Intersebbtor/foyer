package app.foyer.protocol

import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RedditSource
import app.foyer.protocol.model.WallpaperConfig
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.model.WallpaperThemes
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WallpaperConfigTest {
    private val json = EnvelopeCodec.json

    @Test
    fun oldWallpaperJsonWithoutNewFieldsParsesWithDefaults() {
        val old = """{"kind":"IMAGE","gradientPreset":"ocean","imageName":"a.jpg","dim":0.5,"blur":true}"""
        val wp = json.decodeFromString(WallpaperConfig.serializer(), old)
        assertEquals(WallpaperKind.IMAGE, wp.kind)
        assertEquals("a.jpg", wp.imageName)
        assertEquals(RedditSource.DEFAULT_SUBREDDIT, wp.subreddit)
        assertEquals("", wp.redditClientId)
        assertEquals(60, wp.rotateMinutes)
    }

    @Test
    fun oldLauncherConfigStillParses() {
        val old = """{"revision":7,"wallpaper":{"kind":"GRADIENT","gradientPreset":"ember"},"showClock":false}"""
        val config = json.decodeFromString(LauncherConfig.serializer(), old)
        assertEquals(7, config.revision)
        assertEquals(WallpaperKind.GRADIENT, config.wallpaper.kind)
    }

    @Test
    fun commonsJsonKeepsThemes() {
        val old = """{"kind":"COMMONS","themes":["Berge"],"rotateMinutes":15}"""
        val wp = json.decodeFromString(WallpaperConfig.serializer(), old)
        assertEquals(WallpaperKind.COMMONS, wp.kind)
        assertEquals(listOf("Berge"), wp.themes)
        assertEquals(15, wp.rotateMinutes)
    }

    @Test
    fun themeValidation() {
        listOf("Landschaft", "a", "Nebel Wald", "Städte bei Nacht", "Schwarz-Weiß", "A".repeat(60), "Alpen 2024").forEach { assertTrue(WallpaperThemes.isValid(it), it) }
        listOf("", " ", "A".repeat(61), " lead", "trail ", "a:b", "incategory:Foo", "\"x\"", "a\nb", "a&b=c", "a%20b", "a|b", "---").forEach { assertFalse(WallpaperThemes.isValid(it), it) }
        assertEquals("Nebel Wald", WallpaperThemes.normalize("  Nebel \t  Wald "))
        assertNull(WallpaperThemes.normalize("a:b"))
    }

    @Test
    fun unknownKindFallsBackToGradient() {
        val wp = json.decodeFromString(WallpaperConfig.serializer(), """{"kind":"HOLOGRAM"}""")
        assertEquals(WallpaperKind.GRADIENT, wp.kind)
    }

    @Test
    fun redditConfigRoundTrips() {
        val config = LauncherConfig(wallpaper = WallpaperConfig(kind = WallpaperKind.REDDIT, subreddit = "wallpapers", redditClientId = "abcdefghij1234", rotateMinutes = 15))
        val text = json.encodeToString(LauncherConfig.serializer(), config)
        assertTrue(text.contains("\"REDDIT\""))
        assertEquals(config, json.decodeFromString(LauncherConfig.serializer(), text))
    }

    @Test
    fun subredditNormalization() {
        assertEquals("EarthPorn", RedditSource.normalizeSubreddit("EarthPorn"))
        assertEquals("EarthPorn", RedditSource.normalizeSubreddit(" r/EarthPorn "))
        assertEquals("EarthPorn", RedditSource.normalizeSubreddit("/r/EarthPorn/"))
        assertEquals("EarthPorn", RedditSource.normalizeSubreddit("https://www.reddit.com/r/EarthPorn/top/?t=all"))
        listOf("", "a", "x y", "a/b", "A".repeat(22), "_lead", "../etc").forEach { assertNull(RedditSource.normalizeSubreddit(it), it) }
    }

    @Test
    fun clientIdValidation() {
        assertTrue(RedditSource.isValidClientId("abcDEF123_-xyz"))
        assertEquals("abcDEF123_-xyz", RedditSource.normalizeClientId("  abcDEF123_-xyz "))
        listOf("", "short", "has space here", "a:b:c:d:e:f:g", "x".repeat(41)).forEach { assertFalse(RedditSource.isValidClientId(it), it) }
    }
}

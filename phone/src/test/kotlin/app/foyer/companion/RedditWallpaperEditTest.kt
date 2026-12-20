package app.foyer.companion

import app.foyer.companion.config.ConfigEditor
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.WallpaperKind
import kotlin.test.Test
import kotlin.test.assertEquals

class RedditWallpaperEditTest {
    private val base = LauncherConfig()

    @Test fun selectKeepsFallbackPreset() {
        val c = ConfigEditor.selectRedditWallpaper(ConfigEditor.setWallpaperPreset(base, "ocean"))
        assertEquals(WallpaperKind.REDDIT, c.wallpaper.kind)
        assertEquals("ocean", c.wallpaper.gradientPreset)
    }

    @Test fun subredditIsNormalizedOrIgnored() {
        assertEquals("wallpapers", ConfigEditor.setSubreddit(base, " r/wallpapers/ ").wallpaper.subreddit)
        assertEquals(base, ConfigEditor.setSubreddit(base, "x y"))
    }

    @Test fun clientIdSetClearAndReject() {
        val set = ConfigEditor.setRedditClientId(base, " abcdefghij123 ")
        assertEquals("abcdefghij123", set.wallpaper.redditClientId)
        assertEquals("", ConfigEditor.setRedditClientId(set, "  ").wallpaper.redditClientId)
        assertEquals(set, ConfigEditor.setRedditClientId(set, "bad id"))
    }

    @Test fun interval() {
        assertEquals(360, ConfigEditor.setRotateMinutes(base, 360).wallpaper.rotateMinutes)
    }
}

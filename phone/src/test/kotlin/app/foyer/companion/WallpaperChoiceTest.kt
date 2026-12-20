package app.foyer.companion

import app.foyer.companion.config.ConfigEditor
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.WallpaperKind
import kotlin.test.Test
import kotlin.test.assertEquals

class WallpaperChoiceTest {
    @Test fun applyTakesChoiceButKeepsDimBlurAndImage() {
        val tv = LauncherConfig().let { it.copy(wallpaper = it.wallpaper.copy(dim = 0.7f, blur = true, imageName = "a.jpg")) }
        val draft = tv.wallpaper.copy(kind = WallpaperKind.REDDIT, subreddit = "wallpapers", redditClientId = "abcdefghij12", rotateMinutes = 15, dim = 0f, blur = false, imageName = null)
        val c = ConfigEditor.applyWallpaperChoice(tv, draft)
        assertEquals(WallpaperKind.REDDIT, c.wallpaper.kind)
        assertEquals("wallpapers", c.wallpaper.subreddit)
        assertEquals("abcdefghij12", c.wallpaper.redditClientId)
        assertEquals(15, c.wallpaper.rotateMinutes)
        assertEquals(0.7f, c.wallpaper.dim)
        assertEquals(true, c.wallpaper.blur)
        assertEquals("a.jpg", c.wallpaper.imageName)
    }
}

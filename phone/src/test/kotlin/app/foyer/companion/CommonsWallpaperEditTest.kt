package app.foyer.companion

import app.foyer.companion.config.ConfigEditor
import app.foyer.companion.config.ThemeSuggestions
import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.model.WallpaperThemes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommonsWallpaperEditTest {
    private val base = LauncherConfig()

    @Test fun selectKeepsFallbackPreset() {
        val c = ConfigEditor.selectCommonsWallpaper(ConfigEditor.setWallpaperPreset(base, "ocean"))
        assertEquals(WallpaperKind.COMMONS, c.wallpaper.kind)
        assertEquals("ocean", c.wallpaper.gradientPreset)
    }

    @Test fun presetKeepsThemes() {
        val c = ConfigEditor.setWallpaperPreset(ConfigEditor.addTheme(base, "Fjord"), "ember")
        assertEquals(WallpaperKind.GRADIENT, c.wallpaper.kind)
        assertEquals(listOf("Landschaft", "Berge", "Nordlicht", "Fjord"), c.wallpaper.themes)
    }

    @Test fun addValidatesAndDeduplicates() {
        var c = ConfigEditor.addTheme(base, "  Nebel   Wald ")
        assertEquals("Nebel Wald", c.wallpaper.themes.last())
        c = ConfigEditor.addTheme(c, "nebel wald")
        c = ConfigEditor.addTheme(c, "a:b")
        c = ConfigEditor.addTheme(c, "")
        assertEquals(4, c.wallpaper.themes.size)
    }

    @Test fun listIsCapped() {
        var c = base
        repeat(15) { c = ConfigEditor.addTheme(c, "Thema $it") }
        assertEquals(WallpaperThemes.MAX_COUNT, c.wallpaper.themes.size)
    }

    @Test fun removeAndInterval() {
        val c = ConfigEditor.setRotateMinutes(ConfigEditor.removeTheme(base, "Berge"), 360)
        assertEquals(listOf("Landschaft", "Nordlicht"), c.wallpaper.themes)
        assertEquals(360, c.wallpaper.rotateMinutes)
    }

    @Test fun suggestionsAreValidAndFilterable() {
        assertTrue(ThemeSuggestions.ALL.size >= 60)
        assertTrue(ThemeSuggestions.ALL.all(WallpaperThemes::isValid))
        assertEquals(ThemeSuggestions.ALL.size, ThemeSuggestions.filter("").size)
        assertTrue("Seen in den Alpen" in ThemeSuggestions.filter("alpen"))
        assertTrue("Alpen" !in ThemeSuggestions.filter("alpen", exclude = listOf("alpen")))
    }
}

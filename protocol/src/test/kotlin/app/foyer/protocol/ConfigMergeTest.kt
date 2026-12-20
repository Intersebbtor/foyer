package app.foyer.protocol

import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.server.ConfigMerge
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfigMergeTest {
    private val current = LauncherConfig().let {
        it.copy(wallpaper = it.wallpaper.copy(kind = WallpaperKind.REDDIT, redditClientId = "abcdefghij1234", subreddit = "EarthPorn"))
    }

    /** Simulates an older phone app: it does not know the Reddit fields and leaves them out. */
    private fun sentByOldPhone(edit: (LauncherConfig) -> LauncherConfig): JsonObject {
        val full = EnvelopeCodec.json.encodeToJsonElement(LauncherConfig.serializer(), edit(current)).jsonObject
        val wp = full.getValue("wallpaper").jsonObject
        return JsonObject(full + ("wallpaper" to JsonObject(wp - "redditClientId" - "subreddit")))
    }

    @Test
    fun missingFieldsKeepTvValue() {
        val sent = sentByOldPhone { it.copy(wallpaper = it.wallpaper.copy(themes = listOf("Meer"))) }
        val merged = ConfigMerge.keepMissing(current, sent)
        assertEquals("abcdefghij1234", merged.wallpaper.redditClientId)
        assertEquals("EarthPorn", merged.wallpaper.subreddit)
        assertEquals(listOf("Meer"), merged.wallpaper.themes)
    }

    @Test
    fun sentValuesWinIncludingEmptyLists() {
        val sent = EnvelopeCodec.json.encodeToJsonElement(
            LauncherConfig.serializer(),
            current.copy(wallpaper = current.wallpaper.copy(redditClientId = "", themes = emptyList())),
        )
        val merged = ConfigMerge.keepMissing(current, sent)
        assertEquals("", merged.wallpaper.redditClientId)
        assertEquals(emptyList(), merged.wallpaper.themes)
    }
}

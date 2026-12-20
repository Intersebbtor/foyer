package app.foyer.tv.home.data

import app.foyer.protocol.model.LauncherConfig
import app.foyer.protocol.model.RowConfig
import app.foyer.protocol.model.RowKind
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfigOpsStarterTest {
    private val oldOrder = LauncherConfig(
        rows = listOf(
            RowConfig("stremio", "Stremio", RowKind.STREMIO),
            RowConfig("favorites", "Favoriten", RowKind.FAVORITES),
            RowConfig("content", "Weiterschauen", RowKind.CONTENT),
            RowConfig("all", "Alle Apps", RowKind.ALL_APPS),
        ),
    )

    @Test
    fun movesAllAppsUpAndSeedsKnownAppsFirst() {
        val out = ConfigOps.applyStarterLayout(oldOrder, listOf("a.one", "com.google.android.youtube.tv", "com.stremio.one", "b.two"))
        assertEquals(listOf("favorites", "stremio", "all", "content"), out.rows.map { it.id })
        assertEquals(
            listOf("com.stremio.one", "com.google.android.youtube.tv", "a.one", "b.two"),
            out.rows.first { it.kind == RowKind.FAVORITES }.packages,
        )
    }

    @Test
    fun keepsExistingFavorites() {
        val withFav = ConfigOps.addFavorite(oldOrder, "x.y")
        val out = ConfigOps.applyStarterLayout(withFav, listOf("com.stremio.one"))
        assertEquals(listOf("x.y"), out.rows.first { it.kind == RowKind.FAVORITES }.packages)
    }
}

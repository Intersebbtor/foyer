package app.foyer.tv.channels

import app.foyer.protocol.model.ContentRowsConfig
import app.foyer.tv.core.ContentItem
import app.foyer.tv.core.ContentRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RowBuilderTest {
    private fun item(id: String, pkg: String) = ContentItem(id, pkg, id, null, null, 1.78f, null, null)
    private val rows = listOf(
        ContentRow("ch:1", "a.app", "A", listOf(item("1", "a.app"), item("2", "a.app"))),
        ContentRow("ch:2", "b.app", "B", listOf(item("3", "b.app"))),
        ContentRow(WATCH_NEXT_ROW_ID, WATCH_NEXT_ROW_PACKAGE, "W", listOf(item("4", "a.app"), item("5", "b.app"))),
    )

    @Test fun disabledHidesEverything() {
        assertEquals(emptyList(), applyConfig(rows, ContentRowsConfig(enabled = false)))
    }

    @Test fun missingKeyMeansShown() {
        assertEquals(rows, applyConfig(rows, ContentRowsConfig()))
    }

    @Test fun perAppFiltersItemsAndDropsEmptyRows() {
        val out = applyConfig(rows, ContentRowsConfig(perApp = mapOf("b.app" to false)))
        assertEquals(listOf("ch:1", WATCH_NEXT_ROW_ID), out.map { it.id })
        assertEquals(listOf("4"), out.last().items.map { it.id })
    }

    @Test fun watchNextEmptyIsNull() {
        assertNull(watchNextRow(emptyList()))
    }

    @Test fun progress() {
        assertEquals(0.25f, progressOf(25, 100))
        assertEquals(1f, progressOf(200, 100))
        assertNull(progressOf(0, 100))
        assertNull(progressOf(10, 0))
    }

    @Test fun aspect() {
        assertEquals(16f / 9f, aspectRatioOf(0))
        assertEquals(1f, aspectRatioOf(3))
        assertEquals(2f / 3f, aspectRatioOf(4))
        assertEquals(16f / 9f, aspectRatioOf(99))
    }
}

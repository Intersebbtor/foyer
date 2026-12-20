package app.foyer.tv.home.data

import app.foyer.protocol.model.LauncherConfig
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConfigStoreTest {
    private fun tempFile(): File = File(Files.createTempDirectory("foyer").toFile(), "launcher-config.json")

    @Test
    fun updateBumpsRevisionAndPersists() = runBlocking {
        val file = tempFile()
        val store = FileLauncherConfigStore(file)
        val stored = store.update { it.copy(showClock = false) }
        assertEquals(1, stored.revision)
        val reloaded = FileLauncherConfigStore(file).config.value
        assertEquals(1, reloaded.revision)
        assertEquals(false, reloaded.showClock)
        assertTrue(file.parentFile!!.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun replaceIfCurrentRejectsStaleRevision() = runBlocking {
        val store = FileLauncherConfigStore(tempFile())
        store.update { it }
        assertNull(store.replaceIfCurrent(LauncherConfig(revision = 0)))
        val ok = store.replaceIfCurrent(store.config.value.copy(accentColor = "#73B9CB"))
        assertEquals(2, ok?.revision)
        assertEquals("#73B9CB", store.config.value.accentColor)
    }

    @Test
    fun corruptFileFallsBackToDefaults() {
        val file = tempFile().apply { writeText("{not json") }
        val store = FileLauncherConfigStore(file)
        assertEquals(LauncherConfig(), store.config.value)
        assertTrue(File(file.parentFile, file.name + ".corrupt").exists())
    }
}

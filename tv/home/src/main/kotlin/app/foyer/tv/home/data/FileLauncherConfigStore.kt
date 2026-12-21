package app.foyer.tv.home.data

import app.foyer.protocol.model.LauncherConfig
import app.foyer.tv.core.LauncherConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * [LauncherConfigStore] backed by one JSON file. Writes are atomic (temp file + fsync + rename)
 * and serialized by a mutex, so concurrent updates from the UI and the phone link never interleave.
 */
class FileLauncherConfigStore(
    private val file: File,
    private val stremioInstalled: () -> Boolean = { true },
) : LauncherConfigStore {

    private val mutex = Mutex()
    private val state = MutableStateFlow(load())

    override val config: StateFlow<LauncherConfig> = state.asStateFlow()

    // NonCancellable: once a change is written, the in-memory state must follow,
    // even if the caller's scope (e.g. a closing dialog) is cancelled meanwhile.
    override suspend fun update(transform: (LauncherConfig) -> LauncherConfig): LauncherConfig =
        withContext(NonCancellable) { mutex.withLock {
            val current = state.value
            val next = transform(current).copy(revision = current.revision + 1)
            persist(next)
            state.value = next
            next
        } }

    override suspend fun replaceIfCurrent(newConfig: LauncherConfig): LauncherConfig? =
        withContext(NonCancellable) { mutex.withLock {
            val current = state.value
            if (newConfig.revision != current.revision) return@withLock null
            val next = newConfig.migrated(stremioInstalled()).copy(revision = current.revision + 1)
            persist(next)
            state.value = next
            next
        } }

    private fun load(): LauncherConfig {
        if (!file.exists()) return LauncherConfig()
        return try {
            JSON.decodeFromString(LauncherConfig.serializer(), file.readText()).migrated(stremioInstalled())
        } catch (e: Exception) {
            // Keep the broken file for diagnosis, start from defaults.
            file.renameTo(File(file.parentFile, file.name + ".corrupt"))
            LauncherConfig()
        }
    }

    private suspend fun persist(config: LauncherConfig) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(JSON.encodeToString(LauncherConfig.serializer(), config).toByteArray())
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("Could not store launcher config")
        }
    }

    companion object {
        private val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

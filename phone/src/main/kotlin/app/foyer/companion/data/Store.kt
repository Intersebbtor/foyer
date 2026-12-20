package app.foyer.companion.data

import app.foyer.protocol.tr

import android.content.Context
import android.os.Build
import app.foyer.protocol.PairedTv
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class StoredState(
    val deviceName: String,
    val tvs: List<PairedTv> = emptyList(),
    /** Fingerprint of the TV to connect to on start. */
    val activeFingerprint: String? = null,
    val language: app.foyer.protocol.AppLanguage = app.foyer.protocol.AppLanguage.SYSTEM,
)

/**
 * Paired TVs and the device name, as one JSON file in noBackupFilesDir (never backed up).
 * Writes go through a temp file + rename so a crash cannot leave half a file.
 */
class CompanionStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "companion.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun load(): StoredState = runCatching {
        json.decodeFromString(StoredState.serializer(), file.readText())
    }.getOrElse { StoredState(deviceName = defaultDeviceName()) }

    fun save(state: StoredState) {
        val tmp = File(file.parentFile, "companion.json.tmp")
        tmp.writeText(json.encodeToString(StoredState.serializer(), state))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Could not store companion state" }
        }
    }

    companion object {
        fun defaultDeviceName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: tr("Handy", "Phone")
    }
}

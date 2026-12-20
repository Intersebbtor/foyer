package app.foyer.protocol.server

import app.foyer.protocol.tr

import app.foyer.protocol.EnvelopeCodec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A phone the TV is paired with. */
@Serializable
data class PairedPeer(val name: String, val fingerprint: String, val pairedAtEpochMs: Long)

/**
 * Paired phones, persisted as JSON in [file] (app-private, no backup). Writes are atomic (temp + rename).
 * At most [maxDevices] entries; the oldest pairing is dropped first.
 */
class PairedDeviceStore(private val file: File, private val maxDevices: Int = 16) {
    private val serializer = ListSerializer(PairedPeer.serializer())
    private val _devices = MutableStateFlow(load())
    val devices: StateFlow<List<PairedPeer>> = _devices.asStateFlow()

    fun contains(fingerprint: String): Boolean = find(fingerprint) != null

    fun find(fingerprint: String): PairedPeer? = _devices.value.firstOrNull { it.fingerprint == fingerprint }

    @Synchronized
    fun add(name: String, fingerprint: String, nowMs: Long = System.currentTimeMillis()): PairedPeer {
        val peer = PairedPeer(sanitizeDeviceName(name), fingerprint, nowMs)
        val list = (_devices.value.filter { it.fingerprint != fingerprint } + peer)
            .sortedBy { it.pairedAtEpochMs }
            .takeLast(maxDevices)
        persist(list)
        return peer
    }

    @Synchronized
    fun remove(fingerprint: String): Boolean {
        val list = _devices.value.filter { it.fingerprint != fingerprint }
        if (list.size == _devices.value.size) return false
        persist(list)
        return true
    }

    private fun persist(list: List<PairedPeer>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { out ->
            out.write(EnvelopeCodec.json.encodeToString(serializer, list).toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        _devices.value = list
    }

    private fun load(): List<PairedPeer> {
        if (!file.isFile) return emptyList()
        return runCatching { EnvelopeCodec.json.decodeFromString(serializer, file.readText(Charsets.UTF_8)) }
            .getOrDefault(emptyList())
    }
}

/** Trims, removes control characters and caps the length of a name sent by a phone. */
fun sanitizeDeviceName(name: String): String =
    name.filterNot { it.isISOControl() }.trim().take(64).ifEmpty { tr("Handy", "Phone") }

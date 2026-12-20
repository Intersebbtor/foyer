package app.foyer.tv.system

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.ReceivedFile
import app.foyer.tv.core.FileInbox
import app.foyer.tv.core.IncomingFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/**
 * Inbox = MediaStore Download/Foyer (visible to the user), wallpaper = filesDir/wallpaper.
 * The list of received files comes from [metaFile]; entries whose MediaStore row vanished are dropped on startup.
 */
internal class InboxStore(private val context: Context) : FileInbox {
    private data class Entry(val file: ReceivedFile, val uri: Uri)

    private val resolver = context.contentResolver
    private val metaFile = File(context.filesDir, "inbox-meta.json")
    private val wallpaperDir = File(context.filesDir, "wallpaper")
    private val entries = LinkedHashMap<String, Entry>()
    private val loaded = CompletableDeferred<Unit>()
    private val _files = MutableStateFlow<List<ReceivedFile>>(emptyList())
    override val files: StateFlow<List<ReceivedFile>> = _files

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { locked { load() } }.onFailure { Log.w(TAG, "meta load failed", it) }
            loaded.complete(Unit)
        }
    }

    // ------------------------------------------------------------------ write

    override suspend fun beginWrite(name: String, size: Long, mime: String, target: FileTarget): IncomingFile =
        withContext(Dispatchers.IO) {
            loaded.await()
            val safeName = NameSanitizer.sanitize(name)
            if (size < 0) throw IOException("invalid size")
            when (target) {
                FileTarget.INBOX -> beginInbox(safeName, size, mime)
                FileTarget.WALLPAPER -> beginWallpaper(safeName, size, mime)
            }
        }

    private suspend fun beginInbox(name: String, size: Long, mime: String): IncomingFile {
        checkSpace(Environment.getExternalStorageDirectory(), size)
        // Same name replaces the earlier upload instead of creating "name (1)".
        locked { entries.remove(name)?.let { runCatching { resolver.delete(it.uri, null, null) } } }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, effectiveMime(name, mime))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Foyer")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("MediaStore insert failed")
        val out = try {
            resolver.openOutputStream(uri) ?: throw IOException("cannot open output")
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        // MediaStore may rename on a collision with a file we do not own.
        val actual = queryDisplayName(uri) ?: name
        return Incoming(actual, size, effectiveMime(actual, mime), FileTarget.INBOX, out, uri = uri, temp = null)
    }

    private fun beginWallpaper(name: String, size: Long, mime: String): IncomingFile {
        if (size > MAX_WALLPAPER_BYTES) throw IOException("wallpaper too large")
        checkSpace(context.filesDir, size)
        wallpaperDir.mkdirs()
        val temp = File(wallpaperDir, "$name.part")
        return Incoming(name, size, mime, FileTarget.WALLPAPER, temp.outputStream(), uri = null, temp = temp)
    }

    private fun checkSpace(dir: File, size: Long) {
        val free = runCatching { StatFs(dir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        if (size + RESERVE_BYTES > free) throw IOException("not enough free space")
    }

    private inner class Incoming(
        private val name: String,
        private val size: Long,
        private val mime: String,
        private val target: FileTarget,
        raw: OutputStream,
        private val uri: Uri?,
        private val temp: File?,
    ) : IncomingFile {
        private val digest = MessageDigest.getInstance("SHA-256")
        private var written = 0L
        private var done = false
        private val sink = raw.buffered(64 * 1024)

        override val output: OutputStream = object : OutputStream() {
            override fun write(b: Int) { sink.write(b); digest.update(b.toByte()); written++ }
            override fun write(b: ByteArray, off: Int, len: Int) { sink.write(b, off, len); digest.update(b, off, len); written += len }
            override fun flush() = sink.flush()
            override fun close() = sink.close()
        }

        override suspend fun commit(expectedSha256: String): ReceivedFile = withContext(Dispatchers.IO) {
            check(!done) { "already finished" }
            done = true
            try {
                sink.flush()
                sink.close()
            } catch (e: IOException) {
                discard()
                throw e
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(expectedSha256.trim(), ignoreCase = true)) {
                discard()
                throw IOException("checksum mismatch")
            }
            if (written != size) {
                discard()
                throw IOException("size mismatch: expected $size, got $written")
            }
            val now = System.currentTimeMillis()
            when (target) {
                FileTarget.INBOX -> {
                    val u = uri!!
                    val upd = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(u, upd, null, null)
                    val rf = ReceivedFile(name, written, mime, actualHash, now, isApk(name, mime))
                    locked {
                        entries[name] = Entry(rf, u)
                        persist()
                        publish()
                    }
                    rf
                }
                FileTarget.WALLPAPER -> {
                    val dest = File(wallpaperDir, name)
                    if (dest.exists()) dest.delete()
                    if (!temp!!.renameTo(dest)) throw IOException("rename failed")
                    ReceivedFile(name, written, mime, actualHash, now, false)
                }
            }
        }

        override suspend fun abort() = withContext(Dispatchers.IO) {
            if (done) return@withContext
            done = true
            runCatching { sink.close() }
            discard()
        }

        private fun discard() {
            uri?.let { runCatching { resolver.delete(it, null, null) } }
            temp?.delete()
        }
    }

    // ----------------------------------------------------------- list / open

    override suspend fun delete(name: String): Boolean = withContext(Dispatchers.IO) {
        loaded.await()
        val safe = NameSanitizer.sanitize(name)
        val removed = locked {
            val e = entries.remove(safe)
            if (e != null) {
                runCatching { resolver.delete(e.uri, null, null) }
                persist()
                publish()
            }
            e != null
        }
        removed || wallpaperFile(safe)?.delete() == true
    }

    override fun open(name: String): Boolean {
        val entry = entryBlocking(NameSanitizer.sanitize(name)) ?: return false
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(entry.uri, entry.file.mime)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    override fun wallpaperFile(imageName: String): File? {
        val f = File(wallpaperDir, NameSanitizer.sanitize(imageName))
        return f.takeIf { it.isFile && it.canonicalFile.parentFile == wallpaperDir.canonicalFile }
    }

    // ----------------------------------------------- used by the ApkInstaller

    fun fileEntry(name: String): ReceivedFile? = entryBlocking(NameSanitizer.sanitize(name))?.file

    fun openInput(name: String): InputStream? =
        entryBlocking(NameSanitizer.sanitize(name))?.let { resolver.openInputStream(it.uri) }

    private inline fun <T> locked(block: () -> T): T = synchronized(entries) { block() }

    private fun entryBlocking(name: String): Entry? = locked { entries[name] }

    // --------------------------------------------------------------- storage

    private fun publish() {
        val list = entries.values.map { it.file }.sortedByDescending { it.receivedAtEpochMs }
        _files.value = list
    }

    private fun load() {
        if (!metaFile.exists()) return
        val arr = JSONObject(metaFile.readText()).optJSONArray("files") ?: return
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val uri = Uri.parse(o.getString("uri"))
            if (!rowExists(uri)) continue
            val rf = ReceivedFile(
                name = o.getString("name"), size = o.getLong("size"), mime = o.getString("mime"),
                sha256 = o.getString("sha256"), receivedAtEpochMs = o.getLong("at"), isApk = o.getBoolean("isApk"),
            )
            entries[rf.name] = Entry(rf, uri)
        }
        publish()
    }

    private fun persist() {
        val arr = JSONArray()
        for (e in entries.values) arr.put(JSONObject().apply {
            put("name", e.file.name); put("size", e.file.size); put("mime", e.file.mime)
            put("sha256", e.file.sha256); put("at", e.file.receivedAtEpochMs); put("isApk", e.file.isApk)
            put("uri", e.uri.toString())
        })
        val tmp = File(metaFile.parentFile, metaFile.name + ".tmp")
        tmp.writeText(JSONObject().put("files", arr).toString())
        if (!tmp.renameTo(metaFile)) { metaFile.delete(); tmp.renameTo(metaFile) }
    }

    private fun rowExists(uri: Uri): Boolean = runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun effectiveMime(name: String, provided: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        val byExt = if (ext.isEmpty()) null else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return byExt ?: provided.ifBlank { "application/octet-stream" }
    }

    private fun isApk(name: String, mime: String) =
        name.endsWith(".apk", ignoreCase = true) || mime == APK_MIME

    companion object {
        private const val TAG = "FoyerInbox"
        const val APK_MIME = "application/vnd.android.package-archive"
        private const val MAX_WALLPAPER_BYTES = 32L * 1024 * 1024
        private const val RESERVE_BYTES = 64L * 1024 * 1024
    }
}

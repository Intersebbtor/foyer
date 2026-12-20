package app.foyer.tv.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.RemoteKey
import app.foyer.tv.core.FoyerGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.security.MessageDigest

/**
 * Debug-only adb entry point. Results go to logcat, tag "FoyerDebug".
 *
 *   adb shell am broadcast -n app.foyer.tv/app.foyer.tv.system.DebugReceiver \
 *       -a app.foyer.tv.debug.CMD --es cmd set_text --es text "hello"
 *
 * cmd: status | set_text | submit | key (--es key DPAD_DOWN) | move (--ef dx --ef dy) | tap (--ez long)
 *      | scroll (--ef dx --ef dy) | write_text (--es name --es text [--es target wallpaper])
 *      | write_file (--es name --es path <relative to filesDir> [--es target ...]) | list | delete | open
 *      | install (--es name) | can_install | watch_focus (--ei seconds)
 */
class DebugReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        val pending = goAsync()
        scope.launch {
            try {
                run(context, cmd, intent)
            } catch (e: Throwable) {
                Log.e(TAG, "$cmd failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun run(context: Context, cmd: String, i: Intent) {
        val g = FoyerGraph
        val name = i.getStringExtra("name").orEmpty()
        val target = if (i.getStringExtra("target") == "wallpaper") FileTarget.WALLPAPER else FileTarget.INBOX
        when (cmd) {
            "status" -> Log.i(TAG, "takeover=${g.homeTakeover.serviceEnabled.value} input=${g.remoteInput.available.value} canInstall=${g.apkInstaller.canInstall()}")
            "set_text" -> g.remoteInput.setText(i.getStringExtra("text").orEmpty())
            "submit" -> g.remoteInput.submit()
            "key" -> g.remoteInput.key(RemoteKey.valueOf(i.getStringExtra("key").orEmpty()))
            "move" -> g.remoteInput.movePointer(i.getFloatExtra("dx", 0f), i.getFloatExtra("dy", 0f))
            "tap" -> g.remoteInput.tap(i.getBooleanExtra("long", false))
            "scroll" -> g.remoteInput.scroll(i.getFloatExtra("dx", 0f), i.getFloatExtra("dy", 0f))
            "write_text" -> write(name, i.getStringExtra("text").orEmpty().toByteArray(), target)
            "write_file" -> write(name, File(context.filesDir, i.getStringExtra("path").orEmpty()).readBytes(), target)
            "list" -> g.fileInbox.files.value.forEach { Log.i(TAG, "file $it") }
            "delete" -> Log.i(TAG, "delete $name -> ${g.fileInbox.delete(name)}")
            "open" -> Log.i(TAG, "open $name -> ${g.fileInbox.open(name)}")
            "can_install" -> Log.i(TAG, "canInstall=${g.apkInstaller.canInstall()}")
            "install" -> {
                val collector = scope.launch { g.apkInstaller.status.collect { Log.i(TAG, "install status $it") } }
                g.apkInstaller.install(name)
                withTimeoutOrNull(60_000) { g.apkInstaller.status.first { it.name == name && it.state != app.foyer.protocol.model.InstallState.PENDING } }
                collector.cancel()
            }
            "watch_focus" -> {
                // Runs detached so the broadcast queue is not blocked.
                val secs = i.getIntExtra("seconds", 20)
                Log.i(TAG, "watching focus for ${secs}s")
                scope.launch { withTimeoutOrNull(secs * 1000L) { g.remoteInput.focus.collect { Log.i(TAG, "focus $it") } } }
            }
            else -> Log.w(TAG, "unknown cmd $cmd")
        }
    }

    private suspend fun write(name: String, bytes: ByteArray, target: FileTarget) {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val incoming = FoyerGraph.fileInbox.beginWrite(name, bytes.size.toLong(), "application/octet-stream", target)
        try {
            incoming.output.write(bytes)
            val rf = incoming.commit(sha)
            Log.i(TAG, "written $rf")
        } catch (e: Exception) {
            incoming.abort()
            Log.e(TAG, "write failed", e)
        }
    }

    private companion object { const val TAG = "FoyerDebug" }
}

package app.foyer.tv.link

import app.foyer.protocol.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.foyer.protocol.FoyerLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * Keeps the TLS server alive (foreground service, type connectedDevice) and announces it via NSD
 * as `_foyer._tcp` with TXT `v=1` and `fp=<first 16 chars of the TV fingerprint>`.
 */
class LinkForegroundService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var nsdListener: NsdManager.RegistrationListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(emptyList()),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
        )
        val controller = LinkModule.controller ?: run {
            stopSelf()
            return
        }
        scope.launch {
            val info = try {
                controller.startServer()
            } catch (e: Exception) {
                Log.e(LinkController.TAG, "server start failed: ${e.javaClass.simpleName}")
                stopSelf()
                return@launch
            }
            registerNsd(controller.tvName(), info)
        }
        scope.launch {
            controller.connectedDevices.collect { devices ->
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, notification(devices.map { it.name }))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        unregisterNsd()
        scope.cancel()
        LinkModule.controller?.let { controller ->
            runBlocking { withContext(NonCancellable + Dispatchers.IO) { controller.stopServer() } }
        }
        super.onDestroy()
    }

    private fun registerNsd(name: String, info: ServerInfo) {
        val nsd = getSystemService(NsdManager::class.java) ?: return
        val service = NsdServiceInfo().apply {
            serviceName = name
            serviceType = FoyerLink.NSD_SERVICE_TYPE
            port = info.port
            setAttribute("v", FoyerLink.PROTOCOL_VERSION.toString())
            setAttribute("fp", info.fingerprint.take(16))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                Log.i(LinkController.TAG, "NSD registered as ${serviceInfo.serviceName}")
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(LinkController.TAG, "NSD registration failed: $errorCode")
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        nsdListener = listener
        nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    private fun unregisterNsd() {
        val listener = nsdListener ?: return
        nsdListener = null
        runCatching { getSystemService(NsdManager::class.java)?.unregisterService(listener) }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, tr("Handy-Verbindung", "Phone connection"), NotificationManager.IMPORTANCE_LOW,
        ).apply { description = tr("Zeigt, ob die Foyer-App auf deinem Handy verbunden ist.", "Shows whether the Foyer app on your phone is connected.") }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun notification(connected: List<String>): Notification {
        val text = if (connected.isEmpty()) {
            tr("Bereit für die Foyer-App", "Ready for the Foyer app")
        } else {
            tr("Verbunden: ${connected.joinToString(", ")}", "Connected: ${connected.joinToString(", ")}")
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_link_notification)
            .setContentTitle(tr("Foyer", "Foyer"))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "foyer_link"
        const val NOTIFICATION_ID = 4755
    }
}

package app.foyer.companion.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import app.foyer.protocol.FoyerLink
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** A TV found on the network. [fingerprintPrefix] is the first 16 chars announced in the TXT record. */
data class DiscoveredTv(val name: String, val host: String, val port: Int, val fingerprintPrefix: String?)

/** Finds Foyer TVs via NSD (`_foyer._tcp`). Emits the full list on every change. */
fun discoverTvs(context: Context): Flow<List<DiscoveredTv>> = callbackFlow {
    val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    val found = LinkedHashMap<String, DiscoveredTv>()
    val queue = ArrayDeque<NsdServiceInfo>()
    var resolving = false

    fun publish() { trySend(found.values.toList()) }

    @Suppress("DEPRECATION")
    fun resolveNext() {
        if (resolving) return
        val next = queue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(found) { resolving = false; resolveNext() }
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                synchronized(found) {
                    val host = info.host?.hostAddress
                    if (host != null) {
                        val fp = info.attributes["fp"]?.toString(Charsets.UTF_8)
                        found[info.serviceName] = DiscoveredTv(info.serviceName, host, info.port, fp)
                        publish()
                    }
                    resolving = false
                    resolveNext()
                }
            }
        })
    }

    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { close() }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            synchronized(found) { queue.addLast(serviceInfo); resolveNext() }
        }
        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            synchronized(found) { found.remove(serviceInfo.serviceName); publish() }
        }
    }
    trySend(emptyList())
    nsd.discoverServices(FoyerLink.NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}

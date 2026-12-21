package app.foyer.companion.setup

import android.content.Context
import android.net.ConnectivityManager
import app.foyer.companion.data.ANDROID_TV_SERVICE_TYPE
import app.foyer.companion.data.discoverTvs
import app.foyer.protocol.net.PrivateAddresses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** A device that could get Foyer. [name] is null when only its open debugging port was found. */
data class TvCandidate(val host: String, val name: String?, val debugging: Boolean, val port: Int = AdbConnection.PORT)

/**
 * Finds TVs in the home network in two ways: by the name every Android TV announces, and by looking
 * which devices have network debugging switched on (some TVs announce nothing).
 */
object TvFinder {
    private const val CONNECT_TIMEOUT_MS = 500
    private const val PARALLEL = 48

    fun find(context: Context): Flow<List<TvCandidate>> = channelFlow {
        val named = MutableStateFlow<Map<String, String>>(emptyMap())
        val open = MutableStateFlow<Set<String>>(emptySet())
        launch { discoverTvs(context, ANDROID_TV_SERVICE_TYPE).collect { list -> named.value = list.associate { it.host to it.name } } }
        // Named TVs are checked often, so that the list reacts while the user flips the switch on the TV.
        launch {
            while (true) {
                named.value.keys.forEach { host -> if (isOpen(host)) open.value += host else open.value -= host }
                delay(2_000)
            }
        }
        launch {
            while (true) {
                val found = scan(neighbours(ownAddress(context)))
                open.value = open.value.filter { it in named.value }.toSet() + found
                delay(10_000)
            }
        }
        combine(named, open) { names, ports ->
            names.map { (host, name) -> TvCandidate(host, name, host in ports) } +
                (ports - names.keys).sorted().map { TvCandidate(it, null, true) }
        }.distinctUntilChanged().collect { send(it) }
    }.flowOn(Dispatchers.IO)

    fun isOpen(host: String, port: Int = AdbConnection.PORT): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
    }.isSuccess

    private suspend fun scan(hosts: List<String>): Set<String> = coroutineScope {
        hosts.chunked(PARALLEL).flatMap { part ->
            part.map { host -> async(Dispatchers.IO) { host.takeIf { isOpen(it) } } }.awaitAll().filterNotNull()
        }.toSet()
    }

    private fun ownAddress(context: Context): InetAddress? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        return cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && PrivateAddresses.isPrivate(it) }
    }

    /** The 253 other addresses of the phone's own /24 network. Never anything outside the home network. */
    internal fun neighbours(own: InetAddress?): List<String> {
        val b = (own as? Inet4Address)?.address ?: return emptyList()
        val prefix = b.take(3).joinToString(".") { (it.toInt() and 0xFF).toString() }
        val self = b[3].toInt() and 0xFF
        return (1..254).filter { it != self }.map { "$prefix.$it" }
    }

    /** Accepts "192.168.1.20" or "192.168.1.20:5555"; null unless it is a home-network IPv4 address. */
    internal fun parseAddress(text: String): Pair<String, Int>? {
        val m = Regex("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?::(\\d{1,5}))?").matchEntire(text.trim()) ?: return null
        val parts = m.groupValues.subList(1, 5).map { it.toInt() }
        if (parts.any { it > 255 }) return null
        val address = InetAddress.getByAddress(ByteArray(4) { parts[it].toByte() })
        val port = m.groupValues[5].ifEmpty { AdbConnection.PORT.toString() }.toInt()
        return if (PrivateAddresses.isPrivate(address) && port in 1..65535) parts.joinToString(".") to port else null
    }
}

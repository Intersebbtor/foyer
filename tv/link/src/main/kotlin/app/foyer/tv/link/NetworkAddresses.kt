package app.foyer.tv.link

import android.content.Context
import android.net.ConnectivityManager
import app.foyer.protocol.net.PrivateAddresses
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface

/** Finds the TV's own home-network address for the QR code. */
internal object NetworkAddresses {
    fun lanAddress(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val fromActive = cm?.activeNetwork?.let { cm.getLinkProperties(it) }
            ?.linkAddresses?.map { it.address }
            ?.let(::pick)
        if (fromActive != null) return fromActive
        val all = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
        }.getOrDefault(emptyList())
        return pick(all)
    }

    /** Private IPv4 only (easy to type, no scope ids), never loopback or public addresses. */
    private fun pick(addresses: List<InetAddress>): String? =
        addresses.firstOrNull { it is Inet4Address && !it.isLoopbackAddress && PrivateAddresses.isPrivate(it) }
            ?.hostAddress
}

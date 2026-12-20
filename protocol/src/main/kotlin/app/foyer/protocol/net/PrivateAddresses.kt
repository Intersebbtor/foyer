package app.foyer.protocol.net

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Home-network address check (docs/MVP.md §1.1): RFC 1918, link-local, loopback, IPv6 ULA fc00::/7.
 * IPv4-mapped and IPv4-compatible IPv6 addresses are checked by their embedded IPv4 address.
 */
object PrivateAddresses {
    fun isPrivate(address: InetAddress): Boolean = when (address) {
        is Inet4Address -> isPrivateV4(address.address)
        is Inet6Address -> isPrivateV6(address.address)
        else -> false
    }

    private fun isPrivateV4(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 10 || // 10.0.0.0/8
            (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12
            (b0 == 192 && b1 == 168) || // 192.168.0.0/16
            (b0 == 169 && b1 == 254) || // 169.254.0.0/16 link-local
            b0 == 127 // 127.0.0.0/8 loopback
    }

    private fun isPrivateV6(b: ByteArray): Boolean {
        val first10Zero = (0 until 10).all { b[it].toInt() == 0 }
        // IPv4-mapped ::ffff:a.b.c.d
        if (first10Zero && b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()) {
            return isPrivateV4(b.copyOfRange(12, 16))
        }
        if (first10Zero && b[10].toInt() == 0 && b[11].toInt() == 0) {
            // ::1 loopback; other IPv4-compatible forms (deprecated) by the embedded address, :: rejected.
            if ((12 until 15).all { b[it].toInt() == 0 }) return b[15].toInt() == 1
            return isPrivateV4(b.copyOfRange(12, 16))
        }
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return (b0 and 0xFE) == 0xFC || // fc00::/7 ULA
            (b0 == 0xFE && (b1 and 0xC0) == 0x80) // fe80::/10 link-local
    }
}

package app.foyer.companion.setup

import java.math.BigInteger
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SetupTest {
    private val service = "app.foyer.tv/app.foyer.tv.system.FoyerAccessibilityService"

    @Test fun publicKeyStructMatchesAndroidFormatAndVerifiesSignature() {
        val key = AdbKey.generate()
        val message = key.publicKeyMessage("foyer@My Phone").toString(Charsets.UTF_8)
        assertTrue(message.endsWith(" foyer@MyPhone\u0000"))
        val b = ByteBuffer.wrap(Base64.getDecoder().decode(message.substringBefore(' '))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(524, b.remaining())
        assertEquals(64, b.int)
        val n0inv = BigInteger.valueOf(b.int.toLong() and 0xFFFFFFFFL)
        val n = BigInteger(1, ByteArray(256).also(b::get).reversedArray())
        val rr = BigInteger(1, ByteArray(256).also(b::get).reversedArray())
        val e = BigInteger.valueOf(b.int.toLong())
        val word = BigInteger.ONE.shiftLeft(32)
        assertEquals(word - BigInteger.ONE, (n0inv * n).mod(word))
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n), rr)

        val token = ByteArray(20) { it.toByte() }
        val plain = BigInteger(1, key.sign(token)).modPow(e, n).toByteArray()
        assertEquals(1, plain[0]) // leading 0x00 dropped, then block type 01
        assertContentEquals(token, plain.copyOfRange(plain.size - 20, plain.size))
    }

    @Test fun serviceListKeepsOthersAndAddsFoyerOnce() {
        assertEquals(service, TvInstaller.withService("null\n"))
        assertEquals(service, TvInstaller.withService(""))
        assertEquals("a.b/.C:$service", TvInstaller.withService("a.b/.C\n"))
        assertEquals("a.b/.C:$service", TvInstaller.withService("app.foyer.tv/.system.FoyerAccessibilityService:a.b/.C"))
        assertEquals(service, TvInstaller.withService("x'; reboot; '"))
    }

    @Test fun parsesTvAnswers() {
        assertEquals("1.0.0", TvInstaller.parseVersionName("  versionCode=100\n    versionName=1.0.0\n"))
        assertNull(TvInstaller.parseVersionName("Unable to find package: app.foyer.tv"))
        assertEquals("foyer://pair?v=1&n=A", TvInstaller.parsePairingLink("Broadcast completed: result=-1, data=\"foyer://pair?v=1&n=A\"\n"))
        assertNull(TvInstaller.parsePairingLink("Broadcast completed: result=0"))
        assertEquals(SetupException.Kind.OTHER_SIGNATURE, TvInstaller.classifyInstallError("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]"))
    }

    @Test fun addressesStayInTheHomeNetwork() {
        assertEquals("192.168.1.20" to 5555, TvFinder.parseAddress(" 192.168.1.20 "))
        assertEquals("10.0.2.2" to 6555, TvFinder.parseAddress("10.0.2.2:6555"))
        assertNull(TvFinder.parseAddress("8.8.8.8"))
        assertNull(TvFinder.parseAddress("192.168.1.300"))
        assertNull(TvFinder.parseAddress("tv.local"))
        val n = TvFinder.neighbours(InetAddress.getByName("192.168.1.20"))
        assertEquals(253, n.size)
        assertFalse("192.168.1.20" in n)
        assertTrue(TvFinder.neighbours(null).isEmpty())
    }
}

package app.foyer.protocol

import app.foyer.protocol.client.FoyerTvConnector
import app.foyer.protocol.crypto.DeviceIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Manual end-to-end test against a TV emulator (skipped unless FOYER_E2E_URI is set):
 *   adb -s emulator-5560 forward tcp:47555 tcp:47555
 *   adb -s emulator-5560 shell am start -n app.foyer.tv/app.foyer.tv.link.PairingActivity
 *   FOYER_E2E_URI="<uri from logcat tag FoyerLink>" ./gradlew :protocol:test --tests '*EmulatorE2ETest*'
 * The host in the URI (emulator address) is replaced by 127.0.0.1 (adb port forward).
 */
class EmulatorE2ETest {
    @Test
    fun pairAndReadConfig() = runBlocking<Unit> {
        val raw = System.getenv("FOYER_E2E_URI")
        assumeTrue("FOYER_E2E_URI not set", !raw.isNullOrBlank())
        val uri = assertNotNull(PairingUri.parse(raw!!), "invalid pairing uri").copy(host = "127.0.0.1")
        val connector = FoyerTvConnector(DeviceIdentity.generate("Foyer E2E"))
        val tv = connector.pairWithQr(uri, "JVM-Testclient")
        println("E2E paired: $tv")
        connector.connect(tv, "JVM-Testclient").use { session ->
            val config = session.getConfig()
            println("E2E config.get: revision=${config.revision} rows=${config.rows.map { it.id }}")
            val info = session.systemInfo()
            println("E2E system.info: $info")
            val stored = session.setConfig(config.copy(showClock = !config.showClock))
            assertEquals(config.revision + 1, stored.revision)
            println("E2E config.set ok: revision=${stored.revision}")
            println("E2E apps: ${session.listApps().size}")
        }
        // A second, unpaired phone must be refused.
        val stranger = FoyerTvConnector(DeviceIdentity.generate("Stranger"))
        val error = runCatching { stranger.connect(tv, "Stranger") }.exceptionOrNull()
        println("E2E stranger refused: $error")
        assertEquals(ErrorCode.denied, (error as LinkException).code)
    }

    /** FOYER_E2E_CODE=<6 digits from logcat>; confirm on the TV with DPAD_CENTER while this waits. */
    @Test
    fun codePairing() = runBlocking<Unit> {
        val code = System.getenv("FOYER_E2E_CODE")
        assumeTrue("FOYER_E2E_CODE not set", !code.isNullOrBlank())
        val connector = FoyerTvConnector(DeviceIdentity.generate("Foyer E2E"))
        val pairing = connector.startCodePairing("127.0.0.1", FoyerLink.DEFAULT_PORT, code!!, "Code-Testclient")
        println("E2E check code on phone: ${pairing.checkCode}")
        val tv = pairing.awaitConfirmation()
        println("E2E code paired: $tv")
        connector.connect(tv, "Code-Testclient").use { println("E2E code config revision=${it.getConfig().revision}") }
    }
}

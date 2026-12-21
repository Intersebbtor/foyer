package app.foyer.protocol

import app.foyer.protocol.client.ClientConnection
import app.foyer.protocol.client.FoyerTvConnector
import app.foyer.protocol.client.LinkClosedException
import app.foyer.protocol.crypto.DeviceIdentity
import app.foyer.protocol.crypto.LinkCrypto
import app.foyer.protocol.model.FileTarget
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.RemoteKey
import app.foyer.protocol.model.WallpaperKind
import app.foyer.protocol.server.PairingController
import app.foyer.protocol.server.PairingState
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** End-to-end tests with real TLS 1.3 sockets on 127.0.0.1. */
class LinkEndToEndTest {
    private val rigs = mutableListOf<TestRig>()

    private fun rig(windowMillis: Long = 120_000) = TestRig(windowMillis).also { rigs += it }

    @After
    fun tearDown() = rigs.forEach { it.close() }

    private suspend fun pairedSession(rig: TestRig): Pair<FoyerTvConnector, TvSession> {
        val connector = rig.newConnector()
        rig.pairing.open()
        connector.pairWithQr(rig.qrUri(), "Pixel")
        return connector to connector.connect(rig.pairedTv(), "Pixel")
    }

    @Test
    fun qrPairingThenConfigGet() = runBlocking<Unit> {
        val rig = rig()
        val connector = rig.newConnector()
        rig.pairing.open()
        val tv = connector.pairWithQr(rig.qrUri(), "Pixel 8")
        assertEquals("Wohnzimmer", tv.name)
        assertEquals(rig.tvIdentity.fingerprint, tv.fingerprint)
        assertEquals(listOf(connector.fingerprint), rig.devices.devices.value.map { it.fingerprint })
        assertEquals("Pixel 8", rig.devices.devices.value.single().name)
        assertIs<PairingState.Closed>(rig.pairing.state.value, "window closes after pairing (single-use secret)")

        val session = connector.connect(tv, "Pixel 8")
        assertEquals(SessionState.Connected, session.state.value)
        assertEquals(rig.backend.config, session.getConfig())
        assertEquals("11", session.systemInfo().androidVersion)
        assertEquals(1, session.listApps().size)
        withTimeout(2_000) { rig.server.connected.first { it == listOf(connector.fingerprint) } }
        session.close()
        withTimeout(2_000) { rig.server.connected.first { it.isEmpty() } }
    }

    @Test
    fun qrSecretIsSingleUse() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val uri = rig.qrUri()
        rig.newConnector().pairWithQr(uri, "A")
        val error = assertFailsWith<Exception> { rig.newConnector().pairWithQr(uri, "B") }
        assertTrue(error is LinkException || error is IOException, "second use must fail: $error")
        assertEquals(1, rig.devices.devices.value.size)
    }

    @Test
    fun knownPhoneCanPairAgain() = runBlocking<Unit> {
        val rig = rig()
        val connector = rig.newConnector()
        rig.pairing.open()
        connector.pairWithQr(rig.qrUri(), "Pixel")
        rig.pairing.open()
        val again = connector.pairWithQr(rig.qrUri(), "Pixel 9")
        connector.connect(again, "Pixel 9").close()
        assertEquals(listOf("Pixel 9"), rig.devices.devices.value.map { it.name })
        // The proof still counts, also for a known phone.
        rig.pairing.open()
        val wrong = rig.qrUri().copy(secret = LinkCrypto.base64Url(ByteArray(16)))
        assertEquals(ErrorCode.denied, assertFailsWith<LinkException> { connector.pairWithQr(wrong, "Pixel") }.code)
    }

    @Test
    fun windowForOnePhoneRefusesOthers() = runBlocking<Unit> {
        val rig = rig()
        val mine = rig.newConnector()
        rig.pairing.open(onlyPeer = mine.fingerprint)
        val uri = rig.qrUri()
        assertEquals(ErrorCode.denied, assertFailsWith<LinkException> { rig.newConnector().pairWithQr(uri, "Evil") }.code)
        mine.pairWithQr(uri, "Pixel")
        assertEquals(listOf(mine.fingerprint), rig.devices.devices.value.map { it.fingerprint })
        // The restriction ends with the window.
        rig.pairing.open()
        rig.newConnector().pairWithQr(rig.qrUri(), "Tablet")
        assertEquals(2, rig.devices.devices.value.size)
    }

    @Test
    fun wrongPinnedFingerprintIsRejected() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val other = DeviceIdentity.generate("Evil TV").fingerprint
        val error = assertFailsWith<LinkException> {
            rig.newConnector().pairWithQr(rig.qrUri().copy(fingerprint = other), "Pixel")
        }
        assertEquals(ErrorCode.denied, error.code)
        assertTrue(rig.devices.devices.value.isEmpty())
    }

    @Test
    fun connectWithWrongFingerprintIsRejected() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.close()
        val other = DeviceIdentity.generate("Evil TV").fingerprint
        val error = assertFailsWith<LinkException> { connector.connect(rig.pairedTv().copy(fingerprint = other), "Pixel") }
        assertEquals(ErrorCode.denied, error.code)
    }

    @Test
    fun wrongQrProofIsDeniedAndRotatesAfterFive() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val original = rig.openState()
        val badUri = rig.qrUri().copy(secret = LinkCrypto.base64Url(ByteArray(16)))
        repeat(PairingController.MAX_WRONG_PROOFS) {
            val error = assertFailsWith<LinkException> { rig.newConnector().pairWithQr(badUri, "Evil") }
            assertEquals(ErrorCode.denied, error.code)
        }
        val rotated = rig.openState()
        assertNotEquals(original.secret, rotated.secret)
        assertNotEquals(original.code, rotated.code)
        // The old (correct) secret is now useless.
        assertFailsWith<LinkException> { rig.newConnector().pairWithQr(badUri.copy(secret = original.secret), "Late") }
        assertTrue(rig.devices.devices.value.isEmpty())
        // The new QR code still works.
        rig.newConnector().pairWithQr(rig.qrUri(), "Pixel")
        assertEquals(1, rig.devices.devices.value.size)
    }

    @Test
    fun windowClosesAfterTooManyWrongProofs() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        repeat(PairingController.MAX_WRONG_PROOFS_PER_WINDOW) {
            runCatching { rig.newConnector().startCodePairing("127.0.0.1", rig.port, "000000", "Evil").awaitConfirmation() }
        }
        assertIs<PairingState.Closed>(rig.pairing.state.value)
    }

    @Test
    fun codePairingWithConfirmation() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val connector = rig.newConnector()
        val pairing = connector.startCodePairing("127.0.0.1", rig.port, rig.openState().code, "Pixel")
        val pending = withTimeout(2_000) {
            rig.pairing.state.first { (it as? PairingState.Open)?.pending != null } as PairingState.Open
        }.pending!!
        assertEquals(pairing.checkCode, pending.checkCode, "both devices show the same check code")
        assertEquals(6, pairing.checkCode.length)
        assertEquals(connector.fingerprint, pending.fingerprint)
        assertTrue(rig.devices.devices.value.isEmpty(), "not stored before confirmation")
        rig.pairing.confirm(true)
        val tv = pairing.awaitConfirmation()
        assertEquals(rig.tvIdentity.fingerprint, tv.fingerprint)
        assertEquals("Pixel", rig.devices.devices.value.single().name)
        val session = connector.connect(tv, "Pixel")
        assertEquals(0L, session.getConfig().revision)
        session.close()
    }

    @Test
    fun codePairingRejectedOnTv() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val pairing = rig.newConnector().startCodePairing("127.0.0.1", rig.port, rig.openState().code, "Pixel")
        withTimeout(2_000) { rig.pairing.state.first { (it as? PairingState.Open)?.pending != null } }
        rig.pairing.confirm(false)
        val error = assertFailsWith<LinkException> { pairing.awaitConfirmation() }
        assertEquals(ErrorCode.denied, error.code)
        assertTrue(rig.devices.devices.value.isEmpty())
        assertNull(rig.openState().pending, "dialog disappears")
    }

    @Test
    fun wrongCodeIsDenied() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val wrong = ((rig.openState().code.toInt() + 1) % 1_000_000).toString().padStart(6, '0')
        val pairing = rig.newConnector().startCodePairing("127.0.0.1", rig.port, wrong, "Evil")
        val error = assertFailsWith<LinkException> { pairing.awaitConfirmation() }
        assertEquals(ErrorCode.denied, error.code)
        assertNull(rig.openState().pending)
    }

    @Test
    fun pairingAfterWindowExpiredIsDenied() = runBlocking<Unit> {
        val rig = rig(windowMillis = 300)
        rig.pairing.open()
        val uri = rig.qrUri()
        delay(500)
        assertIs<PairingState.Closed>(rig.pairing.state.value)
        assertFailsWith<Exception> { rig.newConnector().pairWithQr(uri, "Late") }
        assertTrue(rig.devices.devices.value.isEmpty())
    }

    @Test
    fun unpairedClientWithoutWindowIsRejected() = runBlocking<Unit> {
        val rig = rig()
        val error = assertFailsWith<LinkException> { rig.newConnector().connect(rig.pairedTv(), "Stranger") }
        assertEquals(ErrorCode.denied, error.code)
    }

    @Test
    fun unpairedClientDuringWindowGetsNoData() = runBlocking<Unit> {
        val rig = rig()
        rig.pairing.open()
        val connection = ClientConnection.open(
            DeviceIdentity.generate("x"), "127.0.0.1", rig.port, rig.tvIdentity.fingerprint, rig.clientOptions,
        )
        val error = assertFailsWith<LinkException> { connection.request(MessageType.CONFIG_GET, ClientConnection.EMPTY) }
        assertEquals(ErrorCode.denied, error.code)
        withTimeout(2_000) { while (!connection.isClosed) delay(10) }
    }

    @Test
    fun unpairRevokesAccessImmediately() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.getConfig()
        rig.devices.remove(connector.fingerprint)
        rig.server.disconnect(connector.fingerprint)
        withTimeout(2_000) { session.state.first { it is SessionState.Disconnected } }
        assertFailsWith<LinkException> { connector.connect(rig.pairedTv(), "Pixel") }
    }

    @Test
    fun nonPrivateAddressIsRejectedBeforeHandshake() = runBlocking<Unit> {
        val rig = TestRig(addressFilter = { false }).also { rigs += it }
        rig.pairing.open()
        assertFailsWith<LinkClosedException> { rig.newConnector().pairWithQr(rig.qrUri(), "Pixel") }
        withTimeout(2_000) { while (rig.logs.none { it.contains("non-private") }) delay(10) }
    }

    @Test
    fun clientRefusesPublicAddresses() = runBlocking<Unit> {
        val rig = rig()
        val connector = FoyerTvConnector(DeviceIdentity.generate("p"))
        val error = assertFailsWith<LinkException> { connector.connect(rig.pairedTv().copy(host = "8.8.8.8"), "Pixel") }
        assertEquals(ErrorCode.denied, error.code)
    }

    @Test
    fun configSetConflict() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        val base = session.getConfig()
        val stored = session.setConfig(base.copy(showClock = false))
        assertEquals(base.revision + 1, stored.revision)
        assertFalse(rig.backend.config.showClock)
        val error = assertFailsWith<LinkException> { session.setConfig(base.copy(accentColor = "#FFFFFF")) }
        assertEquals(ErrorCode.conflict, error.code)
        assertEquals("#F2A65A", rig.backend.config.accentColor)
        session.close()
    }

    @Test
    fun configWithPathInWallpaperNameIsDenied() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        val base = session.getConfig()
        val evil = base.copy(wallpaper = base.wallpaper.copy(kind = WallpaperKind.IMAGE, imageName = "../../databases/x"))
        assertEquals(ErrorCode.denied, assertFailsWith<LinkException> { session.setConfig(evil) }.code)
        session.close()
    }

    @Test
    fun fileUploadInChunks() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        val data = ByteArray(300_000) { (it * 7).toByte() }
        val progress = mutableListOf<Long>()
        val file = session.sendFile("film.mkv", "video/x-matroska", data.size.toLong(), FileTarget.INBOX, { ByteArrayInputStream(data) }) {
            progress += it
        }
        assertEquals("film.mkv", file.name)
        assertEquals(LinkCrypto.sha256Hex(data), file.sha256)
        assertContentEquals(data, rig.backend.storedBytes["film.mkv"])
        assertEquals(5, progress.size, "64 KiB chunks")
        assertEquals(data.size.toLong(), progress.last())
        assertEquals(listOf("film.mkv"), session.listFiles().map { it.name })
        session.openFile("film.mkv")
        session.deleteFile("film.mkv")
        assertEquals(ErrorCode.not_found, assertFailsWith<LinkException> { session.deleteFile("film.mkv") }.code)
        session.close()
    }

    @Test
    fun wallpaperUploadUpdatesConfigAndPushesNothingUnasked() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        val png = byteArrayOf(1, 2, 3, 4)
        session.sendFile("bg.png", "image/png", 4, FileTarget.WALLPAPER, { ByteArrayInputStream(png) })
        assertEquals(WallpaperKind.IMAGE, rig.backend.config.wallpaper.kind)
        assertEquals("bg.png", session.getConfig().wallpaper.imageName)
        session.close()
    }

    @Test
    fun fileWithWrongChecksumIsRejected() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.close()
        // Raw connection to send an offer whose checksum does not match the data.
        val connection = ClientConnection.open(
            rawIdentity(connector), "127.0.0.1", rig.port, rig.tvIdentity.fingerprint, rig.clientOptions,
        )
        connection.request(MessageType.HELLO, body(HelloBody(1, "Pixel", "1")))
        val accept = EnvelopeCodec.body(
            connection.request(MessageType.FILE_OFFER, body(FileOfferBody("x.bin", 3, "application/octet-stream", "0".repeat(64), FileTarget.INBOX))),
            FileAcceptBody.serializer(),
        )
        connection.sendChunk(accept.transferId, byteArrayOf(1, 2, 3), 3)
        val error = assertFailsWith<LinkException> { connection.request(MessageType.FILE_DONE, body(FileDoneBody(accept.transferId))) }
        assertEquals(ErrorCode.checksum, error.code)
        assertTrue(rig.backend.stored.isEmpty())
        assertEquals(1, rig.backend.aborted)
        connection.close()
    }

    @Test
    fun fileLargerThanOfferedIsRejected() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.close()
        val connection = ClientConnection.open(rawIdentity(connector), "127.0.0.1", rig.port, rig.tvIdentity.fingerprint, rig.clientOptions)
        val data = byteArrayOf(1, 2, 3, 4)
        val accept = EnvelopeCodec.body(
            connection.request(MessageType.FILE_OFFER, body(FileOfferBody("y.bin", 2, "a/b", LinkCrypto.sha256Hex(data), FileTarget.INBOX))),
            FileAcceptBody.serializer(),
        )
        connection.sendChunk(accept.transferId, data, 4)
        assertEquals(ErrorCode.checksum, assertFailsWith<LinkException> {
            connection.request(MessageType.FILE_DONE, body(FileDoneBody(accept.transferId)))
        }.code)
        connection.close()
    }

    @Test
    fun pathTraversalFileNameIsDenied() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        for (name in listOf("../evil.apk", "a/b", ".hidden", "..", "x\u0000y")) {
            val error = assertFailsWith<LinkException>(name) {
                session.sendFile(name, "a/b", 1, FileTarget.INBOX, { ByteArrayInputStream(byteArrayOf(1)) })
            }
            assertEquals(ErrorCode.denied, error.code)
        }
        session.close()
    }

    @Test
    fun installErrorsMapToCodes() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        assertEquals(ErrorCode.not_found, assertFailsWith<LinkException> { session.installFile("none.apk") }.code)
        session.sendFile("app.apk", "application/vnd.android.package-archive", 1, FileTarget.INBOX, { ByteArrayInputStream(byteArrayOf(9)) })
        assertEquals(ErrorCode.denied, assertFailsWith<LinkException> { session.installFile("app.apk") }.code)
        session.close()
    }

    @Test
    fun appImagesAndLaunch() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        assertContentEquals(rig.backend.images["app.big"], session.appImage("app.big", ImageKind.banner))
        assertContentEquals(rig.backend.images["app.small"], session.appImage("app.small", ImageKind.icon))
        assertNull(session.appImage("app.none", ImageKind.icon))
        session.launchApp("app.big")
        assertEquals(ErrorCode.not_found, assertFailsWith<LinkException> { session.launchApp("app.none") }.code)
        session.close()
    }

    @Test
    fun inputMessages() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        session.sendText("hallo", TextAction.set)
        session.sendText("hallo", TextAction.submit)
        session.sendKey(RemoteKey.DPAD_CENTER)
        session.tap(long = true)
        session.scroll(0f, 12f)
        withTimeout(2_000) { while (rig.backend.calls.none { it.startsWith("scroll") }) delay(10) }
        assertEquals(
            listOf("text:hallo:set", "text:hallo:submit", "key:DPAD_CENTER", "tap:true", "scroll:0.0:12.0"),
            rig.backend.calls.toList(),
        )
        session.close()
    }

    @Test
    fun pointerIsThrottledWithoutLosingMovement() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        val start = System.nanoTime()
        repeat(500) {
            session.movePointer(1f, -1f)
            if (it % 10 == 0) delay(2)
        }
        val elapsedS = (System.nanoTime() - start) / 1e9
        withTimeout(3_000) { while (rig.backend.pointerMoves.sumOf { it.first.toDouble() } < 500.0) delay(10) }
        val moves = rig.backend.pointerMoves.toList()
        assertEquals(500.0, moves.sumOf { it.first.toDouble() }, 0.001)
        assertEquals(-500.0, moves.sumOf { it.second.toDouble() }, 0.001)
        val maxMessages = (elapsedS * 60).toInt() + 3
        assertTrue(moves.size <= maxMessages, "${moves.size} messages in ${elapsedS}s exceeds 60/s")
        session.close()
    }

    @Test
    fun eventsArePushedToPairedPhones() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        withTimeout(2_000) { rig.server.connected.first { it.isNotEmpty() } }
        val received = async { withTimeout(3_000) { session.events.first() } }
        delay(100)
        rig.backend.eventFlow.emit(TvEvent.InputFocusChanged(InputFocus(editable = true, text = "abc", hint = "Suche")))
        assertEquals(TvEvent.InputFocusChanged(InputFocus(true, "abc", "Suche")), received.await())
        val revision = async { withTimeout(3_000) { session.events.first { it is TvEvent.ConfigChanged } } }
        delay(100)
        rig.backend.eventFlow.emit(TvEvent.ConfigChanged(7))
        assertEquals(TvEvent.ConfigChanged(7), revision.await())
        session.close()
    }

    @Test
    fun unknownTypeKeepsConnection() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.close()
        val connection = ClientConnection.open(rawIdentity(connector), "127.0.0.1", rig.port, rig.tvIdentity.fingerprint, rig.clientOptions)
        val error = assertFailsWith<LinkException> { connection.request("future.feature", JsonObject(emptyMap())) }
        assertEquals(ErrorCode.unsupported, error.code)
        connection.request(MessageType.PING, ClientConnection.EMPTY)
        val malformed = assertFailsWith<LinkException> { connection.request(MessageType.INPUT_KEY, body(HelloBody(1, "x", "y"))) }
        assertEquals(ErrorCode.unsupported, malformed.code)
        assertEquals(MessageType.PING_OK, connection.request(MessageType.PING, ClientConnection.EMPTY).type)
        val echo = connection.request("test.echo", body(PackageBody("x")))
        assertEquals("test.echo.ok", echo.type)
        assertEquals("x", EnvelopeCodec.body<PackageBody>(echo).packageName)
        connection.close()
    }

    @Test
    fun sessionReportsDisconnectWhenServerStops() = runBlocking<Unit> {
        val rig = rig()
        val (_, session) = pairedSession(rig)
        rig.server.stop()
        withTimeout(3_000) { session.state.first { it is SessionState.Disconnected } }
        assertFailsWith<IOException> { session.getConfig() }
    }

    @Test
    fun pairedDevicesSurviveRestart() = runBlocking<Unit> {
        val rig = rig()
        val (connector, session) = pairedSession(rig)
        session.close()
        val reloaded = app.foyer.protocol.server.PairedDeviceStore(java.io.File(rig.dir, "paired.json"))
        assertEquals(listOf(connector.fingerprint), reloaded.devices.value.map { it.fingerprint })
    }

    /** Recreates the connector's identity for raw connections (connectors keep theirs private). */
    private fun rawIdentity(connector: FoyerTvConnector): DeviceIdentity {
        val field = FoyerTvConnector::class.java.getDeclaredField("identity").apply { isAccessible = true }
        return field.get(connector) as DeviceIdentity
    }

    private inline fun <reified T> body(value: T) = EnvelopeCodec.json.encodeToJsonElement(kotlinx.serialization.serializer<T>(), value)
}

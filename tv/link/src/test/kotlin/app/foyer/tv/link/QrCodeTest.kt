package app.foyer.tv.link

import app.foyer.protocol.PairingUri
import app.foyer.protocol.PairingUriCodec
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Test
import kotlin.test.assertEquals

class QrCodeTest {
    @Test
    fun pairingUriSurvivesQrRoundTrip() {
        val uri = PairingUriCodec.build(
            PairingUri("Wohnzimmer Shield", "192.168.1.20", 47555, "ILzE0IQ6kZOP6ezh3nWnV2ldHBBdSTcpltqreaJLQEw", "hogwyJdjbxXzQdqOZGWHPQ"),
        )
        val matrix = qrMatrix(uri)
        assertEquals(matrix.width, matrix.height)
        // Decode like a camera would: render with quiet zone, then detect and read.
        val quiet = 4
        val size = matrix.width + 2 * quiet
        val pixels = IntArray(size * size) { 0xFFFFFFFF.toInt() }
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) pixels[(y + quiet) * size + x + quiet] = 0xFF000000.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, pixels)))
        val text = QRCodeReader().decode(bitmap, mapOf(DecodeHintType.PURE_BARCODE to true)).text
        assertEquals(uri, text)
        assertEquals(PairingUri.parse(uri), PairingUriCodec.parse(text))
    }
}

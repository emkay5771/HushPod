package app.hushpod.ui.qr

import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.io.File
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class QrDecoderTest {
    /** The code the web player shows, as drawn by its own code (see web-player/test/qr.test.mjs). */
    private val shared = JSONObject(
        (File("../shared/qr-test-case.json").takeIf { it.exists() } ?: File("shared/qr-test-case.json")).readText(),
    )
    private val webText = shared.getString("text")
    private val webModules = shared.getJSONArray("modules").let { rows -> List(rows.length()) { rows.getString(it) } }

    private fun modules(text: String, vararg hints: Pair<EncodeHintType, Any>): List<String> {
        val matrix = Encoder.encode(text, ErrorCorrectionLevel.L, mapOf(*hints)).matrix
        return List(matrix.height) { y -> (0 until matrix.width).joinToString("") { x -> matrix.get(x, y).toString() } }
    }

    /** A noisy 1280x720 camera picture with rows padded to 1344 bytes, turned a little. */
    private fun picture(modules: List<String>, degrees: Double = 0.0, swapColors: Boolean = false, scale: Double = 8.0): ByteArray {
        val random = Random(1)
        val turn = Math.toRadians(degrees)
        val out = ByteArray(ROW * HEIGHT)
        for (y in 0 until HEIGHT) for (x in 0 until WIDTH) {
            val dx = (x - WIDTH / 2) / scale
            val dy = (y - HEIGHT / 2) / scale
            val column = Math.floor(dx * Math.cos(turn) + dy * Math.sin(turn) + modules.size / 2.0).toInt()
            val row = Math.floor(-dx * Math.sin(turn) + dy * Math.cos(turn) + modules.size / 2.0).toInt()
            val dark = modules.getOrNull(row)?.getOrNull(column) == '1'
            val level = (if (dark != swapColors) 60 else 190) + random.nextInt(-20, 21)
            out[y * ROW + x] = level.toByte()
        }
        return out
    }

    private fun read(picture: ByteArray) = QrDecoder.decode(picture, ROW, WIDTH, HEIGHT)

    @Test
    fun `reads the web player's own code, at any angle`() {
        for (degrees in listOf(0.0, 7.0, 90.0, 180.0, 263.0)) {
            assertEquals("turned $degrees degrees", webText, read(picture(webModules, degrees)))
        }
    }

    @Test
    fun `the web player draws its code exactly as the standard says`() {
        assertEquals(modules(webText, EncodeHintType.QR_MASK_PATTERN to 0), webModules)
    }

    @Test
    fun `reads a computer's pairing code from a dark terminal`() {
        val text = "hushpod://pair?url=http%3A%2F%2F192.168.1.50%3A8765&token=abcdefghijklmnopqrstuvwxyz012345"
        assertEquals(text, read(picture(modules(text), degrees = 4.0, swapColors = true)))
    }

    @Test
    fun `finds nothing in a picture without a code`() {
        assertNull(read(picture(emptyList())))
    }

    @Test
    fun `this build has no Google scanner`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("com.google.mlkit.vision.codescanner.GmsBarcodeScanning")
        }
        assertThrows(ClassNotFoundException::class.java) { Class.forName("com.google.android.gms.tasks.Task") }
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        const val ROW = 1344
    }
}

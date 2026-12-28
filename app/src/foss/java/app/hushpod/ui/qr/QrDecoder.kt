package app.hushpod.ui.qr

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Finds a QR code in one camera picture. */
internal object QrDecoder {
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    /**
     * @param brightness one byte per pixel, [rowStride] bytes per row
     * @return the code's text, or null when there's no readable code
     */
    fun decode(brightness: ByteArray, rowStride: Int, width: Int, height: Int): String? {
        val picture = PlanarYUVLuminanceSource(brightness, rowStride, height, 0, 0, width, height, false)
        // A computer terminal with a dark background shows the code with its colors swapped.
        return read(picture) ?: read(picture.invert())
    }

    private fun read(picture: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(picture)), hints).text
    } catch (_: ReaderException) {
        null
    }
}

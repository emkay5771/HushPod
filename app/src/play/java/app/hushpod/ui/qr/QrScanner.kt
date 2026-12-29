package app.hushpod.ui.qr

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Opens Google's QR scanner, which needs no camera permission. Call the returned function to scan. */
@Composable
fun rememberQrScanner(onResult: (QrScanResult) -> Unit): () -> Unit {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    return remember(context) {
        {
            try {
                val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                GmsBarcodeScanning.getClient(context, options).startScan()
                    .addOnSuccessListener { currentOnResult(QrScanResult.Found(it.rawValue.orEmpty())) }
                    .addOnCanceledListener { currentOnResult(QrScanResult.Cancelled) }
                    .addOnFailureListener { currentOnResult(QrScanResult.Unavailable(it.message)) }
            } catch (t: Throwable) {
                currentOnResult(QrScanResult.Unavailable(t.message))
            }
        }
    }
}

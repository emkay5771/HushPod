package app.hushpod.ui.qr

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** Opens HushPod's own QR scanner, which works without Google services. Call the returned function to scan. */
@Composable
fun rememberQrScanner(onResult: (QrScanResult) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ScanQrCode, onResult)
    return remember(launcher) { { launcher.launch(Unit) } }
}

private object ScanQrCode : ActivityResultContract<Unit, QrScanResult>() {
    override fun createIntent(context: Context, input: Unit) = Intent(context, QrScannerActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): QrScanResult {
        val text = intent?.getStringExtra(QrScannerActivity.EXTRA_TEXT)
        return when {
            resultCode == Activity.RESULT_OK && text != null -> QrScanResult.Found(text)
            resultCode == QrScannerActivity.RESULT_UNAVAILABLE ->
                QrScanResult.Unavailable(intent?.getStringExtra(QrScannerActivity.EXTRA_REASON))
            else -> QrScanResult.Cancelled
        }
    }
}

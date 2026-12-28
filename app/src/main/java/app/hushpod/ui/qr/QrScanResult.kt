package app.hushpod.ui.qr

/**
 * What came back from `rememberQrScanner`. Each build has its own scanner: Google's in the Play
 * build, and an open-source one (CameraX and ZXing) in the FOSS build.
 */
sealed interface QrScanResult {
    data class Found(val text: String) : QrScanResult
    data object Cancelled : QrScanResult

    /** This phone can't scan. The person has to enter the details another way. */
    data class Unavailable(val reason: String?) : QrScanResult
}

package app.hushpod.ui.qr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.hushpod.R
import java.util.concurrent.Executors

/**
 * Full-screen QR scanner for the FOSS build. Pictures are read in memory, on this phone, and are never
 * saved or sent.
 */
class QrScannerActivity : ComponentActivity() {
    private val decodeExecutor = Executors.newSingleThreadExecutor()
    private var cameraAllowed by mutableStateOf(false)
    private var cameraRefused by mutableStateOf(false)
    private var finished = false
    private lateinit var camera: LifecycleCameraController

    private val askForCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        cameraRefused = !allowed
        if (allowed) startCamera()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            finishUnavailable("no camera")
            return
        }
        camera = LifecycleCameraController(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Screen() } }
        when {
            hasCameraPermission() -> startCamera()
            savedInstanceState == null -> askForCamera.launch(Manifest.permission.CAMERA)
            else -> cameraRefused = true
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from Android's settings, where the camera may have been allowed.
        if (::camera.isInitialized && hasCameraPermission()) startCamera()
    }

    override fun onDestroy() {
        if (::camera.isInitialized) camera.clearImageAnalysisAnalyzer()
        decodeExecutor.shutdown()
        super.onDestroy()
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startCamera() {
        if (cameraAllowed) return
        cameraAllowed = true
        cameraRefused = false
        camera.initializationFuture.addListener({
            try {
                camera.initializationFuture.get()
                if (finished || isDestroyed) return@addListener
                camera.cameraSelector =
                    if (camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                    else CameraSelector.DEFAULT_FRONT_CAMERA
                camera.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                // Sharp enough for a small code across a desk, and still quick to read.
                camera.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                    )
                    .build()
                camera.setImageAnalysisAnalyzer(decodeExecutor) { picture -> picture.use(::lookForCode) }
                camera.bindToLifecycle(this)
            } catch (e: Exception) {
                Log.w(TAG, "The camera couldn't start", e)
                finishUnavailable(e.message)
            }
        }, mainExecutor)
    }

    private fun lookForCode(picture: ImageProxy) {
        val plane = picture.planes[0]
        // The last row can be shorter than the others, so the array is sized for whole rows.
        val brightness = ByteArray(plane.rowStride * picture.height)
        plane.buffer.apply { rewind() }.let { it.get(brightness, 0, minOf(it.remaining(), brightness.size)) }
        val text = QrDecoder.decode(brightness, plane.rowStride, picture.width, picture.height) ?: return
        runOnUiThread { finishWith(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text)) }
    }

    private fun finishUnavailable(reason: String?) =
        finishWith(RESULT_UNAVAILABLE, Intent().putExtra(EXTRA_REASON, reason))

    private fun finishWith(resultCode: Int, data: Intent) {
        if (finished) return
        finished = true
        setResult(resultCode, data)
        finish()
    }

    /** Android stops showing its question after two refusals. Then only its settings screen can allow it. */
    private fun askAgain() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            askForCamera.launch(Manifest.permission.CAMERA)
        } else {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    @Composable
    private fun Screen() {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (cameraAllowed) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { PreviewView(it).apply { controller = camera } },
                )
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                FilledTonalIconButton(onClick = ::finish, modifier = Modifier.align(Alignment.TopStart)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.qr_scan_close))
                }
                if (cameraRefused) {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(stringResource(R.string.qr_camera_refused), color = Color.White, textAlign = TextAlign.Center)
                        Button(onClick = ::askAgain) { Text(stringResource(R.string.qr_camera_allow)) }
                    }
                } else if (cameraAllowed) {
                    Text(
                        stringResource(R.string.qr_scan_hint),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_REASON = "reason"
        const val RESULT_UNAVAILABLE = RESULT_FIRST_USER
        private const val TAG = "QrScanner"
    }
}

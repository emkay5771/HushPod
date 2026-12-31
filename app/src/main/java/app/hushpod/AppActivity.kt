package app.hushpod

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.navigation3.runtime.NavKey
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.hushpod.api.sync.websync.WebSyncManager
import app.hushpod.background.PlaybackService
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.manager.DatabaseManager
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.ui.LocalOobeCompleted
import app.hushpod.ui.LocalStartupDestination
import app.hushpod.ui.extractDeepLink
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.navigation.parseStartupDestination
import app.hushpod.ui.theme.AppIconManager
import app.hushpod.ui.vm.MediaPlayerViewModel
import app.hushpod.ui.websync.PendingBrowserLink
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import java.net.URI

private data class PendingWorkerPairing(
    val url: String,
    val token: String
)

class AppActivity : ComponentActivity() {

    private val db by lazy {
        DatabaseManager.build(this)
    }

    private val settingsRepository by lazy { SettingsRepository(this) }
    private val mediaPlayerViewModel: MediaPlayerViewModel by viewModels()

    var mediaController: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null

    private var pendingPairing by mutableStateOf<PendingWorkerPairing?>(null)
    private var pairingErrorMessage by mutableStateOf<String?>(null)
    private var pendingOpmlUri by mutableStateOf<Uri?>(null)
    private var pendingStationImport by mutableStateOf<HushStationSharePayload?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    /** S3: the startup destination, read off the main thread before the first frame. */
    private var startupDestination by mutableStateOf<NavKey?>(null)
    private var oobeCompleted by mutableStateOf<Boolean?>(null)

    /** S3: true once the first frames with the real settings have been composed. */
    @Volatile
    private var uiReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // S3: keep the system splash screen up until settings are loaded, instead of blocking
        // composition with runBlocking (and briefly drawing the default theme and tab).
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition { !uiReady }

        lifecycleScope.launch {
            val loaded = withTimeoutOrNull(STARTUP_SETTINGS_TIMEOUT_MS) {
                // Existing users updating to this version keep their settings and skip the wizard.
                val updated = isUpdatedInstall()
                val used = hasExistingUse()
                settingsRepository.hushCast.markOobeDoneForUpdatedInstallOnce(updated && used)
                settingsRepository.appearance.migrateLookOnce(isExistingUser = updated || used) {
                    AppIconManager.currentIcon(this@AppActivity).themeSeedColorHex
                }
                settingsRepository.scanner.migrateCustomBottomBarOnce()
                val dest = settingsRepository.appearance.startupDestination.first()
                val scannerOn = settingsRepository.scanner.scannerEnabled.first()
                val done = settingsRepository.hushCast.oobeCompleted.first()
                Triple(dest, scannerOn, done)
            }
            startupDestination = parseStartupDestination(
                raw = loaded?.first,
                scannerEnabled = loaded?.second ?: true
            )
            oobeCompleted = loaded?.third ?: true
        }
        lifecycleScope.launch {
            // Never keep the splash forever, whatever happens to the settings read.
            delay(SPLASH_MAX_MS)
            uiReady = true
        }

        if (savedInstanceState == null) {
            handleBrowserLinkIntent(intent)
            handleWorkerPairingIntent(intent)
            handleShareOrImportIntent(intent)
        }

        val deepLink = intent.extractDeepLink()
        if (savedInstanceState == null && deepLink?.showCloudHours == true) app.hushpod.billing.CloudHours.open.value = true

        enableEdgeToEdge()
        setContent {
            // Create Favorites system list if it doesn't exist
            LaunchedEffect(Unit) {
                db.lists().createFavorites()
            }

            val startKey = startupDestination ?: return@setContent
            val isOobeCompleted = oobeCompleted ?: return@setContent
            LaunchedEffect(Unit) {
                // Let the theme and grid settings (already cached by DataStore) reach the
                // composition before the splash goes away.
                withFrameNanos { }
                withFrameNanos { }
                uiReady = true
                if (isOobeCompleted) {
                    requestNotificationPermissionIfNeeded()
                }
            }

            CompositionLocalProvider(
                LocalDatabase provides db,
                LocalSettingsRepository provides settingsRepository,
                LocalStartupDestination provides startKey,
                LocalOobeCompleted provides isOobeCompleted
            ) {
                PodiumApp(
                    deepLink = deepLink,
                    pendingOpmlUri = pendingOpmlUri,
                    onConsumePendingOpmlUri = { pendingOpmlUri = null },
                    pendingStationImport = pendingStationImport,
                    onConsumePendingStationImport = { pendingStationImport = null }
                )

                if (HushCastCloudFeature.enabled && isOobeCompleted) {
                    app.hushpod.ui.websync.RecoveryKeyReminder()
                }

                pendingPairing?.let { pairing ->
                    AlertDialog(
                        onDismissRequest = { pendingPairing = null },
                        title = { Text(stringResource(R.string.computer_link_title)) },
                        text = {
                            Text(stringResource(R.string.computer_link_message, pairing.url))
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    // Address and token first, then the mode: pairing always means
                                    // the computer named in this dialog, never HushPod Cloud.
                                    app.hushpod.automute.engine.HushCastPrefs.setDesktopWorkerUrl(this@AppActivity, pairing.url)
                                    if (pairing.token.isNotBlank()) {
                                        app.hushpod.automute.engine.HushCastPrefs.setDesktopWorkerToken(this@AppActivity, pairing.token)
                                    }
                                    app.hushpod.automute.engine.HushCastPrefs.setWorkerMode(
                                        this@AppActivity,
                                        app.hushpod.automute.engine.WorkerMode.SELF_HOSTED
                                    )
                                    pendingPairing = null
                                }
                            ) {
                                Text(stringResource(R.string.computer_link_confirm))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingPairing = null }) {
                                Text(stringResource(android.R.string.cancel))
                            }
                        }
                    )
                }

                pairingErrorMessage?.let { msg ->
                    AlertDialog(
                        onDismissRequest = { pairingErrorMessage = null },
                        title = { Text(stringResource(R.string.computer_link_error_title)) },
                        text = { Text(msg) },
                        confirmButton = {
                            TextButton(onClick = { pairingErrorMessage = null }) {
                                Text(stringResource(android.R.string.ok))
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val sessionToken = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, sessionToken)
            .setListener(mediaPlayerViewModel.controllerListener)
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }.getOrNull()?.let { controller ->
                    mediaController = controller
                    mediaPlayerViewModel.registerMediaController(controller)
                    mediaPlayerViewModel.restoreQueueIfNeeded(applicationContext)
                }
            },
            MoreExecutors.directExecutor()
        )
    }

    override fun onStop() {
        mediaPlayerViewModel.unregisterMediaController()
        controllerFuture?.let {
            MediaController.releaseFuture(it)
            controllerFuture = null
        }
        mediaController = null
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleBrowserLinkIntent(intent)
        handleWorkerPairingIntent(intent)
        handleShareOrImportIntent(intent)
    }

    /** Opens the listening screen with the code a browser showed. The person still has to tap Link there. */
    private fun handleBrowserLinkIntent(intent: Intent?) {
        val link = intent?.dataString?.trim() ?: return
        if (!WebSyncManager.isBrowserLink(link)) return
        intent.data = null
        if (!HushCastCloudFeature.enabled) return
        val code = WebSyncManager.parseQrPayload(link)
        if (code != null) {
            PendingBrowserLink.code = code
        } else {
            android.widget.Toast.makeText(this, R.string.web_sync_error_code, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun handleShareOrImportIntent(intent: Intent?) {
        if (intent == null) return

        // 1. Direct station deep link: https://hushpod.app/s#<payload> or hushpod://station#<payload>
        val dataStr = intent.dataString?.trim().orEmpty()
        if (intent.action == Intent.ACTION_VIEW && StationPortabilityManager.isStationShareUri(dataStr) &&
            (dataStr.startsWith("http://", ignoreCase = true) ||
                dataStr.startsWith("https://", ignoreCase = true) ||
                dataStr.startsWith("hushpod://", ignoreCase = true))
        ) {
            intent.data = null
            lifecycleScope.launch {
                val decoded = withContext(kotlinx.coroutines.Dispatchers.Default) {
                    StationPortabilityManager.decodePayload(dataStr)
                }
                if (decoded != null) {
                    pendingStationImport = decoded
                } else {
                    android.widget.Toast.makeText(
                        this@AppActivity,
                        getString(R.string.station_link_error),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
            return
        }

        // 2. Shared text containing a station link
        if (intent.action == Intent.ACTION_SEND) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.contains("hushpod.app/s#", ignoreCase = true) ||
                sharedText.contains("hushpod://station#", ignoreCase = true)
            ) {
                val urlToken = sharedText.split(Regex("\\s+")).firstOrNull {
                    it.contains("hushpod.app/s#", ignoreCase = true) ||
                        it.contains("hushpod://station#", ignoreCase = true)
                } ?: sharedText
                intent.removeExtra(Intent.EXTRA_TEXT)
                lifecycleScope.launch {
                    val decoded = withContext(kotlinx.coroutines.Dispatchers.Default) {
                        StationPortabilityManager.decodePayload(urlToken)
                    }
                    if (decoded != null) {
                        pendingStationImport = decoded
                    } else {
                        android.widget.Toast.makeText(
                            this@AppActivity,
                            getString(R.string.station_link_error),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                }
                return
            }
        }

        // 3. File/stream URI (.hushstation.json vs OPML)
        val uri = extractOpmlImportUri(intent) ?: return
        intent.data = null
        intent.removeExtra(Intent.EXTRA_STREAM)
        intent.clipData = null

        lifecycleScope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                tryParseStationFileUri(uri)
            }
            when (fileResult) {
                is StationFileParseResult.Success -> pendingStationImport = fileResult.payload
                is StationFileParseResult.CorruptJson -> {
                    android.widget.Toast.makeText(
                        this@AppActivity,
                        getString(R.string.station_file_error),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                StationFileParseResult.NotStationFile -> pendingOpmlUri = uri
            }
        }
    }

    private sealed interface StationFileParseResult {
        data class Success(val payload: HushStationSharePayload) : StationFileParseResult
        data object CorruptJson : StationFileParseResult
        data object NotStationFile : StationFileParseResult
    }

    private fun tryParseStationFileUri(uri: Uri): StationFileParseResult {
        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull().orEmpty()
        val pathHint = (displayName + " " + uri.lastPathSegment.orEmpty()).lowercase()
        val looksJsonByName = pathHint.contains(".hushstation") || pathHint.endsWith(".json")

        val maxBytes = 512 * 1024
        var exceededLimit = false
        val headText = runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(maxBytes + 1)
                var total = 0
                while (total < buffer.size) {
                    val read = stream.read(buffer, total, buffer.size - total)
                    if (read <= 0) break
                    total += read
                }
                if (total > maxBytes) {
                    exceededLimit = true
                    null
                } else {
                    String(buffer, 0, total, Charsets.UTF_8)
                }
            }
        }.getOrNull()?.trim().orEmpty()

        if (exceededLimit && looksJsonByName) {
            return StationFileParseResult.CorruptJson
        }
        if (headText.startsWith("{") || (looksJsonByName && headText.isNotEmpty() && !headText.startsWith("<"))) {
            val decoded = StationPortabilityManager.decodePayload(headText)
            return if (decoded != null) {
                StationFileParseResult.Success(decoded)
            } else {
                StationFileParseResult.CorruptJson
            }
        }
        return if (looksJsonByName) StationFileParseResult.CorruptJson else StationFileParseResult.NotStationFile
    }

    private fun handleWorkerPairingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if ((data.scheme != "hushpod" && data.scheme != "hushcast") || data.host != "pair") return
        val rawUrl = data.getQueryParameter("url")?.trim()?.trimEnd('/') ?: return
        if (rawUrl.isBlank()) return
        val token = data.getQueryParameter("token")?.trim().orEmpty()

        // Clear data so configuration changes won't re-trigger pairing
        intent.data = null

        val parsed = runCatching { URI(rawUrl) }.getOrNull()
        val scheme = parsed?.scheme?.lowercase()
        val host = parsed?.host?.trim().orEmpty()
        if (parsed == null || host.isBlank() || (scheme != "https" && scheme != "http")) {
            pairingErrorMessage = getString(R.string.computer_link_error)
            return
        }

        if (scheme == "http" && !isPrivateLanOrLocalHost(host)) {
            pairingErrorMessage = getString(R.string.computer_link_error)
            return
        }

        pendingPairing = PendingWorkerPairing(
            url = rawUrl,
            token = token
        )
    }

    /**
     * True when this app was updated rather than freshly installed.  If the package manager
     * can't tell, assume an update: skipping the wizard is harmless, resetting a user's
     * settings is not.
     */
    private fun isUpdatedInstall(): Boolean = runCatching {
        val info = packageManager.getPackageInfo(packageName, 0)
        info.firstInstallTime != info.lastUpdateTime
    }.getOrDefault(true)

    /**
     * Signs the app was really used before this update: subscriptions, a paired computer or
     * changed word filters.  An app that was updated but never used (installed and left
     * unopened, or its data cleared) still gets the wizard.  Settings written at startup by
     * migrations don't count.
     */
    private suspend fun hasExistingUse(): Boolean = withContext(Dispatchers.IO) {
        runCatching { db.podcasts().get(limit = 1, offset = 0).isNotEmpty() }.getOrDefault(false) ||
            app.hushpod.automute.engine.HushCastPrefs.getSelfHostedWorkerUrl(this@AppActivity).isNotBlank() ||
            app.hushpod.automute.engine.HushCastPrefs.getFilterSettings(this@AppActivity) !=
            app.hushpod.automute.matcher.FilterSettings()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            return
        }
        val prefs = getSharedPreferences("hushcast_startup", MODE_PRIVATE)
        if (prefs.getBoolean("requested_post_notifications", false)) return
        prefs.edit().putBoolean("requested_post_notifications", true).apply()
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun isPrivateLanOrLocalHost(host: String): Boolean {
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".local") || lower.endsWith(".lan") || lower.endsWith(".internal")) {
            return true
        }
        return runCatching {
            val addr = InetAddress.getByName(host)
            addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
        }.getOrDefault(false)
    }

    private companion object {
        const val STARTUP_SETTINGS_TIMEOUT_MS = 1_500L
        const val SPLASH_MAX_MS = 2_500L
    }
}

internal fun extractOpmlImportUri(intent: Intent?): Uri? {
    if (intent == null) return null
    return when (intent.action) {
        Intent.ACTION_SEND -> {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }
        Intent.ACTION_VIEW -> {
            val data = intent.data ?: return null
            if (data.scheme == "content" || data.scheme == "file") data else null
        }
        else -> null
    }
}

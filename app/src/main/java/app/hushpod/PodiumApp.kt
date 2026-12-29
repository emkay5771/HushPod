package app.hushpod

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.ui.DeepLink
import app.hushpod.ui.Main
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.theme.AppLook
import app.hushpod.ui.theme.PodiumTheme

@Composable
fun PodiumApp(
    deepLink: DeepLink?,
    pendingOpmlUri: android.net.Uri? = null,
    onConsumePendingOpmlUri: () -> Unit = {},
    pendingStationImport: HushStationSharePayload? = null,
    onConsumePendingStationImport: () -> Unit = {}
) {
    val view = LocalView.current
    val settingsRepository = LocalSettingsRepository.current
    val themeMode by settingsRepository.appearance.themeMode.collectAsStateWithLifecycle(AppThemeMode.AUTO)
    val look by settingsRepository.appearance.look.collectAsStateWithLifecycle(AppLook())
    val contrast by settingsRepository.appearance.contrast.collectAsStateWithLifecycle(AppContrast.STANDARD)

    val darkTheme = when (themeMode) {
        AppThemeMode.AUTO -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    PodiumTheme(
        darkTheme = darkTheme,
        look = look,
        contrast = contrast
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Main(
                deepLink = deepLink,
                pendingOpmlUri = pendingOpmlUri,
                onConsumePendingOpmlUri = onConsumePendingOpmlUri,
                pendingStationImport = pendingStationImport,
                onConsumePendingStationImport = onConsumePendingStationImport
            )
        }
    }
}
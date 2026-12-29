package app.hushpod.ui.component.common

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import app.hushpod.AppDarkThemeStyle
import app.hushpod.AppLightThemeStyle
import app.hushpod.ui.theme.LocalDarkTheme
import app.hushpod.ui.theme.LocalDarkThemeStyle
import app.hushpod.ui.theme.LocalLightThemeStyle
import app.hushpod.ui.theme.applyBackground
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.rememberDynamicColorScheme

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SwitchableDynamicMaterialExpressiveTheme(
    enable: Boolean,
    seedColor: Color,
    content: @Composable () -> Unit
) {
    val isDark = LocalDarkTheme.current
    val darkStyle = LocalDarkThemeStyle.current
    val lightStyle = LocalLightThemeStyle.current
    when(enable) {
        true -> {
            val ownBackground =
                if (isDark) darkStyle != AppDarkThemeStyle.DEFAULT else lightStyle != AppLightThemeStyle.DEFAULT
            if (ownBackground) {
                val scheme = rememberDynamicColorScheme(
                    seedColor = seedColor,
                    isDark = isDark
                ).applyBackground(isDark, lightStyle, darkStyle)
                MaterialExpressiveTheme(
                    colorScheme = scheme,
                    content = content
                )
            } else {
                DynamicMaterialExpressiveTheme(
                    seedColor = seedColor,
                    isDark = isDark,
                    content = content
                )
            }
        }

        false -> content()
    }
}
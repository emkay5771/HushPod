package app.hushpod.ui.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Shape

/**
 * The menus' container shape: M3 Expressive's rounded menu, not the classic 4 dp corners that
 * DropdownMenu still defaults to.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
val expressiveMenuShape: Shape
    @Composable get() = MenuDefaults.standaloneGroupShape

@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package app.hushpod.ui.scanner

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf
import app.hushpod.api.db.model.StationWithDetails

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNowPlayingVisible = compositionLocalOf { false }
val LocalPlayerAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalActiveScannerStation = compositionLocalOf<StationWithDetails?> { null }
val LocalRootSnackbarHostState = compositionLocalOf<SnackbarHostState?> { null }
val LocalRequestTurnOffScanner = compositionLocalOf<(() -> Unit)?> { null }
val LocalOpenNowPlaying = compositionLocalOf<(() -> Unit)?> { null }

val M3E_EMPHASIZED_DECELERATE = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

fun scannerSharedBoundsTransform(motionEnabled: Boolean): BoundsTransform = BoundsTransform { _, _ ->
    if (motionEnabled) tween(durationMillis = 320, easing = M3E_EMPHASIZED_DECELERATE)
    else snap()
}

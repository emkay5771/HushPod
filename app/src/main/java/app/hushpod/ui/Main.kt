package app.hushpod.ui

import app.hushpod.ui.websync.PlusAnnouncements
import app.hushpod.ui.websync.PendingBrowserLink
import app.hushpod.ui.route.settings.pane.SettingsListenKey
import app.hushpod.billing.HushCastCloudFeature
import android.annotation.SuppressLint
import android.os.Parcelable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDragHandle
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.PaneExpansionAnchor
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldPaneScope
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldRole
import androidx.compose.material3.adaptive.layout.rememberPaneExpansionState
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.ThreePaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldValue
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.compose.ui.res.stringResource
import app.hushpod.R
import app.hushpod.api.db.model.StationWithDetails
import app.hushpod.scanner.HushStationSharePayload
import app.hushpod.ui.component.common.SwitchableDynamicMaterialExpressiveTheme
import app.hushpod.ui.component.common.swipeable.SwipeQueuePromptDialogHost
import app.hushpod.ui.component.media.FloatingMediaPlayer
import app.hushpod.ui.component.media.LocalFloatingMediaPlayerHeight
import app.hushpod.ui.component.media.LocalFloatingMediaPlayerShown
import app.hushpod.ui.dialog.bottomsheet.media.MediaPlayerBottomSheet
import app.hushpod.ui.dialog.bottomsheet.media.MediaPlayerQueueBottomSheet
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.navigation.Home
import app.hushpod.ui.navigation.NavBarScaffold
import app.hushpod.ui.navigation.Navigation
import app.hushpod.ui.navigation.Oobe
import app.hushpod.ui.navigation.PodiumNavKey
import app.hushpod.ui.navigation.Scanner
import app.hushpod.ui.navigation.Settings
import app.hushpod.ui.navigation.isBottomBar
import app.hushpod.ui.route.settings.SettingsPane
import app.hushpod.ui.route.settings.SettingsPaneKey
import app.hushpod.ui.route.settings.pane.SettingsLayoutKey
import app.hushpod.ui.scanner.StationEditorSheet
import app.hushpod.ui.scanner.StationImportSheet
import app.hushpod.ui.scanner.StationShareSheet
import app.hushpod.ui.scanner.UnifiedLineupSheet
import app.hushpod.ui.view.model.PodcastDetailView
import app.hushpod.ui.view.model.PodcastEpisodeDetailView
import app.hushpod.ui.vm.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import kotlinx.serialization.Serializable

/**
 * S3: the startup destination, loaded by [app.hushpod.AppActivity] before the first
 * frame (while the splash screen is up).  Null when nobody provided it; [Main] then uses Home.
 */
val LocalStartupDestination = androidx.compose.runtime.staticCompositionLocalOf<NavKey?> { null }
val LocalOobeCompleted = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

@Serializable
sealed class DetailPaneKey : Parcelable {
    @Serializable
    @Parcelize
    data class PodcastKey(
        val origin: String
    ) : DetailPaneKey()

    @Serializable
    @Parcelize
    data class PodcastEpisodeKey(
        val episodeOrigin: String,
        val episodeId: String
    ) : DetailPaneKey()

    @Serializable
    @Parcelize
    data class EpisodeKey(
        val episodeOrigin: String,
        val episodeId: String
    ) : DetailPaneKey()

    @Serializable
    @Parcelize
    data class SettingsKey(
        val pane: SettingsPaneKey
    ) : DetailPaneKey()
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun enterSpec(): androidx.compose.animation.EnterTransition {
    val spatial = androidx.compose.material3.MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effects = androidx.compose.material3.MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    return androidx.compose.animation.slideInHorizontally(animationSpec = spatial) { it / 12 } +
        fadeIn(animationSpec = effects)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun listEnterSpec(): androidx.compose.animation.EnterTransition {
    val spatial = androidx.compose.material3.MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    return androidx.compose.animation.slideInHorizontally(animationSpec = spatial) { -it / 16 }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun exitSpec(): androidx.compose.animation.ExitTransition {
    val effects = androidx.compose.material3.MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    return fadeOut(targetAlpha = 0.94f, animationSpec = effects)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun detailExitSpec(): androidx.compose.animation.ExitTransition {
    val spatial = androidx.compose.material3.MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val effects = androidx.compose.material3.MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    return androidx.compose.animation.slideOutHorizontally(animationSpec = spatial) { it / 10 } +
        fadeOut(targetAlpha = 0.0f, animationSpec = effects)
}


@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@OptIn(
    ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class
)
@Composable
fun Main(
    deepLink: DeepLink?,
    pendingOpmlUri: android.net.Uri? = null,
    onConsumePendingOpmlUri: () -> Unit = {},
    pendingStationImport: HushStationSharePayload? = null,
    onConsumePendingStationImport: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()

    val db = LocalDatabase.current
    val vm = viewModel(key = "MAIN") {
        MainViewModel(
            db = db,
            defaultShowMediaPlayerBottomSheet = false
        )
    }
    val playerVm = viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val context = androidx.compose.ui.platform.LocalContext.current
    // Snackbar text read in coroutines; LocalResources follows a language change (LocalContext doesn't).
    val resources = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(playerVm.openPlayerSheetNonce) {
        if (playerVm.openPlayerSheetNonce > 0L) {
            vm.showMediaPlayerBottomSheet.value = true
            playerVm.openPlayerSheetNonce = 0L
        }
    }

    val settingsRepository = LocalSettingsRepository.current
    val scannerEnabled by settingsRepository.scanner.scannerEnabled.collectAsState(initial = true)
    // Instant Scanner tab: build its channels in the background shortly after launch (once per process), so the
    // first visit draws the dial and On Air card on its first frame instead of popping them in after a second.
    LaunchedEffect(scannerEnabled) {
        if (scannerEnabled) {
            kotlinx.coroutines.delay(1_200L)
            app.hushpod.ui.scanner.ScannerTabCache.prewarm(context, db, settingsRepository)
        }
    }
    val fiveTabHintPending by settingsRepository.scanner.fiveTabHintPending.collectAsState(initial = false)
    val bottomBarRaw = settingsRepository.appearance.bottomBarItemsRaw
        .collectAsState(if (scannerEnabled) "HOME,SCANNER,DISCOVER,LIBRARY" else "HOME,DISCOVER,LIBRARY")
    val enabledBottomBarNavKeys = remember(bottomBarRaw.value, scannerEnabled) {
        app.hushpod.ui.navigation.NavBarItems.parseList(bottomBarRaw.value)
            .filter { scannerEnabled || it != app.hushpod.ui.navigation.NavBarItems.SCANNER }
            .map { it.navKey }
            .toSet()
    }

    // S3: the startup destination is read before the first frame (AppActivity holds the splash
    // screen until it's known) and handed down here, so composition never blocks on DataStore.
    val preloadedStartKey = LocalStartupDestination.current ?: Home
    val oobeCompleted = LocalOobeCompleted.current ?: true
    val initialRoute = remember(deepLink, oobeCompleted) {
        if (!oobeCompleted) Oobe else (deepLink?.route ?: preloadedStartKey)
    }
    // B6: where Back from another root goes.  Follows the setting if it changes while running.
    val startKey by remember(settingsRepository) {
        combine(
            settingsRepository.appearance.startupDestination,
            settingsRepository.scanner.scannerEnabled
        ) { dest, scannerOn ->
            app.hushpod.ui.navigation.parseStartupDestination(dest, scannerOn)
        }
    }.collectAsState(preloadedStartKey)

    val backStack = rememberNavBackStack(initialRoute)

    val listDetailNavigator = rememberListDetailPaneScaffoldNavigator<DetailPaneKey>()

    val navigationScaffoldState = rememberNavigationSuiteScaffoldState()
    val navigationScaffoldLayoutType = app.hushpod.ui.navigation.appNavigationSuiteType()

    var activeStationImport by remember { mutableStateOf<HushStationSharePayload?>(null) }
    var editingStationFromLineup by remember { mutableStateOf<StationWithDetails?>(null) }
    var sharingStationFromEditor by remember { mutableStateOf<StationWithDetails?>(null) }
    var showTurnOffScannerConfirm by remember { mutableStateOf(false) }
    val rootSnackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        // Only while the app is on screen: later, it would be about something long gone.
        lifecycleOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            app.hushpod.api.sync.websync.WebSyncPlayer.pickedUp.collect {
                rootSnackbarHostState.showSnackbar(resources.getString(R.string.web_sync_picked_up))
            }
        }
    }

    LaunchedEffect(lifecycleOwner) {
        app.hushpod.ui.helper.AppMessages.messages.collectLatest { rootSnackbarHostState.showSnackbar(it) }
    }

    val allActiveStations by remember(db, scannerEnabled) {
        if (scannerEnabled) db.stations().observeActiveStations()
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsState(initial = emptyList())
    val activeSourceRaw by app.hushpod.background.PlaybackStatePrefs.activeSourceFlow.collectAsState()
    val activeScannerStation = remember(scannerEnabled, activeSourceRaw, allActiveStations) {
        if (!scannerEnabled) null
        else when (val parsed = app.hushpod.background.PlaybackStatePrefs.parseSource(activeSourceRaw)) {
            is app.hushpod.background.ActivePlaybackSource.Station ->
                allActiveStations.firstOrNull { it.station.id == parsed.stationId }
            else -> null
        }
    }
    val tuneMotionEnabled by settingsRepository.scanner.tuneMotionEnabled.collectAsState(initial = true)
    val scannerMotionEnabled = app.hushpod.ui.scanner.rememberScannerMotionEnabled(tuneMotionEnabled)

    fun listDetailBack() {
        scope.launch {
            if(!listDetailNavigator.canNavigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)) return@launch
            listDetailNavigator.navigateBack(
                BackNavigationBehavior.PopUntilScaffoldValueChange
            )
        }
    }

    LaunchedEffect(Unit) {
        if(deepLink?.detailPaneKey != null)
            listDetailNavigator.navigateTo(ThreePaneScaffoldRole.Primary, deepLink.detailPaneKey)

        if(deepLink?.showMediaPlayerBottomSheet == true) {
            delay(500)
            vm.showMediaPlayerBottomSheet.value = true
        }
    }

    LaunchedEffect(pendingOpmlUri) {
        val uri = pendingOpmlUri ?: return@LaunchedEffect
        onConsumePendingOpmlUri()
        val key = app.hushpod.ui.navigation.OpmlImporting(initialUri = uri.toString())
        if (backStack.lastOrNull() is app.hushpod.ui.navigation.OpmlImporting) {
            backStack[backStack.lastIndex] = key
        } else {
            backStack.add(key)
        }
    }

    LaunchedEffect(scannerEnabled) {
        if (!scannerEnabled && backStack.any { it is Scanner }) {
            backStack.removeAll { it is Scanner }
            if (backStack.isEmpty()) {
                backStack.add(Home)
            }
        }
    }

    LaunchedEffect(pendingStationImport) {
        val payload = pendingStationImport ?: return@LaunchedEffect
        onConsumePendingStationImport()
        activeStationImport = payload
    }

    LaunchedEffect(
        backStack.last(),
        enabledBottomBarNavKeys,
        listDetailNavigator.scaffoldValue.primary,
        navigationScaffoldLayoutType
    ) {
        val entry = backStack.last()
        if (entry is Oobe) {
            vm.hideFloatingMediaPlayer.value = true
            if (navigationScaffoldState.currentValue != NavigationSuiteScaffoldValue.Hidden) {
                navigationScaffoldState.hide()
            }
            return@LaunchedEffect
        }
        if (!navigationScaffoldLayoutType.isBottomBar()) {
            vm.hideFloatingMediaPlayer.value = (entry as? PodiumNavKey)?.showMediaPlayer == false
            if (navigationScaffoldState.currentValue != NavigationSuiteScaffoldValue.Visible) {
                navigationScaffoldState.show()
            }
            return@LaunchedEffect
        }

        if(entry is PodiumNavKey) {
            vm.hideFloatingMediaPlayer.value = !entry.showMediaPlayer

            val showForCustomTab = entry in enabledBottomBarNavKeys ||
                (backStack.size == 1 && entry is app.hushpod.ui.navigation.List)
            val shouldNavBeVisible =
                (entry.showNavBar || showForCustomTab) &&
                    listDetailNavigator.scaffoldValue.primary == PaneAdaptedValue.Hidden

            val isNavVisible =
                navigationScaffoldState.currentValue == NavigationSuiteScaffoldValue.Visible
            if(shouldNavBeVisible == isNavVisible) return@LaunchedEffect

            if(shouldNavBeVisible) {
                navigationScaffoldState.show()
            } else {
                navigationScaffoldState.hide()
            }
        }
    }

    val floatingMediaPlayerShown = remember { mutableStateOf(false) }
    val floatingStationRailShown = remember { mutableStateOf(false) }
    val floatingMediaPlayerHeightAnimation = remember { Animatable(0f) }
    val showQueueBottomSheet = remember { mutableStateOf(false) }

    SharedTransitionLayout {
        CompositionLocalProvider(
            app.hushpod.ui.scanner.LocalSharedTransitionScope provides this,
            app.hushpod.ui.scanner.LocalNowPlayingVisible provides vm.showMediaPlayerBottomSheet.value,
            app.hushpod.ui.scanner.LocalActiveScannerStation provides activeScannerStation,
            app.hushpod.ui.scanner.LocalRootSnackbarHostState provides rootSnackbarHostState,
            app.hushpod.ui.scanner.LocalRequestTurnOffScanner provides { showTurnOffScannerConfirm = true },
            app.hushpod.ui.scanner.LocalOpenNowPlaying provides { vm.showMediaPlayerBottomSheet.value = true }
        ) {
        Box(Modifier.fillMaxSize()) {
    NavBarScaffold(
        layoutType = navigationScaffoldLayoutType,
        state = navigationScaffoldState,
        onClickItem = {
            if (backStack.lastOrNull() != it.navKey) {
                backStack.clear()
                backStack.add(it.navKey)
            }
            listDetailBack()
        },
        currentNavKey = { backStack.last() }
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxSize()
                .background(androidx.compose.material3.MaterialTheme.colorScheme.background)
        ) {
            CompositionLocalProvider(
                LocalFloatingMediaPlayerHeight provides app.hushpod.ui.component.media
                    .floatingMediaPlayerInset(
                        progress = floatingMediaPlayerHeightAnimation.value,
                        withStationRail = floatingStationRailShown.value
                    ),
                LocalFloatingMediaPlayerShown provides floatingMediaPlayerShown.value
            ) {
                // B6: Back on a root tab that isn't the startup destination goes to the startup
                // destination (not always Home).  On the startup destination the system handles
                // Back and leaves the app.
                androidx.activity.compose.BackHandler(
                    enabled = backStack.size == 1 &&
                        backStack.lastOrNull() != startKey &&
                        backStack.lastOrNull() !is Oobe &&
                        !listDetailNavigator.canNavigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)
                ) {
                    val action = app.hushpod.ui.navigation.resolveSystemBack(backStack.toList(), startKey)
                    if (action is app.hushpod.ui.navigation.BackAction.ReplaceRoot) {
                        backStack.clear()
                        backStack.add(action.key)
                    }
                }
                if (backStack.lastOrNull() is Oobe) {
                    Navigation(
                        backStack = backStack,
                        onOpenPane = {},
                        onClosePane = {},
                        onBack = {},
                        startKey = startKey,
                        onClickPodcast = {},
                        onClickEpisode = {}
                    )
                } else {
                NavigableListDetailPaneScaffold(
                    defaultBackBehavior = BackNavigationBehavior.PopLatest,
                    navigator = listDetailNavigator,
                    listPane = {
                        AnimatedPane(
                            enterTransition = listEnterSpec(),
                            exitTransition = exitSpec()
                        ) {
                            Navigation(
                                backStack = backStack,

                                onOpenPane = {
                                    scope.launch {
                                        listDetailNavigator.navigateTo(
                                            pane = ThreePaneScaffoldRole.Primary,
                                            contentKey = it
                                        )
                                    }
                                },
                                onClosePane = {
                                    if(listDetailNavigator.canNavigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)) {
                                        scope.launch {
                                            listDetailNavigator.navigateBack(
                                                BackNavigationBehavior.PopUntilScaffoldValueChange
                                            )
                                        }
                                    }
                                },

                                onBack = {
                                    if(listDetailNavigator.canNavigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)) {
                                        listDetailBack()
                                    } else {
                                        when (val action = app.hushpod.ui.navigation.resolveSystemBack(backStack.toList(), startKey)) {
                                            app.hushpod.ui.navigation.BackAction.Pop -> backStack.removeLastOrNull()
                                            is app.hushpod.ui.navigation.BackAction.ReplaceRoot -> {
                                                backStack.clear()
                                                backStack.add(action.key)
                                            }
                                            app.hushpod.ui.navigation.BackAction.None -> Unit
                                        }
                                    }
                                },

                                startKey = startKey,

                                onClickPodcast = { origin ->
                                    scope.launch {
                                        listDetailNavigator.navigateTo(
                                            pane = ThreePaneScaffoldRole.Primary,
                                            contentKey = DetailPaneKey.PodcastKey(
                                                origin = origin
                                            )
                                        )
                                    }
                                },
                                onClickEpisode = { episode ->
                                    scope.launch {
                                        listDetailNavigator.navigateTo(
                                            pane = ThreePaneScaffoldRole.Primary,
                                            contentKey = DetailPaneKey.EpisodeKey(
                                                episodeOrigin = episode.origin,
                                                episodeId = episode.id
                                            )
                                        )
                                    }
                                }
                            )
                        }
                    },
                    detailPane = {
                        DetailPane(
                            vm = vm,
                            scaffoldNavigator = listDetailNavigator,
                            backStack = backStack
                        )
                    },
                    paneExpansionState = rememberPaneExpansionState(
                        keyProvider = listDetailNavigator.scaffoldValue,
                        anchors = listOf(
                            PaneExpansionAnchor.Proportion(0f),
                            PaneExpansionAnchor.Proportion(0.3f),
                            PaneExpansionAnchor.Proportion(0.5f),
                            PaneExpansionAnchor.Proportion(0.7f),
                        )
                    ),
                    paneExpansionDragHandle = { state ->
                        val interactionSource = remember { MutableInteractionSource() }
                        VerticalDragHandle(
                            modifier = Modifier.paneExpansionDraggable(
                                state,
                                LocalMinimumInteractiveComponentSize.current,
                                interactionSource
                            ),
                            interactionSource = interactionSource
                        )
                    }
                )
                }
            }

            val isBottomBarVisible = navigationScaffoldLayoutType.isBottomBar() &&
                navigationScaffoldState.currentValue == NavigationSuiteScaffoldValue.Visible
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.BottomEnd)
                    .then(if (!isBottomBarVisible) Modifier.navigationBarsPadding() else Modifier)
                    .padding(bottom = 8.dp, end = 16.dp)
            ) {
                val miniHeightSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
                FloatingMediaPlayer(
                    hide = vm.hideFloatingMediaPlayer.value,
                    showMediaPlayerBottomSheet = vm.showMediaPlayerBottomSheet.value,
                    onMediaPlayerShownChange = {
                        floatingMediaPlayerShown.value = it

                        scope.launch {
                            floatingMediaPlayerHeightAnimation.animateTo(
                                targetValue = if (it) 1f else 0f,
                                animationSpec = miniHeightSpec
                            )
                        }
                    },
                    onStationRailShownChange = { shown ->
                        floatingStationRailShown.value = shown
                    },
                    onOpenQueue = {
                        showQueueBottomSheet.value = true
                    },
                    onOpenScanner = if (scannerEnabled) {
                        {
                            if (backStack.lastOrNull() !is Scanner) {
                                backStack.clear()
                                backStack.add(Scanner)
                            }
                            listDetailBack()
                        }
                    } else null,
                    onClick = {
                        vm.showMediaPlayerBottomSheet.value = true
                    }
                )
            }
        }

        val playerScreenVm = viewModel<app.hushpod.ui.dialog.bottomsheet.media.PlayerScreenViewModel>()
        LaunchedEffect(playerVm.metadataEpisodeId, playerVm.currentDuration) {
            val epId = playerVm.metadataEpisodeId
            if (!epId.isNullOrBlank()) {
                playerScreenVm.bindEpisode(epId, playerVm.currentDuration)
            }
        }

        if (vm.showMediaPlayerBottomSheet.value) {
            MediaPlayerBottomSheet(
                asInWindowOverlay = false,
                onOpenEpisode = { origin, id ->
                    vm.showMediaPlayerBottomSheet.value = false

                    scope.launch {
                        listDetailNavigator.navigateTo(
                            pane = ThreePaneScaffoldRole.Primary,
                            contentKey = DetailPaneKey.EpisodeKey(
                                episodeOrigin = origin,
                                episodeId = id
                            )
                        )
                    }
                },
                onOpenPodcast = { origin ->
                    vm.showMediaPlayerBottomSheet.value = false

                    scope.launch {
                        listDetailNavigator.navigateTo(
                            pane = ThreePaneScaffoldRole.Primary,
                            contentKey = DetailPaneKey.PodcastKey(
                                origin = origin
                            )
                        )
                    }
                },
                onDismiss = { vm.showMediaPlayerBottomSheet.value = false }
            )
        }

        if (showQueueBottomSheet.value) {
            if (scannerEnabled) {
                UnifiedLineupSheet(
                    onOpenEpisode = { origin, id ->
                        showQueueBottomSheet.value = false
                        scope.launch {
                            listDetailNavigator.navigateTo(
                                pane = ThreePaneScaffoldRole.Primary,
                                contentKey = DetailPaneKey.EpisodeKey(
                                    episodeOrigin = origin,
                                    episodeId = id
                                )
                            )
                        }
                    },
                    onEditStation = { details ->
                        showQueueBottomSheet.value = false
                        editingStationFromLineup = details
                    },
                    onDismiss = { showQueueBottomSheet.value = false }
                )
            } else {
                MediaPlayerQueueBottomSheet(
                    onOpenEpisode = { origin, id ->
                        showQueueBottomSheet.value = false

                        scope.launch {
                            listDetailNavigator.navigateTo(
                                pane = ThreePaneScaffoldRole.Primary,
                                contentKey = DetailPaneKey.EpisodeKey(
                                    episodeOrigin = origin,
                                    episodeId = id
                                )
                            )
                        }
                    },
                    onDismiss = { showQueueBottomSheet.value = false }
                )
            }
        }

        editingStationFromLineup?.let { details ->
            val editedStationId = details.station.id
            StationEditorSheet(
                details = details,
                allStations = allActiveStations,
                db = db,
                settingsRepository = settingsRepository,
                onSaved = {
                    // No re-tune (it paused and rewound the episode); the service refreshes what plays next.
                    editingStationFromLineup = null
                },
                onDeleted = {
                    editingStationFromLineup = null
                    if (activeSourceRaw == "station:$editedStationId") {
                        playerVm.tuneSource(app.hushpod.background.PlaybackStatePrefs.SOURCE_UP_NEXT, autoPlay = false)
                    }
                },
                onShare = { toShare ->
                    editingStationFromLineup = null
                    sharingStationFromEditor = toShare
                },
                onDismiss = { editingStationFromLineup = null }
            )
        }

        sharingStationFromEditor?.let { details ->
            StationShareSheet(
                details = details,
                db = db,
                onDismiss = { sharingStationFromEditor = null }
            )
        }

        activeStationImport?.let { payload ->
            StationImportSheet(
                payload = payload,
                db = db,
                settingsRepository = settingsRepository,
                onImported = { importedStation ->
                    activeStationImport = null
                    scope.launch {
                        settingsRepository.scanner.setScannerEnabled(true)
                        if (backStack.lastOrNull() !is Scanner) {
                            backStack.clear()
                            backStack.add(Scanner)
                        }
                        listDetailBack()
                        // An import doesn't take over what's playing; offer "Tune in".
                        val res = rootSnackbarHostState.showSnackbar(
                            message = resources.getString(R.string.scanner_station_imported, importedStation.name),
                            actionLabel = resources.getString(R.string.scanner_action_tune_in),
                            withDismissAction = true,
                            duration = SnackbarDuration.Long
                        )
                        if (res == SnackbarResult.ActionPerformed) {
                            playerVm.tuneSource("station:${importedStation.id}", autoPlay = true)
                        }
                    }
                },
                onDismiss = { activeStationImport = null }
            )
        }

        if (showTurnOffScannerConfirm) {
            AlertDialog(
                onDismissRequest = { showTurnOffScannerConfirm = false },
                icon = { Icon(Icons.Rounded.Radio, contentDescription = null) },
                title = { Text(stringResource(R.string.scanner_turn_off_title)) },
                text = {
                    Text(stringResource(R.string.scanner_turn_off_body))
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showTurnOffScannerConfirm = false
                            scope.launch {
                                // Forget an older turn-off; the player service saves what's on now (if anything).
                                app.hushpod.background.PlaybackStatePrefs.saveScannerOffSource(context, null)
                                settingsRepository.scanner.setScannerEnabled(false)
                                // Stops what stations were still downloading.
                                app.hushpod.scanner.StationPrewarmScheduler.enqueueAsync(context, now = true)
                                backStack.clear()
                                backStack.add(Home)
                                listDetailBack()
                                val res = rootSnackbarHostState.showSnackbar(
                                    message = resources.getString(R.string.scanner_turned_off),
                                    actionLabel = resources.getString(R.string.scanner_action_undo),
                                    withDismissAction = true,
                                    duration = SnackbarDuration.Long
                                )
                                if (res == SnackbarResult.ActionPerformed) {
                                    // The service switched to Up Next when the Scanner went off; Undo tunes back to
                                    // the station that was on, playing or paused as it was then.
                                    val saved = app.hushpod.background.PlaybackStatePrefs.takeScannerOffSource(context)
                                    settingsRepository.scanner.setScannerEnabled(true)
                                    app.hushpod.scanner.StationPrewarmScheduler.enqueueAsync(context, now = true)
                                    saved?.let { (raw, wasPlaying) -> playerVm.tuneSource(raw, autoPlay = wasPlaying) }
                                }
                            }
                        }
                    ) { Text(stringResource(R.string.scanner_turn_off_confirm)) }
                },
                dismissButton = {
                    TextButton(onClick = { showTurnOffScannerConfirm = false }) {
                        Text(stringResource(R.string.common_action_cancel))
                    }
                }
            )
        }

        if (fiveTabHintPending && backStack.lastOrNull() !is Oobe) {
            AlertDialog(
                onDismissRequest = {
                    scope.launch { settingsRepository.scanner.dismissFiveTabHint() }
                },
                icon = {
                    Icon(Icons.Rounded.Radio, contentDescription = null)
                },
                title = {
                    Text(stringResource(R.string.scanner_tabs_full_title))
                },
                text = {
                    Text(stringResource(R.string.scanner_tabs_full_body))
                },
                confirmButton = {
                    Button(
                        onClick = {
                            scope.launch {
                                settingsRepository.scanner.dismissFiveTabHint()
                                if (backStack.lastOrNull() !is Settings) {
                                    backStack.add(Settings)
                                }
                                listDetailNavigator.navigateTo(
                                    pane = ThreePaneScaffoldRole.Primary,
                                    contentKey = DetailPaneKey.SettingsKey(
                                        SettingsLayoutKey()
                                    )
                                )
                            }
                        }
                    ) {
                        Text(stringResource(R.string.scanner_tabs_full_customize))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            scope.launch { settingsRepository.scanner.dismissFiveTabHint() }
                        }
                    ) {
                        Text(stringResource(R.string.scanner_tabs_full_got_it))
                    }
                }
            )
        }

        SwipeQueuePromptDialogHost()
        app.hushpod.ui.local.LocalFilterQuestions(playerVm)

        if (HushCastCloudFeature.enabled) {
            fun openListening() {
                scope.launch {
                    if (backStack.lastOrNull() !is Settings) backStack.add(Settings)
                    listDetailNavigator.navigateTo(
                        pane = ThreePaneScaffoldRole.Primary,
                        contentKey = DetailPaneKey.SettingsKey(SettingsListenKey())
                    )
                }
            }
            val settingUp = backStack.any { it is Oobe }
            // The announcement is for people who used HushPod before Plus, not for someone who just set it up.
            LaunchedEffect(settingUp) { if (settingUp) settingsRepository.hushCast.finishPlusLaunch() }
            LaunchedEffect(PendingBrowserLink.code, settingUp) {
                if (PendingBrowserLink.code != null && !settingUp) {
                    vm.showMediaPlayerBottomSheet.value = false
                    openListening()
                }
            }
            PlusAnnouncements(
                quiet = !settingUp && PendingBrowserLink.code == null && !fiveTabHintPending,
                onOpenListen = ::openListening
            )
            app.hushpod.billing.OutOfHoursChoice(quiet = !settingUp && PendingBrowserLink.code == null)
            app.hushpod.billing.CloudHoursSheet(
                stationIds = allActiveStations.mapTo(HashSet()) { it.station.id },
                onStation = { id -> allActiveStations.firstOrNull { it.station.id == id }?.let { editingStationFromLineup = it } },
                onShow = { origin ->
                    scope.launch {
                        listDetailNavigator.navigateTo(ThreePaneScaffoldRole.Primary, DetailPaneKey.PodcastKey(origin))
                    }
                }
            )
        }
    }

    SnackbarHost(
        hostState = rootSnackbarHostState,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = 84.dp, start = 16.dp, end = 16.dp)
    )
    }
    }
    }
}

@OptIn(
    ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class
)
@Composable
private fun ThreePaneScaffoldPaneScope.DetailPane(
    vm: MainViewModel,
    scaffoldNavigator: ThreePaneScaffoldNavigator<DetailPaneKey>,
    backStack: NavBackStack<NavKey>
) {
    val settingsRepository = LocalSettingsRepository.current

    val enableArtworkColors = settingsRepository.appearance.enableArtworkColors
        .collectAsState(true)

    val scope = rememberCoroutineScope()

    val contentKey = scaffoldNavigator.currentDestination?.contentKey
    if (contentKey == null) {
        val isSettings = backStack.lastOrNull() is app.hushpod.ui.navigation.Settings
        AnimatedPane(
            enterTransition = enterSpec(),
            exitTransition = detailExitSpec()
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surfaceContainerLowest
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .widthIn(max = 360.dp)
                            .padding(32.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.padding(bottom = 4.dp)
                        ) {
                            Icon(
                                imageVector = if (isSettings) Icons.Rounded.Settings else Icons.Rounded.Podcasts,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(20.dp)
                            )
                        }
                        Text(
                            text = if (isSettings) "Select a setting" else "Select a podcast or episode",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (isSettings) {
                                "Choose a category from the list to customize HushPod."
                            } else {
                                "Choose any show or episode from the list to see its details and chapters."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        return
    }
    contentKey.let { contentKey ->
        when(contentKey) {
            is DetailPaneKey.SettingsKey -> {
                AnimatedPane(
                    enterTransition = enterSpec(),
                    exitTransition = detailExitSpec()
                ) {
                    SettingsPane(
                        showBackButton = scaffoldNavigator.scaffoldValue.secondary == PaneAdaptedValue.Hidden,

                        contentKey = contentKey.pane,
                        backStack = backStack,
                        onClose = {
                            scope.launch {
                                scaffoldNavigator.navigateBack(BackNavigationBehavior.PopUntilScaffoldValueChange)
                            }
                        },
                        onOpenPane = { pane ->
                            scope.launch {
                                scaffoldNavigator.navigateTo(
                                    ThreePaneScaffoldRole.Primary,
                                    DetailPaneKey.SettingsKey(pane)
                                )
                            }
                        },
                        onBack = {
                            scope.launch {
                                scaffoldNavigator.navigateBack(BackNavigationBehavior.PopLatest)
                            }
                        }
                    )
                }
            }

            is DetailPaneKey.PodcastKey, is DetailPaneKey.PodcastEpisodeKey -> {
                val podcastOrigin = when (contentKey) {
                    is DetailPaneKey.PodcastKey -> contentKey.origin
                    is DetailPaneKey.PodcastEpisodeKey -> contentKey.episodeOrigin
                    else -> ""
                }
                val podcast = vm.fetchPodcast(podcastOrigin)
                    .collectAsState(null)

                AnimatedPane(
                    enterTransition = enterSpec(),
                    exitTransition = detailExitSpec()
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        podcast.value?.let { podcast ->
                            SwitchableDynamicMaterialExpressiveTheme(
                                enable = enableArtworkColors.value,
                                seedColor = Color(podcast.imageSeedColor)
                            ) {
                                val displayBundle = remember { mutableStateOf(false) }
                                val episodeId = remember { mutableStateOf<String?>(null) }

                                val bundle = episodeId.value?.let {
                                    vm.fetchEpisode(it)
                                        .collectAsState(null)
                                }

                                LaunchedEffect(contentKey, bundle?.value) {
                                    if(contentKey is DetailPaneKey.PodcastEpisodeKey)
                                        episodeId.value = contentKey.episodeId

                                    displayBundle.value = bundle?.value != null
                                            && contentKey is DetailPaneKey.PodcastEpisodeKey
                                }

                                @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
                                val spatial = androidx.compose.material3.MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                                @OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
                                val effects = androidx.compose.material3.MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                                AnimatedContent(
                                    targetState = displayBundle.value,
                                    transitionSpec = {
                                        if (targetState) {
                                            androidx.compose.animation.ContentTransform(
                                                targetContentEnter = androidx.compose.animation.slideInHorizontally(animationSpec = spatial) { it / 8 } + fadeIn(animationSpec = effects),
                                                initialContentExit = androidx.compose.animation.slideOutHorizontally(animationSpec = spatial) { -it / 12 } + fadeOut(animationSpec = effects)
                                            )
                                        } else {
                                            androidx.compose.animation.ContentTransform(
                                                targetContentEnter = androidx.compose.animation.slideInHorizontally(animationSpec = spatial) { -it / 12 } + fadeIn(animationSpec = effects),
                                                initialContentExit = androidx.compose.animation.slideOutHorizontally(animationSpec = spatial) { it / 8 } + fadeOut(animationSpec = effects)
                                            )
                                        }
                                    }
                                ) { isBundle ->
                                    when(isBundle) {
                                        false -> PodcastDetailView(
                                            podcast = podcast,
                                            showBackButton = scaffoldNavigator.scaffoldValue.secondary == PaneAdaptedValue.Hidden,
                                            onBack = {
                                                scope.launch {
                                                    scaffoldNavigator.navigateBack(
                                                        backNavigationBehavior = BackNavigationBehavior.PopLatest
                                                    )
                                                }
                                            },
                                            onClickEpisode = { episode ->
                                                scope.launch {
                                                    scaffoldNavigator.navigateTo(
                                                        pane = ThreePaneScaffoldRole.Primary,
                                                        contentKey = DetailPaneKey.PodcastEpisodeKey(
                                                            episodeOrigin = podcast.origin,
                                                            episodeId = episode.id
                                                        )
                                                    )
                                                }
                                            }
                                        )

                                        true -> PodcastEpisodeDetailView(
                                            bundle = bundle!!.value!!,
                                            parent = podcast,
                                            onBack = {
                                                scope.launch {
                                                    scaffoldNavigator.navigateBack(
                                                        backNavigationBehavior = BackNavigationBehavior.PopLatest
                                                    )
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            is DetailPaneKey.EpisodeKey -> {
                val bundle = vm.fetchEpisode(contentKey.episodeId)
                    .collectAsState(null)

                val podcast = vm.fetchPodcast(contentKey.episodeOrigin)
                    .collectAsState(null)

                AnimatedPane(
                    enterTransition = enterSpec(),
                    exitTransition = detailExitSpec()
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        bundle.value?.let { bundle ->
                            SwitchableDynamicMaterialExpressiveTheme(
                                enable = enableArtworkColors.value,
                                seedColor = Color(bundle.episode.imageSeedColor)
                            ) {
                                PodcastEpisodeDetailView(
                                    bundle = bundle,
                                    parent = podcast.value,
                                    showParentLink = true,
                                    showBackButton = scaffoldNavigator.scaffoldValue.secondary == PaneAdaptedValue.Hidden,
                                    onShowParent = {
                                        scope.launch {
                                            scaffoldNavigator.navigateTo(
                                                pane = ThreePaneScaffoldRole.Primary,
                                                contentKey = DetailPaneKey.PodcastKey(
                                                    origin = contentKey.episodeOrigin
                                                )
                                            )
                                        }
                                    },
                                    onBack = {
                                        scope.launch {
                                            scaffoldNavigator.navigateBack(
                                                backNavigationBehavior = BackNavigationBehavior.PopLatest
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
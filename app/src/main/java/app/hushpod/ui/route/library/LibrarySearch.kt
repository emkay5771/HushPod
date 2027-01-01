package app.hushpod.ui.route.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarScrollBehavior
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.ui.component.common.CommonSearchInputField
import app.hushpod.ui.component.layout.InfoLayout
import app.hushpod.ui.component.model.PodcastCard
import app.hushpod.ui.component.model.PodcastPreviewCard
import app.hushpod.ui.component.model.episode.PodcastEpisodeListItem
import app.hushpod.ui.dialog.bottomsheet.PodcastPreviewBottomSheet
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.helper.LocalSettingsRepository
import app.hushpod.ui.vm.library.LibraryGlobalSearchState
import app.hushpod.ui.vm.library.LibrarySearchState
import app.hushpod.ui.vm.library.LibrarySearchViewModel
import app.hushpod.utils.getCountryCode
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibrarySearch(
    scrollBehavior: SearchBarScrollBehavior,

    searchBarState: SearchBarState = rememberSearchBarState(),
    textFieldState: TextFieldState = rememberTextFieldState(),

    navigationIcon: @Composable (() -> Unit)? = null,
    actions: @Composable (RowScope.() -> Unit)? = null,

    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onClickDiscover: () -> Unit = {},
    reopenOnReturn: Boolean = true
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settingsRepository = LocalSettingsRepository.current
    val disableAppleApi by settingsRepository.privacy.disableApplePodcastsApi.collectAsState(false)
    val defaultCountryCode = remember { getCountryCode(context) }
    val countryCode by settingsRepository.behavior.getDiscoverCountryCode(defaultCountryCode)
        .collectAsState(defaultCountryCode)

    val db = LocalDatabase.current
    val vm = viewModel { LibrarySearchViewModel(db) }
    var directFeedUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (reopenOnReturn && vm.reopenSearchOnReturn) {
            vm.reopenSearchOnReturn = false
            if (textFieldState.text.isEmpty() && vm.lastQuery.isNotEmpty()) {
                textFieldState.edit {
                    replace(0, length, vm.lastQuery)
                }
            }
            if (searchBarState.currentValue != SearchBarValue.Expanded) {
                searchBarState.animateToExpanded()
            }
        }
    }

    // Instant local search as the user types
    LaunchedEffect(searchBarState.currentValue) {
        if (searchBarState.currentValue == SearchBarValue.Expanded) {
            snapshotFlow { textFieldState.text.toString() }
                .distinctUntilChanged()
                .collectLatest { query ->
                    vm.lastQuery = query
                    vm.search(query)
                }
        }
    }

    // Debounced global Discover search in parallel
    @OptIn(FlowPreview::class)
    LaunchedEffect(searchBarState.currentValue, countryCode, disableAppleApi) {
        if (searchBarState.currentValue == SearchBarValue.Expanded) {
            snapshotFlow { textFieldState.text.toString() }
                .debounce(300L)
                .distinctUntilChanged()
                .collectLatest { query ->
                    vm.searchGlobal(query, countryCode, disableAppleApi)
                }
        }
    }

    fun dismiss(
        after: () -> Unit
    ) {
        scope.launch {
            searchBarState.animateToCollapsed()
            after()
        }
    }

    AppBarWithSearch(
        state = searchBarState,
        colors = SearchBarDefaults.appBarWithSearchColors(
            scrolledAppBarContainerColor = MaterialTheme.colorScheme.surface
        ),
        inputField = {
            CommonSearchInputField(
                enabled = searchBarState.currentValue == SearchBarValue.Expanded,
                textFieldState = textFieldState,
                searchBarState = searchBarState,
                onSearch = { vm.search(it) }
            )
        },
        navigationIcon = navigationIcon,
        actions = actions,
        scrollBehavior = scrollBehavior
    )

    ExpandedFullScreenContainedSearchBar(
        state = searchBarState,
        inputField = {
            CommonSearchInputField(
                enabled = searchBarState.currentValue == SearchBarValue.Expanded,
                textFieldState = textFieldState,
                searchBarState = searchBarState,
                onSearch = { vm.search(it) }
            )
        }
    ) {
        Box(
            Modifier.fillMaxSize()
        ) {
            SearchContent(
                vm = vm,
                queryText = textFieldState.text.toString(),
                onAddRssUrl = { url -> directFeedUrl = url },
                onClickPodcast = {
                    if (reopenOnReturn) {
                        vm.lastQuery = textFieldState.text.toString()
                        vm.reopenSearchOnReturn = true
                    }
                    dismiss {
                        onClickPodcast(it)
                    }
                },
                onClickEpisode = {
                    if (reopenOnReturn) {
                        vm.lastQuery = textFieldState.text.toString()
                        vm.reopenSearchOnReturn = true
                    }
                    dismiss {
                        onClickEpisode(it)
                    }
                },
                onClickDiscover = {
                    dismiss {
                        onClickDiscover()
                    }
                }
            )
        }
    }

    directFeedUrl?.let { url ->
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { directFeedUrl = null }
        ) {
            Box(modifier = Modifier.fillMaxSize(0.85f)) {
                app.hushpod.ui.view.model.AddPodcastView(
                    predefinedUrl = url,
                    onBack = { origin ->
                        directFeedUrl = null
                        dismiss {
                            onClickPodcast(origin)
                        }
                    }
                )
            }
        }
    }

    PodcastPreviewBottomSheet(
        state = vm.previewBottomSheetState,
        onOpenPodcast = {
            dismiss {
                onClickPodcast(it.origin)
            }
        }
    )
}

/**
 * I14: the library search as its own screen, opened from Home's Search action.  It opens with
 * the search expanded; collapsing it (Back, or picking a result) leaves the screen.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibrarySearchRoute(
    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onClickDiscover: () -> Unit = {},
    onBack: () -> Unit
) {
    val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
    val scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    val currentOnBack by androidx.compose.runtime.rememberUpdatedState(onBack)

    androidx.compose.runtime.LaunchedEffect(searchBarState) {
        // Leave once the search has been collapsed (it starts expanded).
        androidx.compose.runtime.snapshotFlow { searchBarState.currentValue }
            .collect { value ->
                if (value == SearchBarValue.Collapsed) currentOnBack()
            }
    }

    androidx.compose.material3.Scaffold(
        topBar = {
            LibrarySearch(
                scrollBehavior = scrollBehavior,
                searchBarState = searchBarState,
                navigationIcon = {
                    app.hushpod.ui.component.common.BackButton { onBack() }
                },
                onClickPodcast = onClickPodcast,
                onClickEpisode = onClickEpisode,
                onClickDiscover = onClickDiscover,
                reopenOnReturn = false
            )
        }
    ) { inset ->
        Box(
            Modifier
                .padding(inset)
                .fillMaxSize()
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchContent(
    vm: LibrarySearchViewModel,
    queryText: String,
    onAddRssUrl: (String) -> Unit,
    onClickPodcast: (origin: String) -> Unit,
    onClickEpisode: (episode: PodcastEpisodeModel) -> Unit,
    onClickDiscover: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    // S7: one lookup and one Set for the result list, not one per row.
    val playerVm = viewModel<app.hushpod.ui.vm.MediaPlayerViewModel>()
    val queueEpisodeIds by androidx.compose.runtime.remember(playerVm) {
        androidx.compose.runtime.derivedStateOf { playerVm.queue.toHashSet() }
    }
    val desktopUrl = androidx.compose.runtime.remember(context) {
        // Transcript search needs a self-hosted worker switched on; HushPod Cloud does not serve /v1/search yet.
        val active = app.hushpod.automute.engine.HushCastPrefs.isWorkerActive(context)
        val isCloud = app.hushpod.automute.engine.HushCastPrefs.getWorkerMode(context) ==
            app.hushpod.automute.engine.WorkerMode.HUSHCAST_CLOUD
        if (active && !isCloud) app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerUrl(context) else ""
    }
    val desktopToken = androidx.compose.runtime.remember(context) {
        app.hushpod.automute.engine.HushCastPrefs.getDesktopWorkerToken(context)
    }
    var transcriptQuery by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var transcriptBusy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var transcriptError by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var transcriptHits by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<List<app.hushpod.automute.desktop.DesktopSearchHit>>(emptyList())
    }

    val trimmedQuery = queryText.trim()
    val looksLikeUrl = trimmedQuery.startsWith("http://", ignoreCase = true) ||
        trimmedQuery.startsWith("https://", ignoreCase = true)

    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        if (looksLikeUrl) {
            androidx.compose.material3.Surface(
                onClick = { onAddRssUrl(trimmedQuery) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    androidx.compose.material3.Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.library_text_add_this_podcast),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = trimmedQuery,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (desktopUrl.isNotBlank()) {
            val noMoments = stringResource(R.string.library_text_library_search_no_moments)
            androidx.compose.material3.Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.library_text_library_search_transcripts),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { heading() }
                    )
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.foundation.layout.Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.OutlinedTextField(
                            value = transcriptQuery,
                            onValueChange = { transcriptQuery = it },
                            label = { Text(stringResource(R.string.library_text_library_search_topics)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        androidx.compose.material3.Button(
                            enabled = !transcriptBusy && transcriptQuery.isNotBlank(),
                            onClick = {
                                transcriptBusy = true
                                transcriptError = null
                                scope.launch {
                                    try {
                                        val resp = app.hushpod.automute.desktop.DesktopWorkerClient.semanticSearch(
                                            baseUrl = desktopUrl,
                                            token = desktopToken,
                                            query = transcriptQuery,
                                            topK = 8
                                        )
                                        transcriptHits = resp.hits
                                        if (resp.hits.isEmpty()) {
                                            transcriptError = noMoments
                                        }
                                    } catch (t: Throwable) {
                                        transcriptError = t.message ?: t.javaClass.simpleName
                                    } finally {
                                        transcriptBusy = false
                                    }
                                }
                            }
                        ) {
                            Text(if (transcriptBusy) "…" else stringResource(R.string.common_search))
                        }
                    }
                    transcriptError?.let { err ->
                        Spacer(Modifier.height(4.dp))
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (transcriptHits.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        transcriptHits.take(5).forEach { hit ->
                            val totalSec = (hit.startMs / 1000L).coerceAtLeast(0L)
                            val m = totalSec / 60L
                            val s = totalSec % 60L
                            Text(
                                text = "${hit.episodeTitle.ifBlank { hit.episodeId }} • ${"%02d:%02d".format(m, s)} — ${hit.text}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        AnimatedContent(
            transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
            targetState = vm.state.value,
            modifier = Modifier.weight(1f)
        ) { state ->
        when(state) {
            is LibrarySearchState.Idle -> {
                InfoLayout(
                    icon = Icons.Rounded.Search,
                    title = { stringResource(R.string.route_library_search_title) }
                ) {
                    Text(
                        text = stringResource(R.string.route_library_search_text),
                        textAlign = TextAlign.Center
                    )
                }
            }

            is LibrarySearchState.Done -> {
                val podcastsPager = state.podcastsPager.collectAsLazyPagingItems()
                val episodesPager = state.episodesPager.collectAsLazyPagingItems()
                val globalState = vm.globalState.value
                val hasGlobal = globalState is LibraryGlobalSearchState.Loading ||
                    (globalState is LibraryGlobalSearchState.Done && globalState.results.isNotEmpty())

                val isEmpty = (podcastsPager.itemCount == 0 && episodesPager.itemCount == 0 && !hasGlobal)
                        && (podcastsPager.loadState.isIdle && episodesPager.loadState.isIdle)

                AnimatedContent(
                    transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                    targetState = isEmpty
                ) { isEmpty ->
                    when(isEmpty) {
                        true -> {
                            InfoLayout(
                                icon = Icons.Rounded.SearchOff,
                                title = { stringResource(R.string.route_library_search_empty_title) },
                            ) {
                                Text(
                                    text = stringResource(R.string.route_library_search_empty_text),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        else -> {
                            LazyColumn(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                                contentPadding = PaddingValues(top = 16.dp, bottom = 16.dp)
                            ) {
                                if(podcastsPager.itemCount > 0) {
                                    item(
                                        key = "PODCASTS"
                                    ) {
                                        LazyRow(
                                            Modifier.animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),
                                            contentPadding = PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp
                                            )
                                        ) {
                                            items(
                                                podcastsPager.itemCount,
                                                key = podcastsPager.itemKey { it.origin }
                                            ) {
                                                podcastsPager[it]?.let { podcast ->
                                                    PodcastCard(
                                                        podcast = podcast,
                                                        onClick = { onClickPodcast(podcast.origin) }
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    item {
                                        Spacer(Modifier.height(16.dp))
                                    }
                                }

                                when (globalState) {
                                    is LibraryGlobalSearchState.Loading -> {
                                        item(key = "GLOBAL_LOADING") {
                                            androidx.compose.foundation.layout.Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                androidx.compose.foundation.layout.Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { onClickDiscover() }
                                                        .padding(vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.route_discover),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.semantics { heading() }
                                                    )
                                                    androidx.compose.material3.Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        contentDescription = stringResource(R.string.route_discover),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                androidx.compose.material3.LinearWavyProgressIndicator(
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }

                                    is LibraryGlobalSearchState.Done -> {
                                        if (globalState.results.isNotEmpty()) {
                                            item(key = "GLOBAL_HEADER") {
                                                androidx.compose.foundation.layout.Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { onClickDiscover() }
                                                        .padding(
                                                            start = 16.dp,
                                                            end = 12.dp,
                                                            top = 8.dp,
                                                            bottom = 4.dp
                                                        ),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.route_discover),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.semantics { heading() }
                                                    )
                                                    androidx.compose.material3.Icon(
                                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                                        contentDescription = stringResource(R.string.route_discover),
                                                        tint = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            item(key = "GLOBAL_RESULTS") {
                                                LazyRow(
                                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    items(
                                                        count = globalState.results.size,
                                                        key = { globalState.results[it].fetchUrl }
                                                    ) { index ->
                                                        val preview = globalState.results[index]
                                                        Box(modifier = Modifier.width(120.dp)) {
                                                            PodcastPreviewCard(
                                                                podcast = preview,
                                                                onClick = {
                                                                    vm.previewBottomSheetState.show(preview)
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                            if (episodesPager.itemCount > 0) {
                                                item(key = "GLOBAL_SPACER") {
                                                    Spacer(Modifier.height(12.dp))
                                                }
                                            }
                                        }
                                    }

                                    is LibraryGlobalSearchState.Idle -> Unit
                                }

                                items(
                                    count = episodesPager.itemCount,
                                    key = episodesPager.itemKey { it.episode.id }
                                ) { index ->
                                    episodesPager[index]?.let { bundle ->
                                        PodcastEpisodeListItem(
                                            modifier = Modifier
                                                .padding(start = 16.dp, end = 16.dp)
                                                .animateItem(
    fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
    placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
    fadeOutSpec = MaterialTheme.motionScheme.defaultEffectsSpec()
),

                                            bundle = bundle,

                                            index = index,
                                            count = episodesPager.itemCount,
                                            inQueue = bundle.episode.id in queueEpisodeIds,
                                            playerVm = playerVm,

                                            onClick = { onClickEpisode(bundle.episode) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}
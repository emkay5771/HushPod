package app.hushpod.ui.view.model

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.hushpod.R
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.model.PodcastPreviewModel
import app.hushpod.ui.component.DetailsList
import app.hushpod.ui.component.DetailsListItemModel
import app.hushpod.ui.component.common.BackButton
import app.hushpod.ui.component.common.SheetOverscroll
import app.hushpod.ui.component.layout.ErrorLayout
import app.hushpod.ui.component.layout.LoadingLayout
import app.hushpod.ui.component.layout.StateIconLayout
import app.hushpod.ui.component.model.episode.PodcastEpisodeListItem
import app.hushpod.ui.component.model.episode.PodcastEpisodeQueueButton
import app.hushpod.ui.dialog.ShimmerAsyncImage
import app.hushpod.ui.dialog.bottomsheet.SaveToListBottomSheet
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.theme.Typography
import app.hushpod.ui.vm.PodcastPreviewState
import app.hushpod.ui.vm.PodcastPreviewViewModel
import app.hushpod.ui.vm.PreviewEpisodesState
import coil3.compose.AsyncImagePainter
import com.materialkolor.DynamicMaterialExpressiveTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PodcastPreviewView(
    podcast: PodcastPreviewModel,

    onOpenPodcast: (podcast: PodcastModel) -> Unit,
    onBack: () -> Unit
) {
    val db = LocalDatabase.current
    val scope = rememberCoroutineScope()
    val vm = remember(podcast.fetchUrl) { PodcastPreviewViewModel(db, podcast) }
    var saveToListEpisodeId by remember { mutableStateOf<String?>(null) }
    var detailEpisode by remember { mutableStateOf<PodcastEpisodeModel?>(null) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var bioExpanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(vm.duplicate) {
        if(vm.duplicate == null) return@LaunchedEffect

        onBack()
        onOpenPodcast(vm.duplicate!!)
    }

    DynamicMaterialExpressiveTheme(
        seedColor = vm.seedColor ?: MaterialTheme.colorScheme.primary,
        isDark = app.hushpod.ui.theme.LocalDarkTheme.current,
        animate = true
    ) {
        Surface(
            Modifier.fillMaxSize()
        ) {
            AnimatedContent(
                transitionSpec = app.hushpod.ui.theme.AppMotion.contentSwap(),
                targetState = vm.state
            ) { state ->
                when(state) {
                    is PodcastPreviewState.Idle -> {
                        val loadedEpisodes = (vm.episodesState as? PreviewEpisodesState.Loaded)?.episodes
                        val filteredEpisodes = remember(loadedEpisodes, searchQuery) {
                            if (loadedEpisodes == null) {
                                emptyList()
                            } else {
                                val q = searchQuery.trim()
                                if (q.isEmpty()) loadedEpisodes
                                else loadedEpisodes.filter { ep ->
                                    ep.title.contains(q, ignoreCase = true) ||
                                        ep.description.contains(q, ignoreCase = true)
                                }
                            }
                        }

                        val showScrolledBar by remember(vm.listState) {
                            derivedStateOf {
                                vm.listState.firstVisibleItemIndex > 0 || vm.listState.firstVisibleItemScrollOffset > 120
                            }
                        }
                        val topBarColor by animateColorAsState(
                            targetValue = if (showScrolledBar) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                Color.Transparent
                            }
                        )

                        Scaffold(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ) { inset ->
                            Box(Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = vm.listState,
                                overscrollEffect = null,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    bottom = inset.calculateBottomPadding() + 24.dp
                                )
                            ) {
                                item(key = "HERO") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                                        MaterialTheme.colorScheme.surfaceContainer
                                                    )
                                                )
                                            )
                                            .padding(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 60.dp,
                                                bottom = 12.dp
                                            )
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                                        ) {
                                            ShimmerAsyncImage(
                                                modifier = Modifier
                                                    .size(88.dp)
                                                    .shadow(
                                                        elevation = 6.dp,
                                                        shape = RoundedCornerShape(16.dp),
                                                        clip = true
                                                    ),
                                                onState = { imgState ->
                                                    if (imgState is AsyncImagePainter.State.Success) {
                                                        vm.extractSeedColor(imgState)
                                                    }
                                                },
                                                model = podcast.imageUrl,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop
                                            )

                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = podcast.title,
                                                    style = Typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (podcast.author.isNotBlank()) {
                                                    Text(
                                                        text = podcast.author,
                                                        style = Typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                if (loadedEpisodes != null) {
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = MaterialTheme.colorScheme.secondaryContainer
                                                    ) {
                                                        Text(
                                                            text = pluralStringResource(
                                                                R.plurals.car_station_episodes,
                                                                loadedEpisodes.size,
                                                                loadedEpisodes.size
                                                            ),
                                                            style = Typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Spacer(Modifier.height(14.dp))

                                        Button(
                                            onClick = { vm.add() },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = CircleShape
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.common_action_subscribe))
                                        }
                                    }
                                }

                                val loadedPodcast = (vm.episodesState as? PreviewEpisodesState.Loaded)?.podcast
                                val rawBio = loadedPodcast?.description?.takeIf { it.isNotBlank() }
                                    ?: podcast.description.takeUnless {
                                        it.isBlank() || Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}").containsMatchIn(it.trim())
                                    }

                                if (!rawBio.isNullOrBlank()) {
                                    item(key = "BIO") {
                                        val parsedBio = remember(rawBio) {
                                            AnnotatedString.fromHtml(
                                                htmlString = rawBio.replace("\n", "<br>")
                                            )
                                        }
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { bioExpanded = !bioExpanded }
                                                .animateContentSize()
                                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = parsedBio,
                                                style = Typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = if (bioExpanded) Int.MAX_VALUE else 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                if (loadedEpisodes != null && loadedEpisodes.isNotEmpty()) {
                                    item(key = "EPISODE_SEARCH") {
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 8.dp),
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Search,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Box(modifier = Modifier.weight(1f)) {
                                                    if (searchQuery.isEmpty()) {
                                                        Text(
                                                            text = stringResource(R.string.common_episodes),
                                                            style = Typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    BasicTextField(
                                                        value = searchQuery,
                                                        onValueChange = { searchQuery = it },
                                                        singleLine = true,
                                                        textStyle = Typography.bodyMedium.copy(
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        ),
                                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                                if (searchQuery.isNotEmpty()) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier
                                                            .size(18.dp)
                                                            .clickable { searchQuery = "" }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                when (val epState = vm.episodesState) {
                                    is PreviewEpisodesState.Loading -> {
                                        item(key = "EPISODES_LOADING") {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 32.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                CircularProgressIndicator()
                                            }
                                        }
                                    }

                                    is PreviewEpisodesState.Error -> {
                                        item(key = "EPISODES_ERROR") {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 20.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.error_load),
                                                    style = Typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                FilledTonalButton(onClick = { vm.loadEpisodes() }) {
                                                    Text(stringResource(R.string.common_action_retry))
                                                }
                                            }
                                        }
                                    }

                                    is PreviewEpisodesState.Loaded -> {
                                        if (filteredEpisodes.isEmpty()) {
                                            item(key = "EPISODES_EMPTY") {
                                                Text(
                                                    text = stringResource(R.string.route_podcast_empty_title),
                                                    style = Typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(16.dp)
                                                )
                                            }
                                        } else {
                                            itemsIndexed(
                                                items = filteredEpisodes,
                                                key = { _, ep -> ep.id }
                                            ) { index, episode ->
                                                val bundle = remember(episode.id) {
                                                    PodcastEpisodeBundle(
                                                        episode = episode,
                                                        playState = null,
                                                        download = null
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(
                                                            horizontal = 16.dp,
                                                            vertical = 2.dp
                                                        )
                                                ) {
                                                    PodcastEpisodeListItem(
                                                        bundle = bundle,
                                                        index = index,
                                                        count = filteredEpisodes.size,
                                                        showArtwork = false,
                                                        inQueue = false,
                                                        onBeforePlay = {
                                                            vm.ensureEpisodePersisted(episode)
                                                        },
                                                        trailingContent = {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically
                                                            ) {
                                                                PodcastEpisodeQueueButton(
                                                                    bundle = bundle,
                                                                    onBeforeEnqueue = {
                                                                        vm.ensureEpisodePersisted(episode)
                                                                    }
                                                                )
                                                                IconButton(
                                                                    onClick = {
                                                                        scope.launch {
                                                                            vm.ensureEpisodePersisted(episode)
                                                                            saveToListEpisodeId = episode.id
                                                                        }
                                                                    }
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.Rounded.BookmarkAdd,
                                                                        contentDescription = stringResource(R.string.common_action_save)
                                                                    )
                                                                }
                                                            }
                                                        },
                                                        onClick = {
                                                            detailEpisode = episode
                                                            scope.launch {
                                                                vm.ensureEpisodePersisted(episode)
                                                            }
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            TopAppBar(
                                navigationIcon = {
                                    BackButton(
                                        icon = Icons.Rounded.Close
                                    ) {
                                        onBack()
                                    }
                                },
                                title = {
                                    AnimatedVisibility(
                                        visible = showScrolledBar,
                                        enter = fadeIn(),
                                        exit = fadeOut()
                                    ) {
                                        Text(
                                            text = podcast.title,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = Typography.titleMedium
                                        )
                                    }
                                },
                                actions = {
                                    IconButton(onClick = { showInfoDialog = true }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Info,
                                            contentDescription = stringResource(R.string.common_source)
                                        )
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = topBarColor,
                                    scrolledContainerColor = topBarColor
                                )
                            )
                            }
                        }
                    }

                    is PodcastPreviewState.Loading -> {
                        LoadingLayout(
                            size = 96.dp
                        )
                    }

                    is PodcastPreviewState.Done -> {
                        StateIconLayout(
                            icon = Icons.Rounded.Check,
                            contentDescription = stringResource(R.string.common_done)
                        ) {
                            onBack()
                            onOpenPodcast(state.podcast)
                        }
                    }

                    is PodcastPreviewState.Error -> {
                        ErrorLayout {
                            Text(stringResource(R.string.error_load), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        val uriHandler = LocalUriHandler.current
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text(podcast.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                DetailsList(
                    items = listOf(
                        DetailsListItemModel(
                            icon = Icons.Rounded.Link,
                            label = R.string.common_source,
                            value = podcast.link,
                            onClick = {
                                if (podcast.link.isNotBlank()) uriHandler.openUri(podcast.link)
                            }
                        ),
                        DetailsListItemModel(
                            icon = Icons.Rounded.RssFeed,
                            label = R.string.common_rss_feed,
                            value = podcast.fetchUrl
                        ),
                        DetailsListItemModel(
                            icon = Icons.Rounded.Language,
                            label = R.string.common_language_code,
                            value = podcast.languageCode
                        )
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text(stringResource(R.string.common_done))
                }
            }
        )
    }

    detailEpisode?.let { episode ->
        val detailSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val liveBundle by remember(episode.id) {
            db.podcastEpisodes().getNullable(episode.id)
        }.collectAsState(initial = null)
        val displayBundle = liveBundle ?: PodcastEpisodeBundle(
            episode = episode,
            playState = null,
            download = null
        )
        val loadedPodcast = (vm.episodesState as? PreviewEpisodesState.Loaded)?.podcast

        ModalBottomSheet(
            onDismissRequest = { detailEpisode = null },
            sheetState = detailSheetState,
            contentWindowInsets = { WindowInsets() },
            dragHandle = null
        ) {
            DynamicMaterialExpressiveTheme(
                seedColor = vm.seedColor ?: MaterialTheme.colorScheme.primary,
                isDark = app.hushpod.ui.theme.LocalDarkTheme.current,
                animate = true
            ) {
                SheetOverscroll {
                    Column(
                        modifier = Modifier.fillMaxHeight(0.92f)
                    ) {
                        PodcastEpisodeDetailView(
                            bundle = displayBundle,
                            parent = loadedPodcast,
                            showParentLink = false,
                            showBackButton = true,
                            onBack = {
                                scope.launch {
                                    detailSheetState.hide()
                                    detailEpisode = null
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    saveToListEpisodeId?.let { episodeId ->
        SaveToListBottomSheet(
            contentId = episodeId,
            isPodcast = false,
            onDismiss = {
                saveToListEpisodeId = null
            }
        )
    }

    if(vm.showIgnoreSeedColorDialog) AlertDialog(
        onDismissRequest = {
            vm.showIgnoreSeedColorDialog = false
        },

        icon = {
            Icon(
                Icons.Rounded.FormatColorReset,
                stringResource(R.string.dialog_artwork_not_analyzed_yet_title)
            )
        },
        title = {
            Text(stringResource(R.string.dialog_artwork_not_analyzed_yet_title))
        },
        text = {
            Text(stringResource(R.string.dialog_artwork_not_analyzed_yet_text))
        },

        dismissButton = {
            FilledTonalButton(
                onClick = {
                    vm.showIgnoreSeedColorDialog = false
                    vm.add(true)
                }
            ) {
                Text(stringResource(R.string.common_action_continue))
            }
        },

        confirmButton = {
            Button(
                onClick = {
                    vm.showIgnoreSeedColorDialog = false
                }
            ) {
                Text(stringResource(R.string.common_action_wait))
            }
        }
    )
}

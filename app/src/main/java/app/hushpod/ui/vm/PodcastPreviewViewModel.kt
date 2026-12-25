package app.hushpod.ui.vm

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hushpod.api.apple.ApplePodcastClient
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.model.PodcastPreviewModel
import app.hushpod.manager.AddPodcastResult
import app.hushpod.manager.PodcastManager
import coil3.compose.AsyncImagePainter
import coil3.toBitmap
import com.materialkolor.ktx.themeColorOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface PodcastPreviewState {
    open class Idle() : PodcastPreviewState
    open class Loading() : PodcastPreviewState
    open class Done(
        val podcast: PodcastModel
    ) : PodcastPreviewState

    open class Error(
        val reason: String
    ) : PodcastPreviewState
}

sealed interface PreviewEpisodesState {
    data object Loading : PreviewEpisodesState
    data class Loaded(
        val podcast: PodcastModel,
        val episodes: List<PodcastEpisodeModel>
    ) : PreviewEpisodesState

    data class Error(val reason: String) : PreviewEpisodesState
}

class PodcastPreviewViewModel(
    val db: AppDatabase,
    val podcastPreview: PodcastPreviewModel
) : ViewModel() {

    val podcastManager = PodcastManager(db)

    val listState = LazyListState()

    var state by mutableStateOf<PodcastPreviewState>(PodcastPreviewState.Idle())

    var episodesState by mutableStateOf<PreviewEpisodesState>(PreviewEpisodesState.Loading)

    var duplicate by mutableStateOf<PodcastModel?>(null)

    var seedColor by mutableStateOf<Color?>(null)

    var showIgnoreSeedColorDialog by mutableStateOf(false)

    init {
        viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) {
                db.podcasts().getSync(origin = podcastPreview.fetchUrl)
            }
            val isSubscribed = existing != null && withContext(Dispatchers.IO) {
                db.podcastSubscriptions().getSync(existing.origin) != null
            }
            if (isSubscribed) {
                duplicate = existing
            } else {
                loadEpisodes()
            }
        }
    }

    fun loadEpisodes() {
        viewModelScope.launch {
            episodesState = PreviewEpisodesState.Loading
            episodesState = try {
                val (podcast, episodes) = withContext(Dispatchers.IO) {
                    podcastManager.fetchPodcastFeed(podcastPreview.fetchUrl)
                }
                PreviewEpisodesState.Loaded(
                    podcast = podcast,
                    episodes = episodes.sortedByDescending { it.pubDate }
                )
            } catch (e: Exception) {
                e.printStackTrace()
                PreviewEpisodesState.Error(e.message ?: e.toString())
            }
        }
    }

    suspend fun ensureEpisodePersisted(episode: PodcastEpisodeModel) {
        val loaded = episodesState as? PreviewEpisodesState.Loaded ?: return
        withContext(Dispatchers.IO) {
            podcastManager.ensureEpisodePersistedWithoutSubscribing(
                podcast = loaded.podcast,
                episode = episode,
                seedColor = seedColor
            )
        }
    }

    fun add(
        force: Boolean = false
    ) {
        viewModelScope.launch {
            state = PodcastPreviewState.Loading()

            try {
                val loaded = episodesState as? PreviewEpisodesState.Loaded
                val result = withContext(Dispatchers.IO) {
                    if (loaded != null) {
                        podcastManager.addPodcast(
                            podcast = loaded.podcast,
                            episodes = loaded.episodes,
                            seedColor = seedColor,
                            duplicateCheck = true
                        )
                    } else {
                        podcastManager.addPodcast(
                            origin = podcastPreview.fetchUrl,
                            seedColor = seedColor
                        )
                    }
                }

                when(result) {
                    is AddPodcastResult.Duplicate ->
                        duplicate = result.duplicate

                    is AddPodcastResult.Created ->
                        state = PodcastPreviewState.Done(result.podcast)
                }
            } catch(e: Exception) {
                e.printStackTrace()
                state = PodcastPreviewState.Error(e.toString())
            }
        }
    }

    fun extractSeedColor(state: AsyncImagePainter.State.Success) {
        viewModelScope.launch(Dispatchers.IO) {
            val imageBitmap = state.result.image
                .toBitmap()
                .asImageBitmap()

            seedColor = imageBitmap.themeColorOrNull()
        }
    }

}
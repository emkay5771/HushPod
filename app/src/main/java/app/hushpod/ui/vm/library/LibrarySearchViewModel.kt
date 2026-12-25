package app.hushpod.ui.vm.library

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import app.hushpod.api.apple.ApplePodcastClient
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastModel
import app.hushpod.api.model.PodcastPreviewModel
import app.hushpod.api.podcastindex.PodcastIndexClient
import app.hushpod.ui.dialog.bottomsheet.PodcastPreviewBottomSheetState
import app.hushpod.utils.normalizeOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface LibrarySearchState {
    class Idle() : LibrarySearchState
    data class Done(
        val podcastsPager: Flow<PagingData<PodcastModel>>,
        val episodesPager: Flow<PagingData<PodcastEpisodeBundle>>
    ) : LibrarySearchState
}

sealed interface LibraryGlobalSearchState {
    data object Idle : LibraryGlobalSearchState
    data object Loading : LibraryGlobalSearchState
    data class Done(val results: List<PodcastPreviewModel>) : LibraryGlobalSearchState
}

class LibrarySearchViewModel(
    val db: AppDatabase
) : ViewModel() {

    private val appleClient = ApplePodcastClient()
    private val podcastIndexClient = PodcastIndexClient()
    private var globalJob: Job? = null

    val state = mutableStateOf<LibrarySearchState>(LibrarySearchState.Idle())
    val globalState = mutableStateOf<LibraryGlobalSearchState>(LibraryGlobalSearchState.Idle)
    val previewBottomSheetState = PodcastPreviewBottomSheetState()

    fun search(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            state.value = LibrarySearchState.Idle()
            globalState.value = LibraryGlobalSearchState.Idle
            globalJob?.cancel()
            return
        }
        state.value = LibrarySearchState.Done(
            podcastsPager = Pager(
                PagingConfig(
                    pageSize = 30,
                    enablePlaceholders = false
                )
            ) {
                db.podcasts().search(trimmed)
            }.flow,
            episodesPager = Pager(
                PagingConfig(
                    pageSize = 30,
                    enablePlaceholders = false
                )
            ) {
                db.podcastEpisodes().search(trimmed)
            }.flow
        )
    }

    fun searchGlobal(
        query: String,
        countryCode: String,
        disableAppleApi: Boolean
    ) {
        val trimmed = query.trim()
        globalJob?.cancel()
        if (trimmed.length < 2 ||
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            globalState.value = LibraryGlobalSearchState.Idle
            return
        }

        globalJob = viewModelScope.launch {
            globalState.value = LibraryGlobalSearchState.Loading
            try {
                val results = withContext(Dispatchers.IO) {
                    val subscribedOrigins = db.podcastSubscriptions().allOrigins()
                        .map { it.normalizeOrigin().lowercase() }
                        .toHashSet()
                    val raw = if (disableAppleApi) {
                        podcastIndexClient.search(trimmed)
                    } else {
                        appleClient.search.search(query = trimmed, countryCode = countryCode)
                    }
                    raw.filter { preview ->
                        preview.fetchUrl.isNotBlank() &&
                            preview.fetchUrl.normalizeOrigin().lowercase() !in subscribedOrigins
                    }.take(10)
                }
                globalState.value = LibraryGlobalSearchState.Done(results)
            } catch (_: Exception) {
                globalState.value = LibraryGlobalSearchState.Done(emptyList())
            }
        }
    }

}

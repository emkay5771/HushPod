package app.hushpod.ui.vm.importing

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.hushpod.api.db.AppDatabase
import app.hushpod.api.db.model.StationModel
import app.hushpod.api.db.model.StationScope
import app.hushpod.api.db.model.StationShowModel
import app.hushpod.api.opml.model.OpmlFile
import app.hushpod.api.opml.model.OpmlOutline
import app.hushpod.manager.DatabaseManager
import app.hushpod.manager.PodcastManager
import app.hushpod.scanner.StationPortabilityManager
import app.hushpod.utils.normalizeOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

interface State {
    object SelectFile : State
    data class InvalidFile(val reason: String) : State
    data class SelectOutlines(val file: OpmlFile, val outlines: List<OpmlOutline>) : State
    object Unpacking : State
    object Done : State
}

class OpmlImportingViewModel : ViewModel() {

    val state = mutableStateOf<State>(State.SelectFile)

    val selectedOrigins = mutableStateSetOf<String>()
    val existingOrigins = mutableStateSetOf<String>()
    val importProgress = mutableStateOf<Pair<Int, Int>?>(null)

    val detectedStationGroups = mutableStateListOf<Pair<String, List<String>>>()
    val importFoldersAsStations = mutableStateOf(true)

    fun init() {
        state.value = State.SelectFile
        importProgress.value = null
        detectedStationGroups.clear()
        importFoldersAsStations.value = true
    }

    fun selectFile(context: Context, db: AppDatabase, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val podcastOrigins = db.podcasts().allOrigins()
            val normalizedExisting = podcastOrigins.map { it.normalizeOrigin().lowercase() }.toSet()

            try {
                val xml = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    inputStream.bufferedReader().use { it.readText() }
                } ?: throw IllegalArgumentException("Unable to read OPML file")

                val file = OpmlFile.parse(xml)
                val outlines = file.body.flattenedOutlines()
                val groups = StationPortabilityManager.extractOpmlStationGroups(file.body.outlines)

                val foundExisting = HashSet<String>()
                val initialSelected = ArrayList<String>()

                outlines.forEach { outline ->
                    val url = outline.xmlUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
                    val isExisting = podcastOrigins.contains(url) ||
                        normalizedExisting.contains(url.normalizeOrigin().lowercase())
                    if (isExisting) {
                        foundExisting.add(url)
                    } else {
                        initialSelected.add(url)
                    }
                }

                withContext(Dispatchers.Main) {
                    existingOrigins.clear()
                    existingOrigins.addAll(foundExisting)
                    selectedOrigins.clear()
                    selectedOrigins.addAll(initialSelected)
                    detectedStationGroups.clear()
                    detectedStationGroups.addAll(groups)
                    importFoldersAsStations.value = groups.isNotEmpty()
                    state.value = State.SelectOutlines(file, outlines)
                }
            } catch (e: Exception) {
                e.printStackTrace()

                withContext(Dispatchers.Main) {
                    state.value = State.InvalidFile(e.toString())
                }
            }
        }
    }

    fun selectAll(outlines: List<OpmlOutline>) {
        outlines.forEach { outline ->
            val url = outline.xmlUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@forEach
            if (!existingOrigins.contains(url)) {
                selectedOrigins.add(url)
            }
        }
    }

    fun deselectAll() {
        selectedOrigins.clear()
    }

    fun add(
        context: Context,
        podcastManager: PodcastManager
    ) {
        val toImport = selectedOrigins.toList()
        val groupsToCreate = if (importFoldersAsStations.value) detectedStationGroups.toList() else emptyList()
        importProgress.value = 0 to toImport.size
        state.value = State.Unpacking

        viewModelScope.launch(Dispatchers.IO) {
            toImport.forEachIndexed { index, origin ->
                runCatching {
                    podcastManager.addPodcast(
                        origin = origin,
                        seedColor = null
                    )
                }.onFailure { it.printStackTrace() }

                withContext(Dispatchers.Main) {
                    importProgress.value = (index + 1) to toImport.size
                }
            }

            if (groupsToCreate.isNotEmpty()) {
                runCatching {
                    val db = DatabaseManager.build(context)
                    val allPods = db.podcasts().allSync()
                    val originByNormalized = HashMap<String, String>(allPods.size * 2)
                    for (pod in allPods) {
                        originByNormalized[pod.origin.normalizeOrigin().lowercase(Locale.ROOT)] = pod.origin
                        if (pod.feedUrl.isNotBlank()) {
                            originByNormalized[pod.feedUrl.normalizeOrigin().lowercase(Locale.ROOT)] = pod.origin
                        }
                    }
                    val existingNames = db.stations().getActiveStationsSync()
                        .mapTo(HashSet()) { it.station.name.trim().lowercase(Locale.ROOT) }
                    var nextOrder = db.stations().nextSortOrder()
                    val paletteHexes = listOf("#D0BCFF", "#A7F3D0", "#F7B98B", "#93C5FD", "#FCA5A5", "#C4B5FD")

                    for ((idx, pair) in groupsToCreate.withIndex()) {
                        val (groupName, urls) = pair
                        if (groupName.trim().lowercase(Locale.ROOT) in existingNames) continue
                        val resolvedOrigins = urls.mapNotNull { u ->
                            originByNormalized[u.trim().normalizeOrigin().lowercase(Locale.ROOT)]
                        }.distinct()
                        if (resolvedOrigins.isEmpty()) continue
                        val stationId = UUID.randomUUID().toString()
                        val station = StationModel(
                            id = stationId,
                            name = groupName.trim(),
                            iconId = "Coffee",
                            accentColor = paletteHexes[idx % paletteHexes.size],
                            sortOrder = nextOrder++,
                            scope = StationScope.SELECTED_SHOWS.dbValue
                        )
                        val shows = resolvedOrigins.mapIndexed { rank, origin ->
                            StationShowModel(stationId = stationId, origin = origin, priorityRank = rank)
                        }
                        db.stations().saveStationWithShows(station, shows)
                        existingNames += groupName.trim().lowercase(Locale.ROOT)
                    }
                }.onFailure { it.printStackTrace() }
            }

            withContext(Dispatchers.Main) {
                importProgress.value = null
                state.value = State.Done
            }
        }
    }
}
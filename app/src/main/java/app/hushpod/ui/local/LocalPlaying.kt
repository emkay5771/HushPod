package app.hushpod.ui.local

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.background.PlaybackStatePrefs
import app.hushpod.local.BookPlace
import app.hushpod.scanner.StationLineupItem
import app.hushpod.ui.component.DetailsList
import app.hushpod.ui.component.DetailsListItemModel
import app.hushpod.ui.formatEpisodePlayTime
import app.hushpod.ui.helper.LocalDatabase
import app.hushpod.ui.vm.MediaPlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What there is to say about a file: a podcast's show notes, feed and web page don't exist here. */
@Composable
internal fun LocalFileDetails(episode: PodcastEpisodeModel, withShow: Boolean, modifier: Modifier = Modifier) {
    val db = LocalDatabase.current
    val show = rememberLocalShow(episode.origin)
    val path by remember(episode.id) { db.localAudio().observePath(episode.id) }
        .collectAsStateWithLifecycle(initialValue = null)
    val length = formatEpisodePlayTime(LocalContext.current, episode.duration)
    val kindIcon = (show?.kindEnum ?: LocalKind.AUDIO).icon
    Column(modifier) {
        DetailsList(
            items = remember(show, path, length, episode, withShow) {
                listOfNotNull(
                    if (withShow) DetailsListItemModel(kindIcon, R.string.local_info_show, episode.podcastTitle) else null,
                    DetailsListItemModel(Icons.Rounded.AudioFile, R.string.local_info_file, path.orEmpty()),
                    DetailsListItemModel(Icons.Rounded.Folder, R.string.local_info_folder, show?.folderPath.orEmpty()),
                    DetailsListItemModel(
                        Icons.Rounded.AccessTime,
                        R.string.local_info_length,
                        if (episode.duration > 0) length else ""
                    )
                )
            }
        )
    }
}

/** The player's Details tab for a file from the phone. */
@Composable
internal fun PlayerLocalDetails(episode: PodcastEpisodeModel) {
    LocalFileDetails(episode, withShow = true, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
}

/** The book Up Next goes on with once it's empty, and the part it plays then. */
internal data class BookContinues(val book: String, val part: String)

@Composable
internal fun rememberBookContinues(playerVm: MediaPlayerViewModel): BookContinues? {
    val db = LocalDatabase.current
    val source by PlaybackStatePrefs.activeSourceFlow.collectAsStateWithLifecycle()
    val place by PlaybackStatePrefs.bookPlaceFlow.collectAsStateWithLifecycle()
    val playing = playerVm.metadataEpisodeId
    val queued = playerVm.queue.toList()
    val next by produceState<BookContinues?>(null, source, place, playing, queued) {
        // A station or playlist decides for itself what comes next.
        value = if (source != PlaybackStatePrefs.SOURCE_UP_NEXT || place == null) {
            null
        } else {
            withContext(Dispatchers.IO) { BookPlace.next(db, place, playing, queued) }
                ?.let { BookContinues(it.episode.podcastTitle, it.episode.title) }
        }
    }
    return next
}

/** "Next: The Red-Headed League", or "Finished", for a folder show in a playlist. */
@Composable
internal fun localShowNextLine(origin: String): String {
    val db = LocalDatabase.current
    val parts by remember(origin) { db.localAudio().observePartsInOrder(origin) }
        .collectAsStateWithLifecycle(initialValue = null)
    val all = parts ?: return ""
    val next = all.firstOrNull { it.playState?.played != true }
    return if (next == null) stringResource(R.string.local_finished) else stringResource(R.string.local_next, next.episode.title)
}

internal enum class LocalStationCue { SKIPPED, NEXT, TODAY_DONE, FINISHED, NOTHING }

/** What a station's editor says about a folder show in it. */
internal fun localStationCue(
    nextInLineup: Boolean,
    waitsForFiltering: Boolean,
    oneADay: Boolean,
    parts: List<PodcastEpisodeBundle>?
): LocalStationCue = when {
    waitsForFiltering -> LocalStationCue.SKIPPED
    nextInLineup -> LocalStationCue.NEXT
    parts == null -> LocalStationCue.NOTHING
    parts.none { it.playState?.played != true } -> LocalStationCue.FINISHED
    oneADay && parts.any { it.playState?.played == true } -> LocalStationCue.TODAY_DONE
    else -> LocalStationCue.NOTHING
}

@Composable
internal fun localStationCueText(
    item: StationLineupItem?,
    waitsForFiltering: Boolean,
    oneADay: Boolean,
    parts: List<PodcastEpisodeBundle>?
): String = when (localStationCue(item != null, waitsForFiltering, oneADay, parts)) {
    LocalStationCue.SKIPPED -> stringResource(R.string.local_station_skipped)
    LocalStationCue.NEXT -> stringResource(R.string.local_next, item?.bundle?.episode?.title.orEmpty())
    LocalStationCue.TODAY_DONE -> stringResource(R.string.local_station_today_done)
    LocalStationCue.FINISHED -> stringResource(R.string.local_finished)
    LocalStationCue.NOTHING -> stringResource(R.string.station_editor_cue_caught_up)
}

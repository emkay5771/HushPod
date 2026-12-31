package app.hushpod.ui.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.api.db.model.PodcastEpisodeModel
import app.hushpod.local.LocalAudio
import app.hushpod.ui.helper.LocalDatabase
import kotlinx.coroutines.flow.flowOf

internal val LocalKind.icon: ImageVector
    get() = if (this == LocalKind.AUDIOBOOK) Icons.AutoMirrored.Rounded.MenuBook else Icons.Rounded.Folder

/** What the pill on a show and in the player says. */
@Composable
internal fun LocalKind.pillLabel(): String =
    stringResource(if (this == LocalKind.AUDIOBOOK) R.string.local_kind_audiobook else R.string.local_from_phone)

/** The folder behind a show, or null for a podcast (and until the first read). Podcasts cost no query. */
@Composable
internal fun rememberLocalShow(origin: String?): LocalShowModel? {
    val db = LocalDatabase.current
    val show by remember(origin) {
        if (origin != null && LocalAudio.isLocal(origin)) db.localAudio().observeShow(origin) else flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    return show
}

@Composable
internal fun LocalKindPill(kind: LocalKind, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(kind.icon, contentDescription = null, modifier = Modifier.size(16.dp))
            Text(kind.pillLabel(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** The pill in the player, under the show's name. Nothing for podcasts. */
@Composable
internal fun PlayerLocalPill(origin: String?, small: Boolean = false) {
    val show = rememberLocalShow(origin) ?: return
    Spacer(Modifier.height(if (small) 2.dp else 8.dp))
    LocalKindPill(show.kindEnum)
}

/** The mark in the corner of a cover. */
@Composable
internal fun LocalCoverMark(origin: String, modifier: Modifier = Modifier) {
    val show = rememberLocalShow(origin) ?: return
    val label = show.kindEnum.pillLabel()
    Surface(
        modifier = modifier.semantics { contentDescription = label },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 1.dp
    ) {
        Icon(show.kindEnum.icon, contentDescription = null, modifier = Modifier.padding(5.dp).size(14.dp))
    }
}

/** "Part 2 of 11", "2 of 11" for other audio, nothing for a show with one file. */
@Composable
internal fun localPositionLabel(episode: PodcastEpisodeModel, kind: LocalKind, count: Int): String {
    val number = episode.episodeNumber ?: return ""
    return when {
        count <= 1 -> ""
        kind == LocalKind.AUDIOBOOK -> stringResource(R.string.local_part_of, number, count)
        else -> stringResource(R.string.local_file_of, number, count)
    }
}

/** The line above a file's name in lists that mix shows, where a podcast episode has its date. */
@Composable
internal fun localOverline(episode: PodcastEpisodeModel): String {
    val show = rememberLocalShow(episode.origin)
    val number = episode.episodeNumber
    return if (show?.kindEnum == LocalKind.AUDIOBOOK && number != null) {
        stringResource(R.string.local_part, number)
    } else {
        stringResource(R.string.local_from_phone)
    }
}

/** How many chapters a file has, or 0. Read once per file. */
@Composable
internal fun rememberChapterCount(episodeId: String): Int {
    val db = LocalDatabase.current
    val count by produceState(0, episodeId) {
        db.episodeChapters().observeByEpisode(episodeId).collect { value = it.size }
    }
    return count
}

@Composable
internal fun chapterCountLabel(count: Int): String = pluralStringResource(R.plurals.local_chapters, count, count)

/** Shown on a show's page while its folder can't be found. */
@Composable
internal fun LocalMissingCard(onChooseFolder: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.FolderOff, contentDescription = null)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.local_missing_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.local_missing_text), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = onChooseFolder, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.local_choose_folder))
            }
        }
    }
}

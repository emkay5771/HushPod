package app.hushpod.ui.local

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.local.BookFilter
import app.hushpod.local.BookFilterState
import app.hushpod.local.HeldQuestion
import app.hushpod.local.HeldWhy
import app.hushpod.local.PartFilter
import app.hushpod.local.StartQuestion
import app.hushpod.local.WordsUse
import app.hushpod.ui.theme.PodiumTheme

@Preview(name = "Light", widthDp = 393)
@Preview(name = "Dark", widthDp = 393, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Large text", widthDp = 393, fontScale = 1.6f)
@Preview(name = "German", widthDp = 393, locale = "de")
private annotation class FilterPreviews

private const val BOOK = "local-folder:preview"

private fun sample(state: BookFilterState, readAlong: Boolean = false) = BookFilter(
    show = LocalShowModel(
        origin = BOOK, kind = LocalKind.AUDIOBOOK.dbValue, sortOrder = "track", treeUri = "content://preview",
        documentId = "preview", folderPath = "Audiobooks", addedAt = 0, bleep = !readAlong, readAlong = readAlong
    ),
    readingAlong = readAlong,
    state = state,
    parts = (1..6).associate { "$BOOK:$it" to if (it < 3) PartFilter.DONE else PartFilter.NOT_YET },
    runningId = null,
    percent = 40
)

@FilterPreviews
@Composable
private fun BookFilterCardPreview() = PodiumTheme {
    Surface {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BookFilterCard(sample(BookFilterState.WaitingForCharger))
            BookFilterCard(sample(BookFilterState.Working(part = 2, percent = 40)))
            BookFilterCard(sample(BookFilterState.NextReady))
            BookFilterCard(sample(BookFilterState.Failed(part = 3, id = "$BOOK:3")))
            BookFilterCard(sample(BookFilterState.FilesMissing))
            BookFilterCard(sample(BookFilterState.WaitingForCharger, readAlong = true))
        }
    }
}

@FilterPreviews
@Composable
private fun BleepingContentPreview() = PodiumTheme {
    Surface { BleepingContent(sample(BookFilterState.NextReady), "$BOOK:1", false, {}, {}) }
}

@FilterPreviews
@Composable
private fun StartQuestionPreview() = PodiumTheme {
    StartQuestionDialog(StartQuestion(listOf(BOOK), WordsUse.BLEEP, LocalKind.AUDIOBOOK, false, true, true, false), {}, {})
}

@FilterPreviews
@Composable
private fun HeldQuestionPreview() = PodiumTheme {
    HeldQuestionDialog(HeldQuestion("$BOOK:3", BOOK, LocalKind.AUDIOBOOK, false, HeldWhy.ShowWaits, false), {}, {}, {}, {}, {})
}

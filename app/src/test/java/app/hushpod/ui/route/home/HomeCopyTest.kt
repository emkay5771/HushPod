package app.hushpod.ui.route.home

import app.hushpod.R
import app.hushpod.ui.component.model.episode.episodeRowStateDescription
import app.hushpod.ui.dialog.deleteConfirmationBody
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeCopyTest {

    @Test
    fun `episode row state description`() {
        assertEquals(
            listOf(R.string.common_state_played, R.string.library_text_row_state_downloaded, R.string.filter_badge_ready),
            episodeRowStateDescription(
                isPlayed = true, hasProgress = false, isInQueue = false,
                isDownloaded = true, isDownloading = false, downloadFailed = false,
                isProcessed = true, isAnalyzing = false, isPlayingNow = false
            )
        )
        assertEquals(
            listOf(R.string.library_text_in_progress, R.string.library_text_row_state_in_up_next, R.string.library_text_row_state_downloading),
            episodeRowStateDescription(
                isPlayed = false, hasProgress = true, isInQueue = true,
                isDownloaded = false, isDownloading = true, downloadFailed = false,
                isProcessed = false, isAnalyzing = false, isPlayingNow = false
            )
        )
        assertEquals(
            listOf(R.string.scanner_key_playing, R.string.library_text_row_state_filtering),
            episodeRowStateDescription(
                isPlayed = false, hasProgress = true, isInQueue = false,
                isDownloaded = false, isDownloading = false, downloadFailed = false,
                isProcessed = false, isAnalyzing = true, isPlayingNow = true
            )
        )
        assertEquals(
            listOf(R.string.library_text_row_state_unplayed),
            episodeRowStateDescription(
                isPlayed = false, hasProgress = false, isInQueue = false,
                isDownloaded = false, isDownloading = false, downloadFailed = false,
                isProcessed = false, isAnalyzing = false, isPlayingNow = false
            )
        )
    }

    @Test
    fun `delete dialog body`() {
        assertEquals("“My list” will be deleted. All data will be lost.", deleteConfirmationBody("My list", "All data will be lost."))
        assertEquals("Extra only.", deleteConfirmationBody(" ", "Extra only."))
        assertEquals("“Ep” will be deleted.", deleteConfirmationBody("Ep", ""))
    }
}

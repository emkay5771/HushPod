package app.hushpod.ui.hushcast

import app.hushpod.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FilterStepTextTest {
    @Test
    fun `each step finds its own text`() {
        mapOf(
            "Finding words (12%)" to R.string.filter_step_words,
            "Finding ads… (40%)" to R.string.filter_step_ads,
            "Starting up…" to R.string.filter_step_starting_up,
            "Starting to filter…" to R.string.filter_step_starting,
            "Queued… (3 ahead)" to R.string.filter_step_queued,
            "Saving to your library…" to R.string.filter_step_saving_library,
            "Your computer isn't connected. Filtering on this phone" to R.string.filter_step_off_phone,
        ).forEach { (saved, text) -> assertEquals(saved, text, findFilterStep(saved)?.second) }
    }

    @Test
    fun `an unknown step is shown as saved`() {
        assertNull(findFilterStep("Something else"))
    }
}

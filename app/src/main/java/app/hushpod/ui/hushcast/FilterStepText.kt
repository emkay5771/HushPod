package app.hushpod.ui.hushcast

import android.content.Context
import app.hushpod.R
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity

private val Steps: List<Pair<String, Int>> = listOf(
    "Queued" to R.string.filter_step_queued,
    "Waiting for the cloud to start" to R.string.filter_step_cloud_starting,
    "Waiting for your computer" to R.string.filter_step_computer_waiting,
    "Waiting for charger" to R.string.filter_step_charger,
    "Starting to filter" to R.string.filter_step_starting,
    "Starting up" to R.string.filter_step_starting_up,
    "Preparing download" to R.string.filter_step_preparing_download,
    "Downloading audio" to R.string.filter_step_downloading,
    "Finishing the download" to R.string.filter_step_finishing_download,
    "Checking the audio" to R.string.filter_step_preparing,
    "Preparing audio" to R.string.filter_step_preparing,
    "Reading the audio" to R.string.filter_step_reading_audio,
    "Getting ready to listen" to R.string.filter_step_listening,
    "Finding words" to R.string.filter_step_words,
    "Lining up the transcript" to R.string.filter_step_transcript,
    "Checking words against your list" to R.string.filter_step_word_list,
    "Telling speakers apart" to R.string.filter_step_speakers,
    "Reading the transcript" to R.string.filter_step_reading_transcript,
    "Finding ads" to R.string.filter_step_ads,
    "Marking the ads" to R.string.filter_step_marking_ads,
    "Writing the summary and chapters" to R.string.filter_step_summary,
    "Saving audio" to R.string.filter_step_saving_audio,
    "Saving to your phone" to R.string.filter_step_saving_phone,
    "Getting the results" to R.string.filter_step_results,
    "Saving to your library" to R.string.filter_step_saving_library,
    "Finishing up" to R.string.filter_step_finishing,
    "Trying again" to R.string.filter_step_retrying,
    "Filtering" to R.string.filter_step_filtering,
    "Ready" to R.string.filter_step_ready,
    "Words ready" to R.string.filter_badge_words,
    "Paused" to R.string.filter_step_paused,
    "Cancelled" to R.string.filter_step_cancelled,
    "Couldn't filter on your computer" to R.string.filter_step_failed_computer,
    "Couldn't filter in the cloud. No hours were used" to R.string.filter_step_failed_cloud_no_hours,
    "Couldn't filter in the cloud" to R.string.filter_step_failed_cloud,
    "Couldn't filter this episode" to R.string.filter_step_failed,
    "Couldn't find ads. Words are still muted" to R.string.filter_step_failed_ads,
    "Your computer isn't connected. Turn it on in Settings to filter this episode" to R.string.filter_step_off_settings,
    "Your computer isn't connected. This phone will filter it while charging" to R.string.filter_step_off_charging,
    "Your computer isn't connected. Filtering on this phone" to R.string.filter_step_off_phone,
    "Not enough cloud hours. Filtering on this phone" to R.string.filter_step_hours_phone,
    "Not enough cloud hours. This phone will filter it while charging" to R.string.filter_step_hours_charging,
    "Not enough cloud hours. This phone will filter it when its filter files are ready" to R.string.filter_step_hours_files,
    "Not enough cloud hours. Not filtered yet" to R.string.filter_step_hours_saved,
    "Your last cloud hours are kept. Filtered when you play it" to R.string.filter_step_hours_kept,
)

private val Place = Regex("""\((\d+) (ahead|in queue)\)""")

/**
 * A saved step in the phone's language. The steps themselves are saved in English, because the queued,
 * cancelled and ready checks read them. What follows the step (a percentage, time left, a reason) is kept.
 */
fun filterStepText(context: Context, saved: String): String {
    val (step, res) = findFilterStep(saved) ?: return saved
    val rest = saved.removePrefix(step).replace(Place) { match ->
        val place = if (match.groupValues[2] == "ahead") R.string.filter_step_ahead else R.string.filter_step_in_queue
        "(${context.getString(place, match.groupValues[1].toInt())})"
    }
    val showsReason = step != "Paused" && step != "Cancelled"
    return context.getString(res) + if (showsReason) rest else ""
}

internal fun findFilterStep(saved: String): Pair<String, Int>? = Steps.firstOrNull { saved.startsWith(it.first) }

/** What to show after a failure, or null without one. `errorMessage` itself is for the logs. */
fun filterErrorText(context: Context, status: EpisodeAnalysisStatusEntity?): String? {
    val error = status?.errorMessage?.takeIf { it.isNotBlank() } ?: return null
    return if (status.stageLabel.isBlank()) error else filterStepText(context, status.stageLabel)
}

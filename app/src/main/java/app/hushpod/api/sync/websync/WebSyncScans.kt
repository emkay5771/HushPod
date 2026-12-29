package app.hushpod.api.sync.websync

import app.hushpod.SoundChoice
import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.AdWindow
import app.hushpod.automute.dsp.BleepStyle
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.MuteWindow
import app.hushpod.automute.dsp.isAutoSkipped
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.matcher.ProfanityLevel
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Turns one scan plus this phone's filter choices into the list of moments the browser acts on. */
object WebSyncScans {
    fun segments(
        mutes: List<MuteWindow>,
        ads: List<AdWindow>,
        adPolicy: AdPolicyMode,
        skipScope: AdAutoSkipScope,
        skipClasses: Set<String>,
    ): JSONArray {
        val out = ArrayList<JSONObject>()
        mutes.filter { it.enabled && it.endMs > it.startMs }.forEach {
            out += segment(it.startMs, it.endMs, actionFor(it.actionMode), label = "", confidence = 1f)
        }
        if (adPolicy != AdPolicyMode.OFF) {
            ads.filter { it.endMs > it.startMs }.forEach {
                val skip = adPolicy == AdPolicyMode.AUTO_SKIP && it.isAutoSkipped(skipScope, skipClasses)
                out += segment(it.startMs, it.endMs, if (skip) "skip" else "mark", it.label, it.confidence)
            }
        }
        return JSONArray(out.sortedWith(compareBy({ it.getLong("start_ms") }, { it.getLong("end_ms") })))
    }

    /** What a show does differently from the general filters, or null when nothing. The browser follows it too. */
    fun showFilters(
        wordMuting: Boolean?,
        profanity: ProfanityLevel?,
        adPolicy: AdPolicyMode?,
        skipClasses: Set<String>?,
    ): JSONObject? {
        val out = JSONObject()
        if (wordMuting != null) out.put("wordMuting", wordMuting)
        if (profanity != null) out.put("profanity", profanity.name)
        if (adPolicy != null) out.put("adPolicy", adPolicy.name)
        if (skipClasses != null) out.put("adSkipClasses", JSONArray(skipClasses.sorted()))
        return out.takeIf { it.length() > 0 }
    }

    /** Where this phone's episodes are filtered. Only the cloud uses up hours, which the browser mentions. */
    fun filtersOn(mode: WorkerMode, isActive: Boolean): String = when {
        !isActive -> "phone"
        mode == WorkerMode.HUSHCAST_CLOUD -> "cloud"
        else -> "computer"
    }

    /** Which sound a "bleep" makes is sent on its own: see [soundFor]. */
    fun actionFor(mode: MuteActionMode): String = when (mode) {
        MuteActionMode.HARD_SILENCE -> "mute"
        MuteActionMode.VOLUME_DUCK -> "volume_duck"
        MuteActionMode.SAMPLE_DROP_MICRO_SKIP -> "micro_skip"
        MuteActionMode.BEEP, MuteActionMode.CUSTOM_SOUND -> "bleep"
    }

    /**
     * The sound to use for "bleep". The browser has the same ones, except sounds the person added.
     * Browsers that don't know a name play the soft tone.
     */
    fun soundFor(choice: SoundChoice): String = when (choice) {
        is SoundChoice.Pack -> choice.sound.id
        is SoundChoice.Tone -> choice.style.name.lowercase(Locale.ROOT)
        is SoundChoice.Own, is SoundChoice.Skip -> BleepStyle.SOFT.name.lowercase(Locale.ROOT)
    }

    private fun segment(startMs: Long, endMs: Long, action: String, label: String, confidence: Float): JSONObject =
        JSONObject()
            .put("start_ms", startMs)
            .put("end_ms", endMs)
            .put("action", action)
            .put("label", label)
            .put("confidence", Math.round(confidence * 100) / 100.0)
}

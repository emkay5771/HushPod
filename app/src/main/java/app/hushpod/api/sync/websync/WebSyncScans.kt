package app.hushpod.api.sync.websync

import app.hushpod.automute.dsp.AdAutoSkipScope
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.AdWindow
import app.hushpod.automute.dsp.MuteActionMode
import app.hushpod.automute.dsp.MuteWindow
import app.hushpod.automute.dsp.isAutoSkipped
import org.json.JSONArray
import org.json.JSONObject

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

    /** A custom sound lives on the phone, so the browser bleeps instead. */
    fun actionFor(mode: MuteActionMode): String = when (mode) {
        MuteActionMode.HARD_SILENCE -> "mute"
        MuteActionMode.VOLUME_DUCK -> "volume_duck"
        MuteActionMode.SAMPLE_DROP_MICRO_SKIP -> "micro_skip"
        MuteActionMode.BEEP, MuteActionMode.CUSTOM_SOUND -> "bleep"
    }

    private fun segment(startMs: Long, endMs: Long, action: String, label: String, confidence: Float): JSONObject =
        JSONObject()
            .put("start_ms", startMs)
            .put("end_ms", endMs)
            .put("action", action)
            .put("label", label)
            .put("confidence", Math.round(confidence * 100) / 100.0)
}

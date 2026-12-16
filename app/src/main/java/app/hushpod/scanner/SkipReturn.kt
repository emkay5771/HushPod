package app.hushpod.scanner

import java.time.Instant
import java.time.ZoneId

/**
 * When a station skip ends: the next start of the station's day ("Day starts at"), not when the show releases.
 * A station whose day starts at 5 PM brings back an episode skipped at 4 PM an hour later, so the UI says
 * "Skipped until 5:00 PM", not "until tomorrow". Only midnight stations say "until tomorrow".
 */
data class SkipReturn(
    /** The station's day-start hour, 0–23. */
    val hour: Int,
    /** The skip ends on a later calendar day than the one it was made on. */
    val isTomorrow: Boolean
) {
    val isMidnight: Boolean get() = hour == 0

    companion object {
        fun at(nowMs: Long, dayStartHour: Int, zoneId: ZoneId = ZoneId.systemDefault()): SkipReturn {
            val hour = dayStartHour.coerceIn(0, 23)
            // The same day boundary the lineup uses to decide which skips are still active.
            val dayStart = Instant.ofEpochMilli(StationSelectionEngine.computeDayStartCutoffMs(nowMs, hour, zoneId))
                .atZone(zoneId)
            val ends = dayStart.plusDays(1)
            val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
            return SkipReturn(hour = hour, isTomorrow = ends.toLocalDate().isAfter(today))
        }
    }
}

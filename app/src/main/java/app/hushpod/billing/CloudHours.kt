package app.hushpod.billing

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import app.hushpod.api.db.model.DownloadStarter
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.background.notification.CloudHoursNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId

private const val HOUR = 3600
private const val TOP_UP_SECONDS = 10 * HOUR

/**
 * The last cloud hours, which automatic downloads leave for what the user picks: a fifth of the plan, in whole hours.
 * With only a top-up, a fifth of that.
 */
val CloudEntitlementState.keptSeconds: Int
    get() {
        val fifth = (if (includedSeconds > 0) includedSeconds else TOP_UP_SECONDS) / 5
        return (fifth / HOUR * HOUR).coerceAtLeast(HOUR)
    }

/** Only the kept hours are left. With none left at all, [OutOfHours] takes over. */
val CloudEntitlementState.isOnLastHours: Boolean
    get() = hasActiveCloudAccess && remainingSeconds <= keptSeconds

/**
 * What used the cloud hours on this phone since the plan last renewed.
 *
 * @param period changes when the plan renews, and everything starts over.
 * @param jobs already counted, so a retry doesn't count twice.
 */
@Serializable
data class CloudHoursUse(
    val period: String = "",
    val seconds: Map<String, Int> = emptyMap(),
    val names: Map<String, String> = emptyMap(),
    val jobs: Set<String> = emptySet()
) {
    fun add(period: String, key: String, name: String?, jobId: String, seconds: Int): CloudHoursUse {
        val now = inPeriod(period)
        if (jobId in now.jobs) return now
        return now.copy(
            jobs = now.jobs + jobId,
            seconds = if (seconds > 0) now.seconds + (key to (now.seconds[key] ?: 0) + seconds) else now.seconds,
            names = if (name != null && seconds > 0) now.names + (key to name) else now.names
        )
    }

    fun inPeriod(period: String): CloudHoursUse = if (this.period == period) this else CloudHoursUse(period)

    /** Most used first. [CloudHours.OTHER] is what the server counted and this phone didn't. */
    fun rows(usedSeconds: Int): List<Pair<String, Int>> {
        val rows = seconds.toList().filter { it.second >= 60 }.sortedByDescending { it.second }
        val other = usedSeconds - seconds.values.sum()
        return if (other >= 60) rows + (CloudHours.OTHER to other) else rows
    }
}

/** Keeps automatic downloads from using up the cloud hours, and remembers where the hours went. */
object CloudHours {
    const val YOU = "you"
    const val AGAIN = "again"
    const val OTHER = "other"
    private const val SHOW = "show:"
    private const val PREFS = "cloud_hours"
    private val json = Json { ignoreUnknownKeys = true }

    /** The list of what used the hours, opened from Settings or the notification. */
    val open = MutableStateFlow(false)

    private var saved: MutableStateFlow<CloudHoursUse>? = null

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    private fun flow(context: Context): MutableStateFlow<CloudHoursUse> = saved ?: MutableStateFlow(
        prefs(context).getString("use", null)
            ?.let { runCatching { json.decodeFromString<CloudHoursUse>(it) }.getOrNull() }
            ?: CloudHoursUse()
    ).also { saved = it }

    fun use(context: Context): StateFlow<CloudHoursUse> = flow(context)

    /** A plan's own month, or the calendar month with only a top-up. */
    fun period(plan: CloudEntitlementState, nowEpochSec: Long = System.currentTimeMillis() / 1000L): String {
        val end = plan.periodEndEpochSec?.takeIf { it > nowEpochSec && plan.includedSeconds > 0 }
        if (end != null) return end.toString()
        val today = Instant.ofEpochSecond(nowEpochSec).atZone(ZoneId.systemDefault())
        return "${today.year}-${today.monthValue}"
    }

    fun keyFor(startedBy: String, origin: String): String = when {
        DownloadStarter.stationId(startedBy) != null -> startedBy
        startedBy == DownloadStarter.SHOW -> SHOW + origin
        startedBy == DownloadStarter.AGAIN -> AGAIN
        else -> YOU
    }

    fun originOf(key: String): String? = key.takeIf { it.startsWith(SHOW) }?.removePrefix(SHOW)

    @Synchronized
    fun record(context: Context, plan: CloudEntitlementState, key: String, name: String?, jobId: String, seconds: Int) {
        val flow = flow(context)
        val next = flow.value.add(period(plan), key, name, jobId, seconds)
        if (next == flow.value) return
        flow.value = next
        prefs(context).edit { putString("use", json.encodeToString(next)) }
    }

    /** True when automatic downloads should leave the cloud alone. Asks the server, since other devices use hours too. */
    suspend fun keepsLastHours(context: Context): Boolean {
        if (HushCastPrefs.getWorkerMode(context) != WorkerMode.HUSHCAST_CLOUD) return false
        val plans = HushCastBillingGraph.entitlementRepository(context)
        runCatching { plans.refreshEntitlement() }
        return plans.entitlementState.value.isOnLastHours
    }

    /** Says it once each time the plan renews. */
    fun tellOnce(context: Context, phoneReady: Boolean) {
        val plan = HushCastBillingGraph.entitlementRepository(context).entitlementState.value
        val period = period(plan)
        synchronized(this) {
            if (prefs(context).getString("told", null) == period) return
            prefs(context).edit { putString("told", period) }
        }
        CloudHoursNotification(plan, phoneReady).send(context)
    }
}

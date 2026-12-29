package app.hushpod.billing

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import app.hushpod.R
import app.hushpod.automute.desktop.CloudEntitlementState
import app.hushpod.automute.engine.DownloadAnalysisMethod
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.ModelManager
import app.hushpod.automute.engine.WorkerMode
import app.hushpod.automute.worker.ModelDownloadWorker
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.manager.DatabaseManager
import app.hushpod.manager.DownloadManager
import app.hushpod.ui.hushcast.HushCastAnalyze
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** What happens to an episode the cloud turned down because there aren't enough hours for it. */
enum class OutOfHoursStep {
    /** This phone filters it. */
    FILTER_ON_PHONE,

    /** The user chose this phone, but its filter files are still downloading. */
    WAIT_FOR_FILES,

    /** Save the audio, and let the user choose between topping up and this phone. */
    ASK,

    /** Save the audio and leave it unfiltered. */
    SAVE_ONLY,

    /** It was filtered before, so keep that. */
    KEEP_RESULTS,

    /** Nothing to save: the cloud was the only way asked for. */
    STOP;

    val savesUnfiltered: Boolean get() = this == WAIT_FOR_FILES || this == ASK || this == SAVE_ONLY
}

/**
 * @param isAuto nobody is waiting for this one: an automatic download or a refresh of old results.
 * @param cloudOnly the cloud was asked for by name, not just as the first choice.
 */
fun outOfHoursStep(
    isAuto: Boolean,
    cloudOnly: Boolean,
    alreadyFiltered: Boolean,
    usePhone: Boolean,
    phoneReady: Boolean,
    hasPlan: Boolean,
): OutOfHoursStep = when {
    alreadyFiltered -> OutOfHoursStep.KEEP_RESULTS
    isAuto && cloudOnly -> OutOfHoursStep.STOP
    phoneReady && (usePhone || isAuto) -> OutOfHoursStep.FILTER_ON_PHONE
    hasPlan -> if (usePhone) OutOfHoursStep.WAIT_FOR_FILES else OutOfHoursStep.ASK
    cloudOnly -> OutOfHoursStep.STOP
    phoneReady -> OutOfHoursStep.FILTER_ON_PHONE
    else -> OutOfHoursStep.SAVE_ONLY
}

/**
 * @param waiting episodes saved without filtering, until the user chooses or has hours again.
 * @param secondsLeft cloud time left when the last one was turned down.
 * @param open the choice should be on screen.
 * @param keepsFiltering the last one keeps its earlier filtering, so this phone isn't offered.
 * @param quiet the user said "Not now": downloads don't bring the choice back before there are new hours.
 */
data class OutOfHoursState(
    val waiting: Set<String> = emptySet(),
    val secondsLeft: Int = 0,
    val open: Boolean = false,
    val keepsFiltering: Boolean = false,
    val quiet: Boolean = false,
) {
    /** @param asked the user asked to filter this one, rather than just downloading it. */
    fun turnedDown(episodeId: String, secondsLeft: Int, step: OutOfHoursStep, asked: Boolean): OutOfHoursState = when (step) {
        OutOfHoursStep.ASK -> if (quiet && !asked) {
            this
        } else {
            copy(waiting = waiting + episodeId, secondsLeft = secondsLeft, open = true, keepsFiltering = false)
        }
        OutOfHoursStep.WAIT_FOR_FILES -> copy(waiting = waiting + episodeId, secondsLeft = secondsLeft)
        OutOfHoursStep.KEEP_RESULTS -> if (asked && !open) {
            copy(secondsLeft = secondsLeft, open = true, keepsFiltering = true)
        } else {
            this
        }
        else -> this
    }

    fun notNow(): OutOfHoursState = copy(waiting = emptySet(), open = false, quiet = true)

    fun hasNewHours(plan: CloudEntitlementState): Boolean = this != OutOfHoursState() &&
        plan.hasActiveCloudAccess && plan.remainingSeconds > secondsLeft
}

/** Keeps track of the episodes the cloud turned down, and starts them once there's a way to filter them. */
object OutOfHours {
    private const val PREFS = "out_of_cloud_hours"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saved: MutableStateFlow<OutOfHoursState>? = null
    private var started = false

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    private fun flow(context: Context): MutableStateFlow<OutOfHoursState> = saved ?: prefs(context).let {
        MutableStateFlow(
            OutOfHoursState(
                waiting = it.getStringSet("waiting", emptySet()).orEmpty().toSet(),
                secondsLeft = it.getInt("seconds_left", 0),
                open = it.getBoolean("open", false),
                keepsFiltering = it.getBoolean("keeps_filtering", false),
                quiet = it.getBoolean("quiet", false),
            )
        )
    }.also { saved = it }

    fun state(context: Context): StateFlow<OutOfHoursState> = flow(context)

    @Synchronized
    private fun update(context: Context, change: (OutOfHoursState) -> OutOfHoursState): OutOfHoursState {
        val flow = flow(context)
        val before = flow.value
        val next = change(before)
        flow.value = next
        prefs(context).edit {
            putStringSet("waiting", next.waiting)
            putInt("seconds_left", next.secondsLeft)
            putBoolean("open", next.open)
            putBoolean("keeps_filtering", next.keepsFiltering)
            putBoolean("quiet", next.quiet)
        }
        return before
    }

    /** Returns what really happens next: the user may have chosen while the episode was downloading. */
    fun turnedDown(context: Context, episodeId: String, secondsLeft: Int, step: OutOfHoursStep, asked: Boolean): OutOfHoursStep {
        val app = context.applicationContext
        val now = if (step == OutOfHoursStep.ASK && HushCastPrefs.isPhoneWhenOutOfHours(app)) OutOfHoursStep.WAIT_FOR_FILES else step
        update(app) { it.turnedDown(episodeId, secondsLeft, now, asked) }
        if (now == OutOfHoursStep.WAIT_FOR_FILES) usePhone(app)
        val dropped = now == OutOfHoursStep.ASK && episodeId !in flow(app).value.waiting
        return if (dropped) OutOfHoursStep.SAVE_ONLY else now
    }

    fun notNow(context: Context) {
        update(context) { it.notNow() }
    }

    /** Closes the choice while the user is topping up. What's waiting starts when the hours arrive. */
    fun close(context: Context) {
        update(context) { it.copy(open = false) }
    }

    /** From now on, this phone filters whenever there aren't enough hours. Gets its files if they're missing. */
    fun usePhone(context: Context, enabled: Boolean = true) {
        val app = context.applicationContext
        HushCastPrefs.setPhoneWhenOutOfHours(app, enabled)
        if (!enabled) return
        update(app) { it.copy(open = false) }
        if (ModelManager(app).areWordMuteModelsReady()) {
            scope.launch { filterWaitingOnPhone(app) }
        } else {
            ModelDownloadWorker.enqueue(app, policy = ExistingWorkPolicy.KEEP)
        }
    }

    /** Watches for new hours and for the filter files. Safe to call more than once. */
    @Synchronized
    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            HushCastBillingGraph.entitlementRepository(app).entitlementState.collect { plan ->
                if (!flow(app).value.hasNewHours(plan)) return@collect
                val before = update(app) { OutOfHoursState() }
                if (HushCastPrefs.getWorkerMode(app) != WorkerMode.HUSHCAST_CLOUD) return@collect
                before.waiting.forEach { id ->
                    runCatching { HushCastAnalyze.start(app, DatabaseManager.build(app), id, HushCastEngineBridge.defaultActionMode) }
                }
            }
        }
        scope.launch {
            val gettingFiles = WorkManager.getInstance(app)
                .getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME)
                .map { works -> works.any { !it.state.isFinished } }
            combine(gettingFiles, HushCastPrefs.phoneWhenOutOfHoursFlow(app)) { busy, usePhone -> !busy && usePhone }
                .distinctUntilChanged()
                .collect { ready ->
                    if (ready && ModelManager(app).areWordMuteModelsReady()) filterWaitingOnPhone(app)
                }
        }
    }

    /** The month may have renewed while the app was closed. */
    suspend fun onAppOpened(context: Context) {
        if (flow(context).value == OutOfHoursState()) return
        runCatching { HushCastBillingGraph.entitlementRepository(context).refreshEntitlement() }
    }

    private suspend fun filterWaitingOnPhone(app: Context) {
        val waiting = update(app) { it.copy(waiting = emptySet()) }.waiting
        val db = DatabaseManager.build(app)
        waiting.forEach { id ->
            runCatching {
                val outcome = HushCastAnalyze.start(
                    context = app,
                    db = db,
                    episodeId = id,
                    actionMode = HushCastEngineBridge.defaultActionMode,
                    onThisPhone = true,
                    note = app.getString(R.string.hours_out_note_phone),
                )
                if (outcome == HushCastAnalyze.Outcome.NEEDS_DOWNLOAD) {
                    DownloadManager.downloadEpisode(app, db, id, downloadMethod = DownloadAnalysisMethod.ON_DEVICE)
                }
            }
        }
    }
}

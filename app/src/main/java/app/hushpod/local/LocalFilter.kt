package app.hushpod.local

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.hushpod.R
import app.hushpod.api.db.model.LocalKind
import app.hushpod.api.db.model.LocalShowModel
import app.hushpod.api.db.model.PodcastEpisodeBundle
import app.hushpod.automute.dsp.ReadinessBadge
import app.hushpod.automute.engine.HushCastPrefs
import app.hushpod.automute.engine.ModelManager
import app.hushpod.automute.pipeline.AutoMuteAnalyzer
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.automute.worker.EpisodeAnalysisWorker
import app.hushpod.automute.worker.ModelDownloadWorker
import app.hushpod.background.HushCastEngineBridge
import app.hushpod.background.worker.PodcastEpisodeDownloadWorker
import app.hushpod.billing.HushCastBillingGraph
import app.hushpod.billing.HushCastCloudFeature
import app.hushpod.manager.DatabaseManager
import app.hushpod.scanner.LineupRefreshBus
import app.hushpod.ui.helper.AppMessages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the listener is turning on. */
enum class WordsUse { BLEEP, READ_ALONG }

/** Asked before a book's words are looked for, when it would use the battery or something has to be downloaded first. */
data class StartQuestion(
    val origins: List<String>,
    val use: WordsUse,
    val kind: LocalKind,
    /** Every part was asked for. */
    val allParts: Boolean,
    /** The phone isn't charging, and HushPod isn't set to wait for that everywhere. */
    val onBattery: Boolean,
    val filesMissing: Boolean,
    /** One of these is playing right now. */
    val playing: Boolean
)

/** Why a part can't play with bleeps yet. */
sealed interface HeldWhy {
    data object FilesDownloading : HeldWhy
    data object FilesMissing : HeldWhy
    data object ShowWaits : HeldWhy
    data object AppWaits : HeldWhy
    data object Stopped : HeldWhy
    data object Failed : HeldWhy
    data class Minutes(val minutes: Int) : HeldWhy
    data object NotYet : HeldWhy
}

data class HeldQuestion(
    val episodeId: String,
    val origin: String,
    val kind: LocalKind,
    val oneFile: Boolean,
    val why: HeldWhy,
    /** The listener jumped past what's filtered. */
    val skippedAhead: Boolean
)

/** Everything the screens show about one show's words. */
data class BookFilter(
    val show: LocalShowModel,
    val readingAlong: Boolean,
    val state: BookFilterState,
    val parts: Map<String, PartFilter>,
    val runningId: String?,
    val percent: Int
) {
    /** Its words are only for reading along, so nothing is bleeped. */
    val readingOnly: Boolean get() = readingAlong && !show.bleep
    val on: Boolean get() = readingAlong || show.bleep
}

/**
 * Finds the words in audiobooks and other files from the phone, always on this phone. [LocalFilterPlan] decides what's
 * next; this keeps WorkManager's queue the same as that, and answers what the screens ask.
 */
object LocalFilter {
    private const val TAG = "LocalFilter"
    const val WORD_FILES_MB = 110

    /** Less than this and it's quicker to wait than to answer a question. */
    private const val ASK_FROM_MS = 240_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private data class NowPlaying(val episodeId: String, val isPlaying: Boolean)

    private val nowPlaying = MutableStateFlow<NowPlaying?>(null)

    /** The show the phone is on. */
    private val workingOn = MutableStateFlow<String?>(null)

    private val _starting = MutableStateFlow<StartQuestion?>(null)
    val starting: StateFlow<StartQuestion?> = _starting.asStateFlow()

    private val _held = MutableStateFlow<HeldQuestion?>(null)
    val held: StateFlow<HeldQuestion?> = _held.asStateFlow()

    /** Playing as recorded only until its words are ready, because filtering was turned on while it played. */
    private val _originalUntilReady = MutableStateFlow<String?>(null)
    val originalUntilReady: StateFlow<String?> = _originalUntilReady.asStateFlow()

    /** Milliseconds of audio filtered in a millisecond, once that's known on this phone. */
    @Volatile
    private var speed: Double? = null

    /** Called once, when the app starts. */
    fun start(context: Context) {
        val app = context.applicationContext
        EpisodeAnalysisWorker.onEpisodeEnded = { _, episodeId -> if (LocalAudio.isLocal(episodeId)) partEnded(app, episodeId) }
        ModelDownloadWorker.onFilesReady = { syncNow(app) }
        sync(app)
        scope.launch { HushCastPrefs.analyzeOnlyWhileChargingFlow(app).drop(1).collect { syncNow(app) } }
        scope.launch { canReadAlongFlow(app).drop(1).collect { syncNow(app) } }
        scope.launch { measureSpeed() }
        scope.launch { held.collect { if (it == null) HeldNotice.cancel(app) } }
    }

    /** Reading along comes with Plus. */
    fun canReadAlong(context: Context): Boolean =
        if (!HushCastCloudFeature.enabled) !HushCastCloudFeature.locksExtras
        else HushCastBillingGraph.entitlementRepository(context).entitlementState.value.hasPlan

    fun canReadAlongFlow(context: Context): Flow<Boolean> =
        if (!HushCastCloudFeature.enabled) MutableStateFlow(!HushCastCloudFeature.locksExtras)
        else HushCastBillingGraph.entitlementRepository(context).entitlementState.map { it.hasPlan }.distinctUntilChanged()

    fun sync(context: Context) {
        val app = context.applicationContext
        scope.launch { syncNow(app) }
    }

    /** Puts the right files in WorkManager's queue and takes the others out. Safe to call at any time. */
    suspend fun syncNow(context: Context) = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                update(context.applicationContext)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't update what's being filtered", e)
            }
        }
    }

    private suspend fun update(app: Context) {
        val db = DatabaseManager.build(app)
        val everyShow = db.localAudio().allShows()
        if (everyShow.isEmpty() && workingOn.value == null) return
        val dao = AutoMuteDatabase.getInstance(app).dao()
        val reading = canReadAlong(app)
        val statuses = dao.getFolderFileStatuses().associateBy { it.episodeId }
        val appWaits = HushCastPrefs.isAnalyzeOnlyWhileCharging(app)
        val charging = isCharging(app)
        val shows = everyShow.filter { !it.missing && (it.bleep || (it.readAlong && reading)) }
            .map { it to db.localAudio().partsInOrder(it.origin) }
            .sortedWith(
                compareByDescending<Pair<LocalShowModel, List<PodcastEpisodeBundle>>> { (show, _) -> isPlaying(show.origin) }
                    .thenByDescending { (show, _) -> show.startedNow }
                    .thenByDescending { (_, parts) -> parts.maxOfOrNull { it.playState?.lastUpdate ?: 0L } ?: 0L }
                    .thenByDescending { (show, _) -> show.addedAt }
            )
        val wanted = shows.map { (show, parts) -> filterShow(show, parts, statuses, emptySet(), appWaits) }

        // "Filter now" was for these parts only.
        for ((show, plan) in shows.map { it.first }.zip(wanted)) {
            if (show.startedNow && LocalFilterPlan.remaining(plan).isEmpty()) {
                save(app, show.copy(startedNow = false, allParts = show.chargingOnly || appWaits))
            }
        }

        val jobs = if (ModelManager(app).areWordMuteModelsReady()) LocalFilterPlan.jobs(wanted, charging) else null
        workingOn.value = jobs?.origin

        EpisodeAnalysisWorker.awaitQueue()
        val queued = queued(app)
        val done = statuses.values.filter { it.toFilter(false) == PartFilter.DONE }.mapTo(HashSet()) { it.episodeId }
        for (id in queued.keys) {
            // One that's done is only finishing up.
            if (id !in jobs?.ids.orEmpty() && id !in done) EpisodeAnalysisWorker.makeWay(app, id)
        }
        if (jobs == null) return
        val show = shows.first { it.first.origin == jobs.origin }
        for ((i, id) in jobs.ids.withIndex()) {
            if (queued[id]?.let { LocalFilterPlan.stays(id, jobs, it) } == true) continue
            if (id in queued) EpisodeAnalysisWorker.makeWay(app, id)
            val part = show.second.first { it.episode.id == id }.episode
            val size = db.localAudio().sizeOf(id) ?: continue
            EpisodeAnalysisWorker.enqueueAnalyzeNow(
                context = app,
                episodeId = id,
                audioPath = part.audioUrl,
                knownSha256 = LocalAudio.filterKey(id, size),
                quickMode = true,
                actionMode = HushCastEngineBridge.defaultActionMode,
                episodeTitle = if (part.title.contains(part.podcastTitle, ignoreCase = true)) part.title
                else "${part.podcastTitle}: ${part.title}",
                note = app.getString(if (show.first.bleep) R.string.local_filter_filtering else R.string.local_filter_getting_words),
                chargingOnly = jobs.chargingOnly,
                after = jobs.ids.getOrNull(i - 1)
            )
        }
    }

    /** The folder files in WorkManager's queue. */
    private fun queued(app: Context): Map<String, QueuedPart> =
        WorkManager.getInstance(app).getWorkInfosByTag(EpisodeAnalysisWorker.ANALYSIS_QUEUE_NAME).get()
            .filter { !it.state.isFinished }
            .mapNotNull { info -> info.folderFileId()?.let { it to info.asQueued() } }
            .toMap()

    private fun WorkInfo.asQueued() = QueuedPart(
        chargingOnly = constraints.requiresCharging(),
        after = tags.firstOrNull { it.startsWith(EpisodeAnalysisWorker.AFTER_TAG_PREFIX) }
            ?.removePrefix(EpisodeAnalysisWorker.AFTER_TAG_PREFIX)
    )

    private fun WorkInfo.folderFileId(): String? =
        tags.firstOrNull { it.startsWith("episode:") }?.removePrefix("episode:")?.takeIf { LocalAudio.isLocal(it) }

    private fun filterShow(
        show: LocalShowModel,
        parts: List<PodcastEpisodeBundle>,
        statuses: Map<String, EpisodeAnalysisStatusEntity>,
        running: Set<String>,
        appWaits: Boolean
    ) = FilterShow(
        origin = show.origin,
        parts = parts.mapIndexed { i, part ->
            FilterPart(
                id = part.episode.id,
                number = part.episode.episodeNumber ?: (i + 1),
                played = part.playState?.played == true,
                filter = statuses[part.episode.id].toFilter(part.episode.id in running)
            )
        },
        currentId = nowPlaying.value?.episodeId?.takeIf { id -> parts.any { it.episode.id == id } }
            ?: BookPlace.resume(parts)?.episode?.id,
        allParts = show.allParts,
        waits = !show.startedNow && (appWaits || show.chargingOnly)
    )

    private fun EpisodeAnalysisStatusEntity?.toFilter(running: Boolean): PartFilter = when {
        this == null -> PartFilter.NOT_YET
        badge == ReadinessBadge.WORD_MUTE_READY.name || badge == ReadinessBadge.READY.name -> PartFilter.DONE
        !errorMessage.isNullOrBlank() -> PartFilter.FAILED
        running -> PartFilter.RUNNING
        EpisodeAnalysisWorker.isHeldByUserCancel(this) -> PartFilter.STOPPED
        else -> PartFilter.NOT_YET
    }

    private suspend fun partEnded(app: Context, episodeId: String) {
        syncNow(app)
        LineupRefreshBus.invalidate()
        val db = DatabaseManager.build(app)
        val origin = db.podcastEpisodes().getSyncNullable(episodeId)?.episode?.origin ?: return
        val show = db.localAudio().getShow(origin) ?: return
        val parts = db.localAudio().partsInOrder(origin)
        val statuses = AutoMuteDatabase.getInstance(app).dao().getFolderFileStatuses().associateBy { it.episodeId }
        if (show.allParts && show.wantsWords && parts.all { statuses[it.episode.id].toFilter(false) == PartFilter.DONE }) {
            tellReady(app, origin, parts.first().episode.podcastTitle)
        }
    }

    private fun tellReady(app: Context, origin: String, title: String) {
        PodcastEpisodeDownloadWorker.ensureNotificationChannels(app)
        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
            PendingIntent.getActivity(
                app, origin.hashCode(), it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val notification = NotificationCompat.Builder(app, PodcastEpisodeDownloadWorker.DOWNLOAD_COMPLETE_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(app.getString(R.string.filter_notification_ready))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        app.getSystemService(NotificationManager::class.java)
            ?.notify(58000 + (origin.hashCode() and 0x3FFF), notification)
    }

    // ---- Playback ----

    /** What's in the player now: its book goes first. */
    fun onPlaying(context: Context, episodeId: String?, isPlaying: Boolean) {
        val next = episodeId?.takeIf { LocalAudio.isLocal(it) }?.let { NowPlaying(it, isPlaying) }
        val before = nowPlaying.value
        if (next == before) return
        nowPlaying.value = next
        if (isPlaying) _held.value = null
        if (next?.episodeId != before?.episodeId) {
            _originalUntilReady.value = null
            _held.value = null
            sync(context)
        }
    }

    private fun isPlaying(origin: String) = nowPlaying.value?.episodeId?.startsWith("$origin:") == true

    /** Back to bleeps: the part playing as recorded has its words now. */
    fun wordsCaughtUp(episodeId: String) {
        if (_originalUntilReady.compareAndSet(episodeId, null)) setOriginal(episodeId, false)
    }

    /** "Original audio for this part" and "Play without bleeps". Over when another part starts. */
    fun setOriginal(episodeId: String, original: Boolean) {
        _originalUntilReady.compareAndSet(episodeId, null)
        _held.value = null
        HushCastEngineBridge.updateEpisodeAudioOverride(episodeId) {
            it.copy(wordMutingEnabled = if (original) false else null)
        }
    }

    /** How far a file got before the app was restarted. */
    suspend fun restoreProgress(context: Context, episodeId: String) {
        if (episodeId in AutoMuteAnalyzer.processedUpToMsByEpisode.value) return
        val size = DatabaseManager.build(context).localAudio().sizeOf(episodeId) ?: return
        AutoMuteAnalyzer.restoreProcessedUpTo(
            AutoMuteDatabase.getInstance(context).dao(), episodeId, LocalAudio.filterKey(episodeId, size)
        )
    }

    /**
     * The player stopped where the words aren't ready. Asks what to do, unless it's a matter of moments.
     * @return the question, if there is one.
     */
    suspend fun onHeld(
        context: Context,
        episodeId: String,
        positionMs: Long,
        skippedAhead: Boolean
    ): HeldQuestion? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val db = DatabaseManager.build(app)
        val episode = db.podcastEpisodes().getSyncNullable(episodeId)?.episode ?: return@withContext null
        val origin = episode.origin
        val show = db.localAudio().getShow(origin) ?: return@withContext null
        val status = AutoMuteDatabase.getInstance(app).dao().getStatus(episodeId).toFilter(false)
        val filteredMs = AutoMuteAnalyzer.processedUpToMsByEpisode.value[episodeId] ?: 0L
        val waits = !show.startedNow && !isCharging(app)
        val why = when {
            status == PartFilter.FAILED -> HeldWhy.Failed
            !ModelManager(app).areWordMuteModelsReady() ->
                if (isDownloading(app)) HeldWhy.FilesDownloading else HeldWhy.FilesMissing
            status == PartFilter.STOPPED -> HeldWhy.Stopped
            waits && HushCastPrefs.isAnalyzeOnlyWhileCharging(app) -> HeldWhy.AppWaits
            waits && show.chargingOnly -> HeldWhy.ShowWaits
            positionMs - filteredMs < ASK_FROM_MS -> null
            else -> LocalFilterPlan.minutesUntil(positionMs, filteredMs, speed)?.let(HeldWhy::Minutes) ?: HeldWhy.NotYet
        }
        val question = why?.let {
            HeldQuestion(
                episodeId = episodeId,
                origin = origin,
                kind = show.kindEnum,
                oneFile = db.localAudio().getFiles(origin).size == 1,
                why = it,
                skippedAhead = skippedAhead
            )
        }
        _held.value = question
        if (question != null) HeldNotice.show(app, question, episode.podcastTitle)
        question
    }

    fun dismissHeld() {
        _held.value = null
    }

    // ---- Switches and buttons ----

    fun turnOn(context: Context, origins: List<String>, use: WordsUse, allParts: Boolean = false) = change(context) { app ->
        val db = DatabaseManager.build(app)
        val shows = origins.mapNotNull { db.localAudio().getShow(it) }
        if (shows.isEmpty()) return@change
        val statuses = AutoMuteDatabase.getInstance(app).dao().getFolderFileStatuses().associateBy { it.episodeId }
        val allDone = shows.all { show ->
            db.localAudio().getFiles(show.origin).all { statuses[it.episodeId].toFilter(false) == PartFilter.DONE }
        }
        val reading = canReadAlong(app)
        val already = !allParts && shows.all { it.bleep || (it.readAlong && reading) }
        if (allDone || already) {
            for (show in shows) {
                if (use == WordsUse.BLEEP) keepPlaying(app, show.origin)
                save(app, show.with(use, true))
            }
            LineupRefreshBus.invalidate()
            return@change
        }
        val charging = isCharging(app)
        val question = StartQuestion(
            origins = shows.map { it.origin },
            use = use,
            kind = shows.first().kindEnum,
            allParts = allParts,
            onBattery = !charging && !HushCastPrefs.isAnalyzeOnlyWhileCharging(app),
            filesMissing = !ModelManager(app).areWordMuteModelsReady() && !isDownloading(app),
            playing = use == WordsUse.BLEEP && nowPlaying.value?.isPlaying == true && shows.any { isPlaying(it.origin) }
        )
        if (question.onBattery || question.filesMissing) _starting.value = question
        else begin(app, question, waitForCharger = charging)
    }

    fun cancelStart() {
        _starting.value = null
    }

    /** @param waitForCharger what was chosen; without that choice, a phone that's charging goes on only while it is. */
    fun answerStart(context: Context, question: StartQuestion, waitForCharger: Boolean) {
        _starting.value = null
        change(context) { app -> begin(app, question, if (question.onBattery) waitForCharger else isCharging(app)) }
        if (question.onBattery && waitForCharger) {
            AppMessages.show(context.getString(R.string.local_filter_toast_waiting))
        }
    }

    private suspend fun begin(app: Context, question: StartQuestion, waitForCharger: Boolean) {
        val db = DatabaseManager.build(app)
        val appWaits = HushCastPrefs.isAnalyzeOnlyWhileCharging(app)
        for (origin in question.origins) {
            val show = db.localAudio().getShow(origin) ?: continue
            if (question.use == WordsUse.BLEEP) keepPlaying(app, origin)
            save(
                app,
                show.with(question.use, true).copy(
                    chargingOnly = if (appWaits && !waitForCharger) show.chargingOnly else waitForCharger,
                    // The whole book is only a question of battery, and then there's no hurry.
                    allParts = question.allParts || waitForCharger || appWaits,
                    startedNow = false
                )
            )
        }
        if (question.filesMissing) getFiles(app)
        LineupRefreshBus.invalidate()
    }

    /** Turning bleeps on doesn't stop what's playing: this part goes on as recorded until its words are ready. */
    private suspend fun keepPlaying(app: Context, origin: String) {
        val now = nowPlaying.value?.takeIf { it.isPlaying && isPlaying(origin) } ?: return
        if (AutoMuteDatabase.getInstance(app).dao().getStatus(now.episodeId).toFilter(false) == PartFilter.DONE) return
        setOriginal(now.episodeId, true)
        _originalUntilReady.value = now.episodeId
    }

    fun turnOff(context: Context, origin: String, use: WordsUse) = change(context) { app ->
        val show = DatabaseManager.build(app).localAudio().getShow(origin) ?: return@change
        val next = show.with(use, false)
        save(app, if (next.wantsWords) next else next.copy(chargingOnly = false, allParts = false, startedNow = false))
        nowPlaying.value?.episodeId?.takeIf { use == WordsUse.BLEEP && isPlaying(origin) }?.let { setOriginal(it, false) }
        LineupRefreshBus.invalidate()
    }

    fun setChargingOnly(context: Context, origin: String, on: Boolean) = change(context) { app ->
        val show = DatabaseManager.build(app).localAudio().getShow(origin) ?: return@change
        save(app, show.copy(chargingOnly = on, allParts = on, startedNow = false))
    }

    /** This once, without waiting for the charger. The settings stay as they are. */
    fun filterNow(context: Context, origin: String) = change(context) { app ->
        _held.value = null
        val db = DatabaseManager.build(app)
        val show = db.localAudio().getShow(origin) ?: return@change
        val waits = (show.chargingOnly || HushCastPrefs.isAnalyzeOnlyWhileCharging(app)) && !isCharging(app)
        if (waits) save(app, show.copy(startedNow = true, allParts = false))
        val dao = AutoMuteDatabase.getInstance(app).dao()
        for (status in dao.getFolderFileStatuses()) {
            if (status.episodeId.startsWith("$origin:") && status.toFilter(false) == PartFilter.STOPPED) restart(app, status)
        }
        if (!ModelManager(app).areWordMuteModelsReady()) getFiles(app)
    }

    fun filterAll(context: Context, origin: String) = change(context) { app ->
        val show = DatabaseManager.build(app).localAudio().getShow(origin) ?: return@change
        if (isCharging(app) || HushCastPrefs.isAnalyzeOnlyWhileCharging(app)) {
            save(app, show.copy(allParts = true))
            AppMessages.show(
                app.getString(if (show.bleep) R.string.local_filter_toast_all else R.string.local_filter_toast_words)
            )
        } else {
            turnOn(app, listOf(origin), if (show.bleep) WordsUse.BLEEP else WordsUse.READ_ALONG, allParts = true)
        }
    }

    fun tryAgain(context: Context, episodeId: String) = change(context) { app ->
        _held.value = null
        AutoMuteDatabase.getInstance(app).dao().getStatus(episodeId)?.let { restart(app, it) }
    }

    fun downloadFiles(context: Context) = change(context) { app ->
        _held.value = null
        getFiles(app)
    }

    private suspend fun restart(app: Context, status: EpisodeAnalysisStatusEntity) {
        if (status.toFilter(false) == PartFilter.DONE) return
        AutoMuteDatabase.getInstance(app).dao().upsertStatus(
            status.copy(badge = ReadinessBadge.NOT_PROCESSED.name, stageLabel = "", errorMessage = null, progressPercent = 0)
        )
    }

    private fun getFiles(app: Context) =
        ModelDownloadWorker.enqueue(app, includeAdModels = false, policy = ExistingWorkPolicy.KEEP)

    private fun change(context: Context, block: suspend (Context) -> Unit) {
        val app = context.applicationContext
        scope.launch {
            try {
                block(app)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't change what's being filtered", e)
            }
            syncNow(app)
        }
    }

    private fun LocalShowModel.with(use: WordsUse, on: Boolean) =
        if (use == WordsUse.BLEEP) copy(bleep = on) else copy(readAlong = on)

    private suspend fun save(app: Context, show: LocalShowModel) = DatabaseManager.build(app).localAudio().setFiltering(
        origin = show.origin,
        bleep = show.bleep,
        readAlong = show.readAlong,
        chargingOnly = show.chargingOnly,
        allParts = show.allParts,
        startedNow = show.startedNow
    )

    /** The files are gone or changed, and what was found in them with them. */
    suspend fun forget(context: Context, files: List<Pair<String, Long>>) {
        if (files.isEmpty()) return
        val dao = AutoMuteDatabase.getInstance(context).dao()
        for ((episodeId, size) in files) {
            EpisodeAnalysisWorker.makeWay(context, episodeId)
            dao.clearAnalysisForEpisode(episodeId)
            dao.deleteStatusByEpisode(episodeId)
            dao.deleteAllCheckpointsForSha(LocalAudio.filterKey(episodeId, size))
            AutoMuteAnalyzer.forgetProcessed(episodeId)
        }
    }

    // ---- What the screens show ----

    fun observe(context: Context, origin: String): Flow<BookFilter?> {
        val app = context.applicationContext
        val db = DatabaseManager.build(app)
        val wm = WorkManager.getInstance(app)
        val content = combine(
            db.localAudio().observeShow(origin),
            db.localAudio().observePartsInOrder(origin),
            AutoMuteDatabase.getInstance(app).dao().observeStatusesOfShow(origin)
        ) { show, parts, statuses -> Triple(show, parts, statuses) }
        val work = combine(
            wm.getWorkInfosByTagFlow(EpisodeAnalysisWorker.ANALYSIS_QUEUE_NAME).map { infos ->
                infos.filter { it.state == WorkInfo.State.RUNNING }.mapNotNullTo(HashSet()) { it.folderFileId() }
            }.distinctUntilChanged(),
            wm.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.UNIQUE_NAME).map { it.firstOrNull() }
        ) { running, download -> running to download }
        val phone = combine(chargingFlow(app), HushCastPrefs.analyzeOnlyWhileChargingFlow(app)) { a, b -> a to b }
        val turn = combine(workingOn, nowPlaying) { origin, _ -> origin }
        return combine(content, work, phone, canReadAlongFlow(app), turn) { (show, parts, statuses), (running, download), (charging, appWaits), hasPlus, on ->
            if (show == null) return@combine null
            val byId = statuses.associateBy { it.episodeId }
            // The phone runs one at a time, and the others in line count as running for WorkManager.
            val runningId = parts.map { it.episode.id }.firstOrNull {
                it in running && byId[it]?.badge == ReadinessBadge.ANALYZING.name
            }
            val plan = filterShow(show, parts, byId, setOfNotNull(runningId), appWaits)
            val percent = runningId?.let { LocalFilterPlan.percent(byId[it]?.progressPercent ?: 0) } ?: 0
            BookFilter(
                show = show,
                readingAlong = show.readAlong && hasPlus,
                state = LocalFilterPlan.state(plan, filesState(app, download), percent, charging, on != null && on != origin),
                parts = plan.parts.associate { it.id to it.filter },
                runningId = runningId,
                percent = percent
            )
        }.conflate().distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    private fun filesState(app: Context, download: WorkInfo?): BookFilterState? {
        val models = ModelManager(app)
        return when {
            models.areWordMuteModelsReady() -> null
            download?.state == WorkInfo.State.RUNNING -> {
                val before = if (models.areAdModelsReady()) models.totalDownloadedBytes() else 0L
                val bytes = download.progress.getLong(ModelDownloadWorker.KEY_BYTES_DONE, 0L) - before
                BookFilterState.Downloading((bytes / 1_000_000L).toInt().coerceIn(0, WORD_FILES_MB))
            }
            download == null || download.state.isFinished -> BookFilterState.FilesMissing
            app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered != false -> BookFilterState.WaitingForWifi
            else -> BookFilterState.Downloading(0)
        }
    }

    private fun isDownloading(app: Context): Boolean =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(ModelDownloadWorker.UNIQUE_NAME).get().any { !it.state.isFinished }

    fun isCharging(context: Context): Boolean =
        context.getSystemService(BatteryManager::class.java)?.isCharging == true

    private fun chargingFlow(app: Context): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(isCharging(app))
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(BatteryManager.ACTION_CHARGING)
            addAction(BatteryManager.ACTION_DISCHARGING)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(isCharging(app))
        awaitClose { app.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    /** Learns from what's filtered how long the rest will take. */
    private suspend fun measureSpeed() {
        var id: String? = null
        var fromMs = 0L
        var fromAt = 0L
        var lastAt = 0L
        var lastMs = 0L
        AutoMuteAnalyzer.processedUpToMsByEpisode.collect { all ->
            val now = SystemClock.elapsedRealtime()
            val running = all.entries.firstOrNull { (key, ms) ->
                LocalAudio.isLocal(key) && ms < Long.MAX_VALUE && (key != id || ms > lastMs)
            } ?: return@collect
            // Another file, or the same one after a break.
            if (running.key != id || now - lastAt > 120_000L) {
                id = running.key
                fromMs = running.value
                fromAt = now
            } else if (now - fromAt > 15_000L) {
                speed = (running.value - fromMs).toDouble() / (now - fromAt)
            }
            lastAt = now
            lastMs = running.value
        }
    }
}

package app.hushpod.background

import android.media.AudioAttributes
import android.media.MediaPlayer
import app.hushpod.SoundChoice
import app.hushpod.automute.dsp.AdPolicyMode
import app.hushpod.automute.dsp.AdSkipEvent
import app.hushpod.automute.dsp.AdSkipPlaybackObserver
import app.hushpod.automute.dsp.AutoMuteAudioProcessor
import app.hushpod.automute.dsp.MuteActionMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Minimal bridge between :core:automute-engine and Podium's PlaybackService / UI.
 * Keeps fork isolation clean so upstream Podium changes remain easy to merge.
 */
object HushCastEngineBridge {
    val autoMuteProcessor = AutoMuteAudioProcessor()
    val adSkipObserver = AdSkipPlaybackObserver()

    val adSkipEvents: SharedFlow<AdSkipEvent>
        get() = adSkipObserver.skipEvents

    data class PendingUndoAdSkip(
        val episodeId: String?,
        val event: AdSkipEvent,
        val savingsRowId: Long? = null
    )

    private val _pendingUndoEvent = MutableStateFlow<PendingUndoAdSkip?>(null)
    val pendingUndoEvent: StateFlow<PendingUndoAdSkip?> = _pendingUndoEvent.asStateFlow()

    private val _isCastingExternal = MutableStateFlow(false)
    val isCastingExternal: StateFlow<Boolean> = _isCastingExternal.asStateFlow()

    var defaultActionMode: MuteActionMode
        get() = autoMuteProcessor.defaultActionMode
        set(value) {
            autoMuteProcessor.defaultActionMode = value
        }

    var wordMutingEnabled: Boolean
        get() = autoMuteProcessor.isEnabled
        set(value) {
            // A book has a switch of its own, which the player's policy follows.
            if (!app.hushpod.local.LocalAudio.isLocal(currentEpisodeId)) autoMuteProcessor.isEnabled = value
        }

    var volumeBoostEnabled: Boolean
        get() = autoMuteProcessor.volumeBoostEnabled
        set(value) {
            autoMuteProcessor.volumeBoostEnabled = value
        }

    var defaultAdPolicy: AdPolicyMode = AdPolicyMode.AUTO_SKIP

    var autoSkipScope: app.hushpod.automute.dsp.AdAutoSkipScope
        get() = adSkipObserver.autoSkipScope
        set(value) {
            adSkipObserver.autoSkipScope = value
        }

    var autoSkipClasses: Set<String>
        get() = adSkipObserver.autoSkipClasses
        set(value) {
            adSkipObserver.autoSkipClasses = value
        }

    @Volatile
    var sponsorSkipSoundEnabled: Boolean = false

    /** What plays when an ad is skipped. */
    @Volatile
    var adSound: SoundChoice = SoundChoice.Skip(app.hushpod.SkipSound.WHOOSH)

    /** What covers a muted word; [loadWordSound] changes it. */
    @Volatile
    var wordSound: SoundChoice = SoundChoice.Tone(app.hushpod.automute.dsp.BleepStyle.DEFAULT)
        private set

    @Volatile
    var currentEpisodeId: String? = null
    val waitingForFilteringEpisodeId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val waitingForFilteringErrorFlow = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** "Wait until checked" can't start because the episode's download is waiting for Wi-Fi. */
    val waitingForWifiFlow = kotlinx.coroutines.flow.MutableStateFlow(false)

    private val _episodeAudioOverrideFlow = MutableStateFlow<app.hushpod.scanner.EpisodeAudioOverride?>(null)
    val episodeAudioOverrideFlow: StateFlow<app.hushpod.scanner.EpisodeAudioOverride?> = _episodeAudioOverrideFlow.asStateFlow()

    private val _resolvedAudioPolicyFlow = MutableStateFlow<app.hushpod.scanner.ResolvedAudioPolicy?>(null)
    val resolvedAudioPolicyFlow: StateFlow<app.hushpod.scanner.ResolvedAudioPolicy?> = _resolvedAudioPolicyFlow.asStateFlow()

    /**
     * Checked-audio ceiling (ms) enforced while strict `hold_until_clean` is active on an episode
     * still being analyzed; `-1L` when unrestricted.
     */
    @Volatile
    var checkedAudioCeilingMs: Long = -1L

    fun setEpisodeAudioOverride(override: app.hushpod.scanner.EpisodeAudioOverride?) {
        _episodeAudioOverrideFlow.value = override?.takeIf { it.hasAnyOverride }
    }

    fun updateEpisodeAudioOverride(
        episodeId: String,
        transform: (app.hushpod.scanner.EpisodeAudioOverride) -> app.hushpod.scanner.EpisodeAudioOverride
    ) {
        val base = _episodeAudioOverrideFlow.value?.takeIf { it.episodeId == episodeId }
            ?: app.hushpod.scanner.EpisodeAudioOverride(episodeId = episodeId)
        val next = transform(base)
        _episodeAudioOverrideFlow.value = next.takeIf { it.hasAnyOverride }
    }

    fun clearEpisodeAudioOverrideIfMatches(episodeId: String?) {
        val current = _episodeAudioOverrideFlow.value ?: return
        if (episodeId == null || current.episodeId == episodeId) {
            _episodeAudioOverrideFlow.value = null
        }
    }

    fun clearEpisodeAudioOverrideIfDifferentEpisode(newEpisodeId: String?) {
        val current = _episodeAudioOverrideFlow.value ?: return
        if (newEpisodeId == null || current.episodeId != newEpisodeId) {
            _episodeAudioOverrideFlow.value = null
        }
    }

    fun publishResolvedAudioPolicy(policy: app.hushpod.scanner.ResolvedAudioPolicy?) {
        _resolvedAudioPolicyFlow.value = policy
    }

    @Volatile
    var currentResolvedChapters: List<app.hushpod.api.chapters.ResolvedChapter> = emptyList()

    @Volatile
    private var skippedChapterRanges: List<app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange> = emptyList()

    fun updateSkippedChapterRangesResolved(
        episodeId: String,
        chapters: List<app.hushpod.api.chapters.ResolvedChapter>,
        skippedStarts: Set<Long>
    ) {
        if (episodeId != currentEpisodeId && !currentEpisodeId.isNullOrBlank()) return
        currentResolvedChapters = chapters
        if (chapters.isEmpty() || skippedStarts.isEmpty()) {
            skippedChapterRanges = emptyList()
            return
        }
        skippedChapterRanges = chapters
            .filter { it.publishedStartMs in skippedStarts && it.endMs > it.startMs }
            .map { app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange(it.startMs, it.endMs) }
    }

    fun updateSkippedChapterRanges(
        episodeId: String,
        chapters: List<app.hushpod.automute.desktop.DesktopChapterDto>,
        skippedStarts: Set<Long>,
        durationMs: Long
    ) {
        if (episodeId != currentEpisodeId && !currentEpisodeId.isNullOrBlank()) return
        if (chapters.isEmpty() || skippedStarts.isEmpty()) {
            skippedChapterRanges = emptyList()
            return
        }
        val sorted = chapters.sortedBy { it.startMs }
        val ranges = ArrayList<app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange>()
        for (i in sorted.indices) {
            val ch = sorted[i]
            if (ch.startMs in skippedStarts) {
                val endMs = sorted.getOrNull(i + 1)?.startMs ?: durationMs.coerceAtLeast(ch.startMs)
                if (endMs > ch.startMs) {
                    ranges.add(app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange(ch.startMs, endMs))
                }
            }
        }
        skippedChapterRanges = ranges
    }

    fun clearSkippedChapterRanges() {
        currentResolvedChapters = emptyList()
        skippedChapterRanges = emptyList()
    }

    fun getSkippedChapterRanges(): List<app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange> =
        skippedChapterRanges

    fun checkSkippedChapterPosition(player: androidx.media3.common.Player): Boolean {
        if (!player.isPlaying) return false
        val pos = player.currentPosition
        for (range in skippedChapterRanges) {
            if (pos in range.startMs until (range.endMs - 500L)) {
                player.seekTo(range.endMs)
                return true
            }
        }
        return false
    }

    fun getActiveSkipRanges(): List<app.hushpod.automute.dsp.SkipAwareSeekCalculator.SkipRange> {
        return adSkipObserver.getActiveAutoSkipRanges() + skippedChapterRanges
    }

    private val savingsRowIdsByStartMs = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    fun notifyAdSkipped(episodeId: String?, event: AdSkipEvent, savingsRowId: Long? = null) {
        if (savingsRowId != null) {
            savingsRowIdsByStartMs[event.adWindow.startMs] = savingsRowId
        }
        _pendingUndoEvent.value = PendingUndoAdSkip(
            episodeId = episodeId,
            event = event,
            savingsRowId = savingsRowId
        )
    }

    fun revertSavingsForAdStart(context: android.content.Context, adStartMs: Long) {
        val rowId = savingsRowIdsByStartMs.remove(adStartMs) ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching {
                app.hushpod.automute.storage.AutoMuteDatabase.getInstance(context)
                    .dao()
                    .deleteReclaimedTimeById(rowId)
            }
        }
    }

    fun isUndoValid(
        pending: PendingUndoAdSkip?,
        currentEpisodeId: String?,
        positionMs: Long
    ): Boolean {
        if (pending == null) return false
        if (pending.episodeId == null || currentEpisodeId == null || pending.episodeId != currentEpisodeId) {
            return false
        }
        val jumpedTo = pending.event.jumpedToMs
        return positionMs in (jumpedTo - 1_000L)..(jumpedTo + 8_000L)
    }

    fun clearPendingUndo() {
        _pendingUndoEvent.value = null
    }

    fun setCastingExternal(casting: Boolean) {
        _isCastingExternal.value = casting
    }

    suspend fun loadFromSettings(
        settingsRepository: app.hushpod.SettingsRepository,
        context: android.content.Context? = null
    ) {
        wordMutingEnabled = settingsRepository.hushCast.wordMutingEnabled.firstOrNull() ?: true
        defaultActionMode = settingsRepository.hushCast.muteActionMode.firstOrNull()
            ?: MuteActionMode.HARD_SILENCE
        defaultAdPolicy = settingsRepository.hushCast.adPolicyMode.firstOrNull()
            ?: AdPolicyMode.AUTO_SKIP
        autoSkipScope = settingsRepository.hushCast.adAutoSkipScope.firstOrNull()
            ?: app.hushpod.automute.dsp.AdAutoSkipScope.HIGH_CONFIDENCE_ONLY
        autoSkipClasses = settingsRepository.hushCast.adAutoSkipClasses.firstOrNull()
            ?: setOf("sponsor_ad")
        volumeBoostEnabled = settingsRepository.behavior.volumeBoost.firstOrNull() ?: false
        sponsorSkipSoundEnabled = settingsRepository.hushCast.sponsorSkipSoundEnabled.firstOrNull() ?: false
        adSound = settingsRepository.hushCast.adSound.firstOrNull() ?: adSound
        if (context != null) {
            settingsRepository.hushCast.wordSound.firstOrNull()?.let { loadWordSound(context, it) }
        }
    }

    private val wordSoundLock = Any()
    private var wordSoundLoads = 0

    /**
     * Gets [choice] ready to cover muted words. Files are read in the background; a file that can't
     * be read, or was deleted, leaves the tone.
     */
    fun loadWordSound(context: android.content.Context, choice: SoundChoice) {
        val load = synchronized(wordSoundLock) {
            wordSound = choice
            if (choice is SoundChoice.Tone) autoMuteProcessor.bleepStyle = choice.style
            if (choice.muteMode == MuteActionMode.BEEP) autoMuteProcessor.setCustomSoundPcm(null)
            ++wordSoundLoads
        }
        if (choice.muteMode == MuteActionMode.BEEP) return
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val decoded = when (choice) {
                is SoundChoice.Pack -> readRawSound(appContext, choice.sound.rawRes)
                is SoundChoice.Own -> decodeUriToMonoPcm(appContext, android.net.Uri.parse(choice.uri))
                else -> null
            }
            // Someone trying one sound after another ends up with the last one, not the slowest one.
            synchronized(wordSoundLock) {
                if (load == wordSoundLoads) autoMuteProcessor.setCustomSoundPcm(decoded?.first, decoded?.second ?: 44100)
            }
        }
    }

    /** The app's own sounds are already as loud as the tone, so they aren't turned down like added ones. */
    private fun readRawSound(context: android.content.Context, resId: Int): Pair<FloatArray, Int>? = runCatching {
        val bytes = context.resources.openRawResource(resId).use { it.readBytes() }
        app.hushpod.automute.dsp.WavDecoder.decode(bytes)?.let { it.samples to it.sampleRateHz }
    }.getOrNull()

    fun playSponsorSkipIndicator(context: android.content.Context, forceTest: Boolean = false) {
        if (!forceTest && !sponsorSkipSoundEnabled) return
        val choice = adSound
        CoroutineScope(Dispatchers.IO).launch {
            if (playClip { setSkipSource(context, choice) }) return@launch
            playClip { setSkipSource(context, SoundChoice.Skip(app.hushpod.SkipSound.WHOOSH)) }
        }
    }

    /** Plays a short clip to the end. False when it can't be played. */
    private fun playClip(setSource: MediaPlayer.() -> Unit): Boolean {
        val player = MediaPlayer()
        return runCatching {
            player.setAudioAttributes(clipAttributes)
            player.setSource()
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { p, _, _ -> p.release(); true }
            player.prepare()
            player.start()
        }.onFailure { player.release() }.isSuccess
    }

    private val clipAttributes: AudioAttributes
        get() = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    private fun MediaPlayer.setSkipSource(context: android.content.Context, choice: SoundChoice) {
        when (choice) {
            is SoundChoice.Own -> {
                setDataSource(context, android.net.Uri.parse(choice.uri))
                setVolume(0.75f, 0.75f)
            }
            is SoundChoice.Pack -> setRawSource(context, choice.sound.rawRes)
            is SoundChoice.Skip -> setRawSource(
                context,
                when (choice.sound) {
                    app.hushpod.SkipSound.WHOOSH -> app.hushpod.R.raw.skip_whoosh
                    app.hushpod.SkipSound.TWO_NOTE -> app.hushpod.R.raw.skip_two_note
                }
            )
            is SoundChoice.Tone -> error("Tones are for words")
        }
    }

    private fun MediaPlayer.setRawSource(context: android.content.Context, resId: Int) {
        context.resources.openRawResourceFd(resId).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
    }

    private val previewScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var preview: Job? = null

    /**
     * Plays [choice] once, for the play buttons. A second tap replaces the first sound instead of
     * playing over it, and a long file (someone picked a song) stops after 5 seconds.
     */
    @Synchronized
    fun previewSound(context: android.content.Context, choice: SoundChoice) {
        preview?.cancel()
        preview = previewScope.launch {
            runCatching {
                if (choice is SoundChoice.Tone) {
                    previewTone(choice.style)
                } else {
                    previewClip { setSkipSource(context.applicationContext, choice) }
                }
            }
        }
    }

    private suspend fun previewClip(setSource: MediaPlayer.() -> Unit) {
        val player = MediaPlayer()
        try {
            val ended = CompletableDeferred<Unit>()
            player.setAudioAttributes(clipAttributes)
            player.setSource()
            player.setVolume(1f, 1f)
            player.setOnCompletionListener { ended.complete(Unit) }
            player.setOnErrorListener { _, _, _ -> ended.complete(Unit); true }
            player.prepare()
            currentCoroutineContext().ensureActive() // Another sound was tapped while this one opened.
            player.start()
            withTimeoutOrNull(5_000L) { ended.await() }
        } finally {
            player.release()
        }
    }

    /**
     * Uses the same generator as playback ([app.hushpod.automute.dsp.BleepTone]), so it sounds
     * exactly like a muted word.
     */
    private suspend fun previewTone(style: app.hushpod.automute.dsp.BleepStyle) {
        val sampleRate = 44100
        val samples = app.hushpod.automute.dsp.BleepTone.renderPreview(style, sampleRate, durationMs = 600)
        val track = android.media.AudioTrack.Builder()
            .setAudioAttributes(clipAttributes)
            .setAudioFormat(
                android.media.AudioFormat.Builder()
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(android.media.AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(samples, 0, samples.size)
            track.play()
            delay(600L + 300L)
        } finally {
            track.release()
        }
    }

    private fun decodeUriToMonoPcm(
        context: android.content.Context,
        uri: android.net.Uri
    ): Pair<FloatArray, Int>? {
        return runCatching {
            val extractor = android.media.MediaExtractor()
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var format: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(android.media.MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) {
                extractor.release()
                return null
            }
            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME)!!
            val sampleRate = if (format.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            val channels = if (format.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            } else 1
            val maxSamples = sampleRate * 5 // cap at 5 seconds

            val codec = android.media.MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val outSamples = ArrayList<Float>(sampleRate)
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone && outSamples.size < maxSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 5000)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)!!
                    outBuf.position(info.offset)
                    outBuf.limit(info.offset + info.size)
                    val shortBuf = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    while (shortBuf.remaining() >= channels && outSamples.size < maxSamples) {
                        var sum = 0f
                        for (c in 0 until channels) {
                            sum += shortBuf.get().toFloat() / 32768f
                        }
                        outSamples.add((sum / channels) * 0.45f)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
            }
            codec.stop()
            codec.release()
            extractor.release()
            if (outSamples.isEmpty()) null else outSamples.toFloatArray() to sampleRate
        }.getOrNull()
    }
}

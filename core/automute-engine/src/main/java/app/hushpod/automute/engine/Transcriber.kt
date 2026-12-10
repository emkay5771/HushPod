package app.hushpod.automute.engine

import app.hushpod.automute.nativebridge.WhisperJni
import kotlin.math.roundToInt

/**
 * 16 kHz mono float samples for whisper, kept in native memory off the Java heap.
 */
class PcmBuffer(initialSamples: Int = 16000 * 60 * 10) : AutoCloseable {
    internal var handle = WhisperJni.pcmNew(initialSamples)
        private set
    var size = 0
        private set

    val durationSeconds: Double
        get() = size / 16000.0

    fun append(x: FloatArray, offset: Int = 0, count: Int = x.size - offset) {
        check(handle != 0L) { "PcmBuffer closed" }
        WhisperJni.pcmAppend(handle, x, offset, count)
        size += count
    }

    fun keepTail(samples: Int) {
        check(handle != 0L) { "PcmBuffer closed" }
        val kept = samples.coerceIn(0, size)
        WhisperJni.pcmKeepTail(handle, kept)
        size = kept
    }

    fun toFloatArray(startSample: Int = 0, count: Int = size - startSample): FloatArray {
        check(handle != 0L) { "PcmBuffer closed" }
        if (size == 0 || count <= 0) return FloatArray(0)
        val s0 = startSample.coerceIn(0, size)
        val n = count.coerceIn(0, size - s0)
        return if (n > 0) WhisperJni.pcmCopy(handle, s0, n) else FloatArray(0)
    }

    /** Returns the RMS signal energy in [startSec, endSec) directly from native 16 kHz PCM. */
    fun rms(startSec: Double, endSec: Double): Float {
        check(handle != 0L) { "PcmBuffer closed" }
        if (size == 0 || endSec <= startSec) return 0f
        val s0 = (startSec * 16000.0).roundToInt().coerceIn(0, size)
        val s1 = (endSec * 16000.0).roundToInt().coerceIn(s0, size)
        if (s1 <= s0) return 0f
        return WhisperJni.pcmRms(handle, s0, s1)
    }

    override fun close() {
        if (handle != 0L) {
            WhisperJni.pcmFree(handle)
            handle = 0
        }
    }
}

data class TranscriptionOutput(
    val segments: List<Segment>,
    val words: List<Word>
)

data class SpeechSpan(
    val startSec: Double,
    val endSec: Double
)

/**
 * Speech to text with whisper.cpp + DTW token timestamps (for base.en word alignment)
 * and range-based transcription for 30s spot-checks and uncovered speech gaps.
 */
class Transcriber(
    modelPath: String,
    private val threads: Int = Embedder.defaultThreads(),
    private val language: String = "en",
    private val beamSize: Int = 1,
    useDtw: Boolean = true,
    useFlashAttn: Boolean = false,
    isTiny: Boolean = false,
    modelTier: WhisperModelTier? = null,
    /** S11: asked before every call, so heat or playback lowers the threads at the next chunk. */
    private val threadsProvider: (() -> Int)? = null,
) : AutoCloseable {
    private val effectiveTier = modelTier ?: if (isTiny) WhisperModelTier.FAST else WhisperModelTier.BALANCED
    private var handle = WhisperJni.load(modelPath, useDtw, useFlashAttn, effectiveTier.dtwPreset)

    @Synchronized
    fun transcribe(
        pcm: PcmBuffer,
        vadModelPath: String? = null,
        shouldAbort: () -> Boolean = { false },
        onProgress: ((Int) -> Unit)? = null,
        beamSizeOverride: Int? = null,
        initialPrompt: String? = DEFAULT_INITIAL_PROMPT
    ): TranscriptionOutput {
        return transcribeRange(
            pcm = pcm,
            startSec = 0.0,
            endSec = null,
            vadModelPath = vadModelPath,
            shouldAbort = shouldAbort,
            onProgress = onProgress,
            beamSizeOverride = beamSizeOverride,
            initialPrompt = initialPrompt
        )
    }

    @Synchronized
    fun transcribeRange(
        pcm: PcmBuffer,
        startSec: Double = 0.0,
        endSec: Double? = null,
        vadModelPath: String? = null,
        shouldAbort: () -> Boolean = { false },
        onProgress: ((Int) -> Unit)? = null,
        beamSizeOverride: Int? = null,
        initialPrompt: String? = DEFAULT_INITIAL_PROMPT
    ): TranscriptionOutput {
        check(handle != 0L) { "Transcriber closed" }
        if (pcm.size == 0) return TranscriptionOutput(emptyList(), emptyList())

        val startSample = (startSec * 16000.0).roundToInt().coerceIn(0, pcm.size)
        val endSample = endSec?.let { (it * 16000.0).roundToInt().coerceIn(startSample, pcm.size) } ?: -1

        val cb = app.hushpod.automute.nativebridge.WhisperCallbacks(onProgress, shouldAbort)
        val nThreads = (threadsProvider?.invoke() ?: threads).coerceAtLeast(1)
        val effBeam = (beamSizeOverride ?: beamSize).coerceAtLeast(1)
        val r = WhisperJni.transcribeRange(
            handle, pcm.handle, startSample, endSample, nThreads, language, effBeam, vadModelPath, initialPrompt, cb
        )
        val times = r[0] as FloatArray
        val texts = r[1] as Array<*>

        val rawWords = ArrayList<Word>(texts.size)
        val segIds = IntArray(texts.size)
        for (i in texts.indices) {
            segIds[i] = times[3 * i].toInt()
            val start = times[3 * i + 1].toDouble()
            val end = times[3 * i + 2].toDouble().coerceAtLeast(start + 0.01)
            val wordText = String(texts[i] as ByteArray, Charsets.UTF_8)
            rawWords.add(Word(start, end, wordText))
        }

        val droppedLeading = promptLeakWordCount(rawWords, initialPrompt)
        val segments = ArrayList<Segment>()
        val allWords = ArrayList<Word>((rawWords.size - droppedLeading).coerceAtLeast(0))
        var group = ArrayList<Word>()
        var current = -1

        for (i in droppedLeading until rawWords.size) {
            val seg = segIds[i]
            if (seg != current && group.isNotEmpty()) {
                segments += SentenceSplitter.split(group)
                group = ArrayList()
            }
            current = seg
            val word = rawWords[i]
            allWords.add(word)
            group.add(word)
        }
        if (group.isNotEmpty()) {
            segments += SentenceSplitter.split(group)
        }
        val normalizedSegments = segments.map {
            if (it.end <= it.start) it.copy(end = it.start + 0.01) else it
        }
        return TranscriptionOutput(normalizedSegments, allWords)
    }

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            WhisperJni.free(handle)
            handle = 0
        }
    }

    companion object {
        const val DEFAULT_INITIAL_PROMPT = "Hello, and welcome back to the show."
        private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

        /**
         * Returns the number of leading words that verbatim-echo [prompt] (e.g. during near-silent
         * audio when Whisper leaks `initial_prompt`), or 0 when no leak occurred.
         */
        internal fun promptLeakWordCount(words: List<Word>, prompt: String?): Int {
            if (prompt.isNullOrBlank() || words.isEmpty()) return 0
            val goal = prompt.lowercase().replace(NON_ALNUM_REGEX, "")
            if (goal.isEmpty()) return 0
            val acc = StringBuilder()
            for (i in words.indices) {
                val part = words[i].text.lowercase().replace(NON_ALNUM_REGEX, "")
                if (part.isEmpty()) continue
                acc.append(part)
                val cur = acc.toString()
                if (cur == goal) return i + 1
                if (!goal.startsWith(cur)) return 0
            }
            return 0
        }

        const val BASE_EN_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-base.en-q5_1.bin"
        const val BASE_EN_SHA256 = "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f"
        const val BASE_EN_SIZE = 59_721_011L

        const val TINY_EN_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.en-q5_1.bin"
        const val TINY_EN_SHA256 = "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b"
        const val TINY_EN_SIZE = 32_166_155L

        const val SMALL_EN_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-small.en-q5_1.bin"
        const val SMALL_EN_SHA256 = "bfdff4894dcb76bbf647d56263ea2a96645423f1669176f4844a1bf8e478ad30"
        const val SMALL_EN_SIZE = 190_098_681L

        const val SILERO_VAD_URL = "https://huggingface.co/ggml-org/whisper-vad/resolve/9ffd54a1e1ee413ddf265af9913beaf518d1639b/ggml-silero-v5.1.2.bin"
        const val SILERO_VAD_SHA256 = "29940d98d42b91fbd05ce489f3ecf7c72f0a42f027e4875919a28fb4c04ea2cf"
        const val SILERO_VAD_SIZE = 885_098L
    }
}

object VadDetector {
    /**
     * Runs ggml Silero VAD conservatively (threshold = 0.35, minSilenceDurationMs = 1000)
     * to detect speech spans across the episode.
     */
    fun detectSpeech(
        vadModelPath: String,
        pcm: PcmBuffer,
        threads: Int = Embedder.defaultThreads(),
        threshold: Float = 0.35f,
        minSilenceDurationMs: Int = 1000
    ): List<SpeechSpan> {
        if (pcm.size == 0) return emptyList()
        val raw = WhisperJni.vadDetectSpeech(vadModelPath, pcm.handle, threads, threshold, minSilenceDurationMs)
        val out = ArrayList<SpeechSpan>(raw.size / 2)
        var i = 0
        while (i + 1 < raw.size) {
            out.add(SpeechSpan(raw[i].toDouble(), raw[i + 1].toDouble()))
            i += 2
        }
        return out
    }
}

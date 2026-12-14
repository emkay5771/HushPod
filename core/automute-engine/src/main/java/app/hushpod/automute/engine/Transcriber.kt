package app.hushpod.automute.engine

import app.hushpod.automute.nativebridge.AudioJni
import kotlin.math.roundToInt

/**
 * 16 kHz mono float samples for whisper, kept in native memory off the Java heap.
 */
class PcmBuffer(initialSamples: Int = 16000 * 60 * 10) : AutoCloseable {
    internal var handle = AudioJni.pcmNew(initialSamples)
        private set
    var size = 0
        private set

    val durationSeconds: Double
        get() = size / 16000.0

    fun append(x: FloatArray, offset: Int = 0, count: Int = x.size - offset) {
        check(handle != 0L) { "PcmBuffer closed" }
        AudioJni.pcmAppend(handle, x, offset, count)
        size += count
    }

    fun keepTail(samples: Int) {
        check(handle != 0L) { "PcmBuffer closed" }
        val kept = samples.coerceIn(0, size)
        AudioJni.pcmKeepTail(handle, kept)
        size = kept
    }

    fun toFloatArray(startSample: Int = 0, count: Int = size - startSample): FloatArray {
        check(handle != 0L) { "PcmBuffer closed" }
        if (size == 0 || count <= 0) return FloatArray(0)
        val s0 = startSample.coerceIn(0, size)
        val n = count.coerceIn(0, size - s0)
        return if (n > 0) AudioJni.pcmCopy(handle, s0, n) else FloatArray(0)
    }

    /** Returns the RMS signal energy in [startSec, endSec) directly from native 16 kHz PCM. */
    fun rms(startSec: Double, endSec: Double): Float {
        check(handle != 0L) { "PcmBuffer closed" }
        if (size == 0 || endSec <= startSec) return 0f
        val s0 = (startSec * 16000.0).roundToInt().coerceIn(0, size)
        val s1 = (endSec * 16000.0).roundToInt().coerceIn(s0, size)
        if (s1 <= s0) return 0f
        return AudioJni.pcmRms(handle, s0, s1)
    }

    override fun close() {
        if (handle != 0L) {
            AudioJni.pcmFree(handle)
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
 * Legacy Whisper model constants and prompt-leak helper retained for v1.0.x upgrade detection
 * ([ModelManager.needsParakeetUpgrade]) and unit tests. Speech-to-text uses [ParakeetTranscriber].
 */
object Transcriber {
    const val DEFAULT_INITIAL_PROMPT = "Hello, and welcome back to the show."
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")

    /**
     * Returns the number of leading words that verbatim-echo [prompt], or 0 when no leak occurred.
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

package app.hushpod.automute.engine

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.math.max
import kotlin.math.min

/**
 * On-device speech-to-text using `sherpa-onnx` Parakeet 110M TDT (INT8, CC-BY-4.0)
 * + Silero VAD v5.
 *
 * Emits native punctuation, capitalization, and frame-level word timestamps in a single
 * non-autoregressive pass (no DTW required), with Rev 4's calibrated word-boundary
 * adjustments:
 * - word starts shifted `-80 ms` earlier in the engine;
 * - word ends extended toward the next word's start by up to `+120 ms`.
 */
class ParakeetTranscriber(
    modelDir: File,
    sileroVadOnnxPath: String? = null,
    threads: Int = CpuTopology.performanceCoreCount()
) : AutoCloseable {

    private val recognizer: OfflineRecognizer
    private val vad: Vad?

    init {
        val encoder = File(modelDir, "encoder.int8.onnx").absolutePath
        val decoder = File(modelDir, "decoder.int8.onnx").absolutePath
        val joiner = File(modelDir, "joiner.int8.onnx").absolutePath
        val tokens = File(modelDir, "tokens.txt").absolutePath

        val transducerCfg = OfflineTransducerModelConfig(
            encoder = encoder,
            decoder = decoder,
            joiner = joiner
        )
        val modelCfg = OfflineModelConfig(
            transducer = transducerCfg,
            tokens = tokens,
            numThreads = threads.coerceAtLeast(1),
            modelType = "nemo_transducer"
        )
        recognizer = OfflineRecognizer(
            assetManager = null,
            config = OfflineRecognizerConfig(modelConfig = modelCfg)
        )

        vad = sileroVadOnnxPath?.takeIf { File(it).exists() }?.let { vadPath ->
            val sileroCfg = SileroVadModelConfig(
                model = vadPath,
                threshold = 0.5f,
                minSilenceDuration = 0.1f,
                minSpeechDuration = 0.1f,
                windowSize = VAD_WINDOW_SAMPLES,
                maxSpeechDuration = MAX_WINDOW_SEC.toFloat()
            )
            val vadCfg = VadModelConfig(
                sileroVadModelConfig = sileroCfg,
                sampleRate = SAMPLE_RATE,
                numThreads = 1
            )
            Vad(assetManager = null, config = vadCfg)
        }
    }

    @Synchronized
    fun transcribe(
        pcm: PcmBuffer,
        shouldAbort: () -> Boolean = { false },
        onProgress: ((Int) -> Unit)? = null
    ): TranscriptionOutput {
        if (pcm.size == 0) return TranscriptionOutput(emptyList(), emptyList())
        return transcribeSamples(pcm.toFloatArray(), shouldAbort, onProgress)
    }

    @Synchronized
    fun transcribeSamples(
        samples: FloatArray,
        shouldAbort: () -> Boolean = { false },
        onProgress: ((Int) -> Unit)? = null
    ): TranscriptionOutput {
        if (samples.isEmpty()) return TranscriptionOutput(emptyList(), emptyList())
        if (shouldAbort()) throw CancellationException("Parakeet transcription cancelled")

        val totalSec = samples.size.toDouble() / SAMPLE_RATE
        val windows = buildSpeechWindows(samples, totalSec, shouldAbort)
        if (windows.isEmpty()) return TranscriptionOutput(emptyList(), emptyList())

        val allWords = ArrayList<Word>(windows.size * 32)
        for ((idx, win) in windows.withIndex()) {
            if (shouldAbort()) throw CancellationException("Parakeet transcription cancelled")
            val s0 = (win.first * SAMPLE_RATE).toInt().coerceIn(0, samples.size)
            val s1 = (win.second * SAMPLE_RATE).toInt().coerceIn(s0, samples.size)
            if (s1 > s0) {
                val slice = samples.copyOfRange(s0, s1)
                val stream = recognizer.createStream()
                try {
                    stream.acceptWaveform(slice, SAMPLE_RATE)
                    recognizer.decode(stream)
                    val res = recognizer.getResult(stream)
                    val winWords = tokensToWords(
                        tokens = res.tokens,
                        timestamps = res.timestamps,
                        durations = res.durations,
                        windowOffsetSec = win.first
                    )
                    allWords.addAll(winWords)
                } finally {
                    stream.release()
                }
            }
            onProgress?.invoke(((idx + 1) * 100) / windows.size)
        }

        val adjusted = extendWordEnds(allWords)
        return TranscriptionOutput(
            words = adjusted,
            segments = SentenceSplitter.split(adjusted)
        )
    }

    private fun buildSpeechWindows(
        samples: FloatArray,
        totalSec: Double,
        shouldAbort: () -> Boolean
    ): List<Pair<Double, Double>> {
        val v = vad
        if (v == null || totalSec <= MAX_WINDOW_SEC) {
            return listOf(0.0 to totalSec)
        }
        v.reset()
        val rawSegs = ArrayList<Pair<Double, Double>>()
        var offset = 0
        while (offset + VAD_WINDOW_SAMPLES <= samples.size) {
            if (shouldAbort()) throw CancellationException("Parakeet VAD cancelled")
            val frame = samples.copyOfRange(offset, offset + VAD_WINDOW_SAMPLES)
            v.acceptWaveform(frame)
            while (!v.empty()) {
                val seg = v.front()
                val s = seg.start.toDouble() / SAMPLE_RATE
                val e = s + seg.samples.size.toDouble() / SAMPLE_RATE
                rawSegs.add(s to e)
                v.pop()
            }
            offset += VAD_WINDOW_SAMPLES
        }
        if (offset < samples.size) {
            val tail = FloatArray(VAD_WINDOW_SAMPLES)
            System.arraycopy(samples, offset, tail, 0, samples.size - offset)
            v.acceptWaveform(tail)
        }
        v.flush()
        while (!v.empty()) {
            val seg = v.front()
            val s = seg.start.toDouble() / SAMPLE_RATE
            val e = s + seg.samples.size.toDouble() / SAMPLE_RATE
            rawSegs.add(s to e)
            v.pop()
        }
        v.reset()
        if (rawSegs.isEmpty()) return emptyList()

        // Pack neighbouring speech segments into windows of up to MAX_WINDOW_SEC
        val packed = ArrayList<Pair<Double, Double>>()
        var curStart = rawSegs[0].first
        var curEnd = rawSegs[0].second
        for (i in 1 until rawSegs.size) {
            val (s, e) = rawSegs[i]
            if (e - curStart <= MAX_WINDOW_SEC) {
                curEnd = max(curEnd, e)
            } else {
                packed.add(max(0.0, curStart - VAD_PAD_SEC) to min(totalSec, curEnd + VAD_PAD_SEC))
                curStart = s
                curEnd = e
            }
        }
        packed.add(max(0.0, curStart - VAD_PAD_SEC) to min(totalSec, curEnd + VAD_PAD_SEC))
        return packed
    }

    @Synchronized
    override fun close() {
        runCatching { vad?.release() }
        runCatching { recognizer.release() }
    }

    companion object {
        const val ARCHIVE_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2"
        const val ARCHIVE_SHA256 = "f628312e9fdf8686374cb01a69425c41732529d540860311f16f37cbc32cfe9b"
        const val ARCHIVE_SIZE = 108_035_095L

        const val SILERO_VAD_ONNX_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad_v5.onnx"
        const val SILERO_VAD_ONNX_SHA256 = "6b99cbfd39246b6706f98ec13c7c50c6b299181f2474fa05cbc8046acc274396"
        const val SILERO_VAD_ONNX_SIZE = 2_313_101L

        const val START_SHIFT_SEC = 0.08
        const val MAX_END_EXTEND_SEC = 0.12
        private const val DEFAULT_TOKEN_DUR_SEC = 0.08
        private const val MAX_WINDOW_SEC = 25.0
        private const val VAD_PAD_SEC = 0.15
        private const val VAD_WINDOW_SAMPLES = 512
        private const val SAMPLE_RATE = 16_000

        /**
         * Joins SentencePiece BPE tokens from sherpa-onnx into [Word]s with Rev 4's
         * `-80 ms` start shift, preserving the leading-space `Word.text` convention.
         */
        internal fun tokensToWords(
            tokens: Array<String>,
            timestamps: FloatArray,
            durations: FloatArray,
            windowOffsetSec: Double = 0.0
        ): List<Word> {
            val count = minOf(tokens.size, timestamps.size)
            if (count == 0) return emptyList()

            val words = ArrayList<Word>(count / 2 + 1)
            val sb = StringBuilder()
            var wStart = 0.0
            var wEnd = 0.0
            var hasWord = false

            fun flushWord() {
                if (!hasWord) return
                val text = sb.toString()
                if (text.isNotBlank()) {
                    val shiftedStart = (wStart - START_SHIFT_SEC).coerceAtLeast(0.0)
                    val safeEnd = max(shiftedStart + 0.04, wEnd)
                    words.add(Word(start = shiftedStart, end = safeEnd, text = text))
                }
                sb.clear()
                hasWord = false
            }

            for (i in 0 until count) {
                val rawTok = tokens[i]
                if (rawTok.isEmpty()) continue
                val t0 = windowOffsetSec + timestamps[i].toDouble()
                val dur = if (i < durations.size && durations[i] > 0f) durations[i].toDouble() else DEFAULT_TOKEN_DUR_SEC
                val t1 = t0 + dur

                val startsNew = rawTok.startsWith('\u2581') || rawTok.startsWith(' ')
                val cleanPiece = rawTok.replace('\u2581', ' ')

                if (startsNew || !hasWord) {
                    flushWord()
                    val normalized = if (cleanPiece.startsWith(' ')) cleanPiece else " $cleanPiece"
                    sb.append(normalized)
                    wStart = t0
                    wEnd = t1
                    hasWord = true
                } else {
                    sb.append(cleanPiece)
                    wEnd = max(wEnd, t1)
                }
            }
            flushWord()
            return words
        }

        /**
         * Rev 4: extends each word's end toward the next word's start by at most
         * [MAX_END_EXTEND_SEC] (120 ms), never crossing the next word's start.
         */
        internal fun extendWordEnds(words: List<Word>): List<Word> {
            if (words.size < 2) return words
            val out = ArrayList<Word>(words.size)
            for (i in words.indices) {
                val cur = words[i]
                val nextStart = words.getOrNull(i + 1)?.start
                val extendedEnd = if (nextStart != null && nextStart > cur.end) {
                    min(nextStart, cur.end + MAX_END_EXTEND_SEC)
                } else {
                    cur.end
                }
                out.add(if (extendedEnd > cur.end) cur.copy(end = extendedEnd) else cur)
            }
            return out
        }
    }
}

package app.hushpod.automute.engine

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class WhisperVadBenchmarkTest {
    @Test
    fun benchmarkVadAndTranscribe60s() {
        val wav = File("/data/local/tmp/bench_60s.m4a")
        val vad = File("/data/local/tmp/ggml-silero-v5.1.2.bin")
        val model = File("/data/local/tmp/ggml-base.en-q5_1.bin")
        assumeTrue("Benchmark files must exist in /data/local/tmp", wav.exists() && vad.exists() && model.exists())

        val pcm = PcmBuffer(16_000 * 65)
        try {
            val tDec0 = System.nanoTime()
            AudioDecoder.decode(path = wav.absolutePath, frames = null, pcm16k = pcm)
            val decodeMs = (System.nanoTime() - tDec0) / 1_000_000L
            assertTrue("Decoded PCM should not be empty", pcm.size > 16_000 * 10)

            val tVad0 = System.nanoTime()
            val spans = VadDetector.detectSpeech(vad.absolutePath, pcm, threads = 4)
            val vadMs = (System.nanoTime() - tVad0) / 1_000_000L

            // 1. DTW (default) + cached single-threaded VAD
            val tLoad0 = System.nanoTime()
            val dtwTranscriber = Transcriber(model.absolutePath, threads = 4, useDtw = true, useFlashAttn = false)
            val loadMs = (System.nanoTime() - tLoad0) / 1_000_000L
            var progressCallbacks = 0
            val dtwMs: Long
            val dtwOut: TranscriptionOutput
            try {
                val t0 = System.nanoTime()
                dtwOut = dtwTranscriber.transcribe(pcm, vadModelPath = vad.absolutePath, onProgress = { progressCallbacks++ })
                dtwMs = (System.nanoTime() - t0) / 1_000_000L
            } finally {
                dtwTranscriber.close()
            }

            // 2. Flash Attention (no DTW) + cached single-threaded VAD
            val faTranscriber = Transcriber(model.absolutePath, threads = 4, useDtw = false, useFlashAttn = true)
            val faMs: Long
            val faOut: TranscriptionOutput
            try {
                val t0 = System.nanoTime()
                faOut = faTranscriber.transcribe(pcm, vadModelPath = vad.absolutePath)
                faMs = (System.nanoTime() - t0) / 1_000_000L
            } finally {
                faTranscriber.close()
            }

            val durSec = pcm.durationSeconds
            val summary = "BENCH_RESULT durSec=${"%.1f".format(durSec)} decodeMs=$decodeMs vadMs=$vadMs vadSpans=${spans.size} " +
                "loadMs=$loadMs dtwMs=$dtwMs dtwRtfx=${"%.1f".format(durSec / (dtwMs / 1000.0))} dtwWords=${dtwOut.words.size} progressCbs=$progressCallbacks " +
                "faMs=$faMs faRtfx=${"%.1f".format(durSec / (faMs / 1000.0))} faWords=${faOut.words.size}"
            Log.i("HushCastBench", summary)
            println(summary)

            assertTrue("VAD should finish in <10s, took ${vadMs}ms", vadMs < 10_000)
            assertTrue("DTW transcription should produce words", dtwOut.words.isNotEmpty())
            assertTrue("Progress callbacks should fire", progressCallbacks > 0)
            assertTrue("FlashAttn transcription should produce words", faOut.words.isNotEmpty())
        } finally {
            pcm.close()
        }
    }

    @Test
    fun benchmarkRealPodcastEpisode() {
        val mp3 = File("/data/local/tmp/real_podcast.mp3")
        val vad = File("/data/local/tmp/ggml-silero-v5.1.2.bin")
        val model = File("/data/local/tmp/ggml-base.en-q5_1.bin")
        assumeTrue("Real podcast files must exist in /data/local/tmp", mp3.exists() && vad.exists() && model.exists())

        val durSec = AudioDecoder.probeDurationSec(mp3.absolutePath)
        val transcriber = Transcriber(model.absolutePath, threads = 4, useDtw = true, useFlashAttn = false)
        val extractor = FrameExtractor()
        var chunks = 0
        var totalWords = 0
        var firstChunkMs = 0L
        var progressUpdates = 0
        val t0 = System.nanoTime()
        try {
            AudioDecoder.decode(
                path = mp3.absolutePath,
                frames = extractor,
                pcm16k = null,
                onPcmChunk = { _, chunkPcm ->
                    val out = transcriber.transcribe(chunkPcm, vadModelPath = vad.absolutePath, onProgress = {
                        progressUpdates++
                    })
                    chunks++
                    totalWords += out.words.size
                    if (chunks == 1) {
                        firstChunkMs = (System.nanoTime() - t0) / 1_000_000L
                    }
                }
            )
            extractor.finish()
        } finally {
            transcriber.close()
        }
        val totalMs = (System.nanoTime() - t0) / 1_000_000L
        val rtfx = durSec / (totalMs / 1000.0)
        val summary = "PODCAST_BENCH durSec=${"%.1f".format(durSec)} chunks=$chunks firstChunkMs=$firstChunkMs " +
            "totalMs=$totalMs rtfx=${"%.1f".format(rtfx)} words=$totalWords progressUpdates=$progressUpdates"
        Log.i("HushCastBench", summary)
        println(summary)

        assertTrue("First chunk should finish in <15s, took ${firstChunkMs}ms", firstChunkMs < 15_000)
        assertTrue("Full podcast should produce >1000 words, got $totalWords", totalWords > 1000)
    }

    @Test
    fun benchmarkPhase2Comparison() {
        val mp3 = File("/data/local/tmp/real_podcast.mp3")
        val vad = File("/data/local/tmp/ggml-silero-v5.1.2.bin")
        val model = File("/data/local/tmp/ggml-base.en-q5_1.bin")
        assumeTrue("Real podcast files must exist in /data/local/tmp", mp3.exists() && vad.exists() && model.exists())

        // Decode first 300s (5 min) of real podcast once for apples-to-apples comparison
        val pcm5m = AudioDecoder.decodeRange(mp3.absolutePath, 0.0, 300.0)
        try {
            val durSec = pcm5m.durationSeconds

            fun runConfig(label: String, threads: Int, useDtw: Boolean, useFlashAttn: Boolean): Pair<Long, List<Word>> {
                val t = Transcriber(model.absolutePath, threads = threads, useDtw = useDtw, useFlashAttn = useFlashAttn)
                val t0 = System.nanoTime()
                val out = try {
                    t.transcribe(pcm5m, vadModelPath = vad.absolutePath)
                } finally {
                    t.close()
                }
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val rtfx = durSec / (ms / 1000.0)
                Log.i("HushCastBench", "PHASE2 config=$label durSec=${"%.1f".format(durSec)} ms=$ms rtfx=${"%.1f".format(rtfx)} words=${out.words.size}")
                return ms to out.words
            }

            val (dtw4Ms, dtwWords) = runConfig("dtw_4t", threads = 4, useDtw = true, useFlashAttn = false)
            val (fa4Ms, faWords) = runConfig("flash_4t", threads = 4, useDtw = false, useFlashAttn = true)
            val (dtw2Ms, _) = runConfig("dtw_2t", threads = 2, useDtw = true, useFlashAttn = false)
            val (fa2Ms, _) = runConfig("flash_2t", threads = 2, useDtw = false, useFlashAttn = true)

            // Compare word-start timestamp agreement between DTW and FlashAttn on matching words
            val deltasMs = ArrayList<Long>()
            var j = 0
            for (dw in dtwWords) {
                val norm = dw.text.trim().lowercase()
                if (norm.length < 3) continue
                for (k in j until minOf(j + 8, faWords.size)) {
                    if (faWords[k].text.trim().lowercase() == norm) {
                        deltasMs.add(kotlin.math.abs(((dw.start - faWords[k].start) * 1000.0).toLong()))
                        j = k + 1
                        break
                    }
                }
            }
            deltasMs.sort()
            val p50 = if (deltasMs.isNotEmpty()) deltasMs[deltasMs.size / 2] else -1L
            val p95 = if (deltasMs.isNotEmpty()) deltasMs[(deltasMs.size * 95) / 100] else -1L
            Log.i(
                "HushCastBench",
                "PHASE2_SUMMARY dtw4Ms=$dtw4Ms fa4Ms=$fa4Ms speedup4t=${"%.2f".format(dtw4Ms.toDouble() / fa4Ms)}x " +
                    "dtw2Ms=$dtw2Ms fa2Ms=$fa2Ms matchedWords=${deltasMs.size} tsDeltaP50Ms=$p50 tsDeltaP95Ms=$p95"
            )
            assertTrue("Should match >200 words between DTW and FlashAttn", deltasMs.size > 200)
        } finally {
            pcm5m.close()
        }
    }

    @Test
    fun benchmarkGtaViEpisode() {
        val mp3 = File("/data/local/tmp/gta_vi_episode.mp3")
        val vad = File("/data/local/tmp/ggml-silero-v5.1.2.bin")
        val model = File("/data/local/tmp/ggml-base.en-q5_1.bin")
        assumeTrue("GTA VI files must exist in /data/local/tmp", mp3.exists() && vad.exists() && model.exists())

        val durSec = AudioDecoder.probeDurationSec(mp3.absolutePath)

        // 1. Phase 1 baseline: DTW (4 threads), 60s chunks, cached single-threaded VAD
        val dtwTranscriber = Transcriber(model.absolutePath, threads = 4, useDtw = true, useFlashAttn = false)
        val dtwExtractor = FrameExtractor()
        var dtwChunks = 0
        var dtwFirstChunkMs = 0L
        var dtwWords = 0
        val tDtw0 = System.nanoTime()
        try {
            AudioDecoder.decode(
                path = mp3.absolutePath,
                frames = dtwExtractor,
                pcm16k = null,
                onPcmChunk = { _, chunkPcm ->
                    val out = dtwTranscriber.transcribe(chunkPcm, vadModelPath = vad.absolutePath)
                    dtwChunks++
                    dtwWords += out.words.size
                    if (dtwChunks == 1) dtwFirstChunkMs = (System.nanoTime() - tDtw0) / 1_000_000L
                }
            )
            dtwExtractor.finish()
        } finally {
            dtwTranscriber.close()
        }
        val dtwTotalMs = (System.nanoTime() - tDtw0) / 1_000_000L

        // 2. Phase 2 recommended: Flash Attention (4 threads) + progressive per-chunk word matching + selective DTW on matched windows
        val faTranscriber = Transcriber(model.absolutePath, threads = 4, useDtw = false, useFlashAttn = true)
        val faExtractor = FrameExtractor()
        var faChunks = 0
        var faFirstChunkMs = 0L
        var faWords = 0
        val matchedSpansSec = ArrayList<Pair<Double, Double>>()
        val sampleRules = setOf("fuck", "fucking", "shit", "damn", "hell", "bitch", "ass")
        val tFa0 = System.nanoTime()
        try {
            AudioDecoder.decode(
                path = mp3.absolutePath,
                frames = faExtractor,
                pcm16k = null,
                onPcmChunk = { chunkStartSec, chunkPcm ->
                    val out = faTranscriber.transcribe(chunkPcm, vadModelPath = vad.absolutePath)
                    faChunks++
                    faWords += out.words.size
                    // Progressive per-chunk word matching
                    for (w in out.words) {
                        val norm = w.text.trim().lowercase().trim { !it.isLetter() }
                        if (norm in sampleRules) {
                            matchedSpansSec.add((chunkStartSec + w.start) to (chunkStartSec + w.end))
                        }
                    }
                    if (faChunks == 1) faFirstChunkMs = (System.nanoTime() - tFa0) / 1_000_000L
                }
            )
            faExtractor.finish()
        } finally {
            faTranscriber.close()
        }
        val faTranscribeMs = (System.nanoTime() - tFa0) / 1_000_000L

        // Selective DTW re-alignment ONLY on matched word windows (+/- 2.5s)
        val tRealign0 = System.nanoTime()
        var realignedWindows = 0
        if (matchedSpansSec.isNotEmpty()) {
            val realignTranscriber = Transcriber(model.absolutePath, threads = 4, useDtw = true, useFlashAttn = false)
            try {
                // Merge nearby matches within 5s into one window
                val merged = ArrayList<Pair<Double, Double>>()
                for ((s, e) in matchedSpansSec.sortedBy { it.first }) {
                    val ws = (s - 2.5).coerceAtLeast(0.0)
                    val we = (e + 2.5).coerceAtMost(durSec)
                    if (merged.isNotEmpty() && ws <= merged.last().second) {
                        merged[merged.lastIndex] = merged.last().first to maxOf(merged.last().second, we)
                    } else {
                        merged.add(ws to we)
                    }
                }
                for ((ws, we) in merged) {
                    val clip = AudioDecoder.decodeRange(mp3.absolutePath, ws, we)
                    try {
                        realignTranscriber.transcribe(clip, vadModelPath = null)
                        realignedWindows++
                    } finally {
                        clip.close()
                    }
                }
            } finally {
                realignTranscriber.close()
            }
        }
        val realignMs = (System.nanoTime() - tRealign0) / 1_000_000L
        val phase2TotalMs = faTranscribeMs + realignMs

        val summary = "GTA_VI_BENCH durSec=${"%.1f".format(durSec)} " +
            "p1_dtwChunks=$dtwChunks p1_firstChunkMs=$dtwFirstChunkMs p1_totalMs=$dtwTotalMs p1_rtfx=${"%.1f".format(durSec / (dtwTotalMs / 1000.0))} p1_words=$dtwWords " +
            "p2_faChunks=$faChunks p2_firstChunkMs=$faFirstChunkMs p2_faMs=$faTranscribeMs p2_matchedWords=${matchedSpansSec.size} p2_realignWindows=$realignedWindows p2_realignMs=$realignMs p2_totalMs=$phase2TotalMs p2_rtfx=${"%.1f".format(durSec / (phase2TotalMs / 1000.0))} p2_words=$faWords " +
            "speedup=${"%.2f".format(dtwTotalMs.toDouble() / phase2TotalMs)}x"
        Log.i("HushCastBench", summary)
        println(summary)
        assertTrue("GTA VI episode should produce >3000 words", faWords > 3000)
    }

    @Test
    fun verifyTranscriptAndTimestampSanity() {
        val m4a = File("/data/local/tmp/bench_60s.m4a")
        val mp3 = File("/data/local/tmp/real_podcast.mp3")
        val vad = File("/data/local/tmp/ggml-silero-v5.1.2.bin")
        val model = File("/data/local/tmp/ggml-base.en-q5_1.bin")
        assumeTrue("Test files must exist in /data/local/tmp", m4a.exists() && vad.exists() && model.exists())

        val t = Transcriber(model.absolutePath, threads = 4, useDtw = true, useFlashAttn = false)
        try {
            // 1. Known-script 60s M4A: verify text accuracy & monotonic DTW word timestamps
            val pcm = PcmBuffer(16_000 * 65)
            try {
                AudioDecoder.decode(path = m4a.absolutePath, frames = null, pcm16k = pcm)
                val t0 = System.nanoTime()
                val out = t.transcribe(pcm, vadModelPath = vad.absolutePath)
                val ms = (System.nanoTime() - t0) / 1_000_000L
                val fullText = out.words.joinToString(" ") { it.text.trim() }
                val lower = fullText.lowercase()
                Log.i("HushCastBench", "SANITY_M4A ms=$ms words=${out.words.size} text=${fullText.take(260)}")
                val sampleWords = out.words.take(10).joinToString(", ") {
                    "${it.text.trim()}[${"%.2f".format(it.start)}-${"%.2f".format(it.end)}]"
                }
                Log.i("HushCastBench", "SANITY_M4A_WORDS $sampleWords")

                assertTrue("Expected 'podcast' in transcript: $fullText", "podcast" in lower)
                assertTrue("Expected 'android' in transcript: $fullText", "android" in lower)
                assertTrue("Expected 'whisper' in transcript: $fullText", "whisper" in lower)
                var prevStart = -1.0
                for (w in out.words) {
                    assertTrue("Word start must be finite & >= 0: $w", w.start.isFinite() && w.start >= 0.0)
                    assertTrue("Word end must be >= start: $w", w.end.isFinite() && w.end >= w.start)
                    assertTrue("Word timestamps should be roughly monotonic: prev=$prevStart cur=$w", w.start >= prevStart - 0.5)
                    prevStart = w.start
                }
            } finally {
                pcm.close()
            }

            // 2. Real podcast MP3 first 60s: verify natural speech transcript makes sense
            if (mp3.exists()) {
                val pcmPod = AudioDecoder.decodeRange(mp3.absolutePath, 0.0, 60.0)
                try {
                    val t0 = System.nanoTime()
                    val out = t.transcribe(pcmPod, vadModelPath = vad.absolutePath)
                    val ms = (System.nanoTime() - t0) / 1_000_000L
                    val text = out.words.joinToString(" ") { it.text.trim() }
                    Log.i("HushCastBench", "SANITY_PODCAST ms=$ms words=${out.words.size} text=${text.take(260)}")
                    assertTrue("Podcast 60s should yield >50 words, got ${out.words.size}", out.words.size > 50)
                } finally {
                    pcmPod.close()
                }
            }
        } finally {
            t.close()
        }
    }
}

package app.hushpod.automute.engine

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File

data class ModelPaths(
    val whisperBaseEn: File,
    val whisperTinyEn: File,
    val whisperSmallEn: File,
    val sileroVad: File,
    val qwenEmbedder: File,
    val adTagger: File,
    val parakeetDir: File,
    val sileroVadOnnx: File
) {
    fun isParakeetReady(): Boolean =
        listOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt").all { name ->
            val f = File(parakeetDir, name)
            f.exists() && f.length() > 0L
        }

    fun whisperFileFor(tier: WhisperModelTier): File = when (tier) {
        WhisperModelTier.FAST -> whisperTinyEn
        WhisperModelTier.BALANCED -> whisperBaseEn
        WhisperModelTier.BEST_ACCURACY -> whisperSmallEn
    }
}

data class ModelDownloadProgress(
    val modelName: String,
    val bytesDownloaded: Long,
    val totalBytes: Long
)

/**
 * Manages on-device AI models (~467 MB total with quantized models, Wi-Fi opt-in):
 * - ggml-base.en-q5_1.bin (~57 MB)
 * - ggml-tiny.en-q5_1.bin (~31 MB, optional fast mode)
 * - ggml-silero-v5.1.2.bin (~0.9 MB)
 * - Qwen3-Embedding-0.6B-q4_k_m.gguf (~376 MB, optional ad detection)
 * - ad_tagger.onnx (~12 MB, optional ad detection)
 */
class ModelManager(private val context: Context) {
    private val modelsDir: File
        get() = File(context.noBackupFilesDir, "hushcast_models").apply { mkdirs() }

    fun getPaths(): ModelPaths = ModelPaths(
        whisperBaseEn = File(modelsDir, "ggml-base.en-q5_1.bin"),
        whisperTinyEn = File(modelsDir, "ggml-tiny.en-q5_1.bin"),
        whisperSmallEn = File(modelsDir, "ggml-small.en-q5_1.bin"),
        sileroVad = File(modelsDir, "ggml-silero-v5.1.2.bin"),
        qwenEmbedder = File(modelsDir, "Qwen3-Embedding-0.6B-q4_k_m.gguf"),
        adTagger = File(modelsDir, "ad_tagger.onnx"),
        parakeetDir = File(modelsDir, "parakeet_110m_tdt"),
        sileroVadOnnx = File(modelsDir, "silero_vad_v5.onnx")
    )

    fun areParakeetModelsReady(): Boolean {
        val p = getPaths()
        return p.isParakeetReady() &&
            p.sileroVadOnnx.exists() &&
            p.sileroVadOnnx.length() == ParakeetTranscriber.SILERO_VAD_ONNX_SIZE
    }

    fun isTierModelReady(tier: WhisperModelTier): Boolean {
        val p = getPaths()
        val file = p.whisperFileFor(tier)
        return file.exists() && file.length() == tier.modelSizeBytes
    }

    fun areWordMuteModelsReady(tier: WhisperModelTier = HushCastPrefs.getWhisperModelTier(context)): Boolean {
        if (areParakeetModelsReady()) return true
        val p = getPaths()
        val vadReady = p.sileroVad.exists() && p.sileroVad.length() == Transcriber.SILERO_VAD_SIZE
        return isTierModelReady(tier) && vadReady
    }

    fun isTinyModelReady(): Boolean = isTierModelReady(WhisperModelTier.FAST)

    fun areAdModelsReady(): Boolean {
        val p = getPaths()
        return p.qwenEmbedder.exists() && p.qwenEmbedder.length() == Embedder.MODEL_SIZE &&
            p.adTagger.exists() && p.adTagger.length() > 0L
    }

    fun areAllModelsReady(tier: WhisperModelTier = HushCastPrefs.getWhisperModelTier(context)): Boolean =
        areWordMuteModelsReady(tier) && areAdModelsReady()

    /**
     * True when any legacy Whisper / ggml Silero VAD files are still on disk.
     */
    fun hasLegacyWhisperModels(): Boolean {
        val p = getPaths()
        return listOf(p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad)
            .any { it.exists() && it.length() > 0L }
    }

    /**
     * True for existing 1.0.9 users who have Whisper models on disk but haven't upgraded
     * to the Parakeet 110M TDT speech engine yet.
     */
    fun needsParakeetUpgrade(): Boolean = !areParakeetModelsReady() && hasLegacyWhisperModels()

    /**
     * Deletes legacy Whisper models once Parakeet 110M TDT is verified on disk so upgraded
     * users reclaim storage automatically.
     */
    fun cleanupLegacyWhisperModels() {
        if (!areParakeetModelsReady()) return
        val p = getPaths()
        listOf(p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad).forEach { f ->
            if (f.exists()) f.delete()
            val part = File(f.parentFile, "${f.name}.part")
            if (part.exists()) part.delete()
        }
    }

    /**
     * True only when the user has previously downloaded on-device models (including legacy
     * Whisper models or incomplete files) that should be upgraded/repaired — never true for brand-new users.
     */
    fun hasOutdatedOrIncompleteModels(): Boolean {
        if (needsParakeetUpgrade()) return true
        if (areWordMuteModelsReady()) return false
        val dir = File(context.noBackupFilesDir, "hushcast_models")
        if (!dir.exists()) return false
        return dir.listFiles()?.any { it.isFile && it.length() > 0L } == true
    }

    fun totalDownloadedBytes(): Long {
        val p = getPaths()
        val parakeetBytes = if (p.parakeetDir.exists()) {
            p.parakeetDir.listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
        } else 0L
        return parakeetBytes + listOf(
            p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad,
            p.sileroVadOnnx, p.qwenEmbedder, p.adTagger
        )
            .filter { it.exists() }
            .sumOf { it.length() }
    }

    fun taggerFile(): File {
        val p = getPaths()
        if (p.adTagger.exists() && p.adTagger.length() > 0L) {
            return p.adTagger
        }
        error("Ad tagger model not downloaded. Download models in HushPod setup.")
    }

    fun loadTaggerBytes(): ByteArray = taggerFile().readBytes()

    fun ensureTierModel(
        tier: WhisperModelTier,
        shouldAbort: () -> Boolean = { false },
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): ModelPaths {
        val p = getPaths()
        when (tier) {
            WhisperModelTier.FAST -> Downloads.fetch(
                Transcriber.TINY_EN_URL,
                p.whisperTinyEn,
                Transcriber.TINY_EN_SHA256,
                shouldAbort,
                expectedSize = Transcriber.TINY_EN_SIZE
            ) { done, total ->
                onProgress(ModelDownloadProgress("Fast speech model (31 MB)", done, total))
            }
            WhisperModelTier.BALANCED -> Downloads.fetch(
                Transcriber.BASE_EN_URL,
                p.whisperBaseEn,
                Transcriber.BASE_EN_SHA256,
                shouldAbort,
                expectedSize = Transcriber.BASE_EN_SIZE
            ) { done, total ->
                onProgress(ModelDownloadProgress("Balanced speech model (57 MB)", done, total))
            }
            WhisperModelTier.BEST_ACCURACY -> Downloads.fetch(
                Transcriber.SMALL_EN_URL,
                p.whisperSmallEn,
                Transcriber.SMALL_EN_SHA256,
                shouldAbort,
                expectedSize = Transcriber.SMALL_EN_SIZE
            ) { done, total ->
                onProgress(ModelDownloadProgress("Best accuracy speech model (190 MB)", done, total))
            }
        }
        return p
    }

    fun ensureWordMuteModels(
        shouldAbort: () -> Boolean = { false },
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): ModelPaths {
        pruneUnknownModelFiles()
        val p = getPaths()
        if (!p.isParakeetReady()) {
            val archive = File(modelsDir, "parakeet_110m_tdt.tar.bz2")
            Downloads.fetch(
                ParakeetTranscriber.ARCHIVE_URL,
                archive,
                ParakeetTranscriber.ARCHIVE_SHA256,
                shouldAbort,
                expectedSize = ParakeetTranscriber.ARCHIVE_SIZE
            ) { done, total ->
                onProgress(ModelDownloadProgress("Parakeet 110M speech model (103 MB)", done, total))
            }
            extractParakeetArchive(archive, p.parakeetDir)
            archive.delete()
        }
        Downloads.fetch(
            ParakeetTranscriber.SILERO_VAD_ONNX_URL,
            p.sileroVadOnnx,
            ParakeetTranscriber.SILERO_VAD_ONNX_SHA256,
            shouldAbort,
            expectedSize = ParakeetTranscriber.SILERO_VAD_ONNX_SIZE,
            verifyExistingSha = true
        ) { done, total ->
            onProgress(ModelDownloadProgress("Voice detector (2.3 MB)", done, total))
        }
        cleanupLegacyWhisperModels()
        return p
    }

    private fun extractParakeetArchive(archive: File, destDir: File) {
        destDir.mkdirs()
        val wanted = setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt")
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(archive.inputStream()))).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val fileName = File(entry.name).name
                    if (fileName in wanted) {
                        val outFile = File(destDir, fileName)
                        val tmpFile = File(destDir, "$fileName.tmp")
                        tmpFile.outputStream().use { out -> tar.copyTo(out) }
                        if (!tmpFile.renameTo(outFile)) {
                            tmpFile.copyTo(outFile, overwrite = true)
                            tmpFile.delete()
                        }
                    }
                }
                entry = tar.nextEntry
            }
        }
    }

    fun ensureTinyModel(
        shouldAbort: () -> Boolean = { false },
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): ModelPaths = ensureTierModel(WhisperModelTier.FAST, shouldAbort, onProgress)

    fun ensureAllModels(
        shouldAbort: () -> Boolean = { false },
        includeAdModels: Boolean = true,
        onProgress: (ModelDownloadProgress) -> Unit = {}
    ): ModelPaths {
        val p = ensureWordMuteModels(shouldAbort, onProgress)
        if (includeAdModels) {
            Downloads.fetch(
                Tagger.TAGGER_URL,
                p.adTagger,
                Tagger.TAGGER_SHA256,
                shouldAbort,
                verifyExistingSha = true
            ) { done, total ->
                onProgress(ModelDownloadProgress("Ad Tagger ONNX (12 MB)", done, total))
            }
            Downloads.fetch(
                Embedder.MODEL_URL,
                p.qwenEmbedder,
                Embedder.MODEL_SHA256,
                shouldAbort,
                expectedSize = Embedder.MODEL_SIZE
            ) { done, total ->
                onProgress(ModelDownloadProgress("Qwen3 Embedder Q4 (376 MB)", done, total))
            }
        }
        return p
    }

    fun deleteAllModels() {
        modelsDir.deleteRecursively()
    }

    /**
     * Deletes retired/unknown model files and stale .part files from [modelsDir] while preserving
     * active models and their in-progress resumable .part files.
     */
    private fun pruneUnknownModelFiles() {
        val p = getPaths()
        val keepNames = buildSet {
            listOf(
                p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad,
                p.sileroVadOnnx, p.qwenEmbedder, p.adTagger
            ).forEach { f ->
                add(f.name)
                add(f.name + ".part")
            }
            add("parakeet_110m_tdt.tar.bz2")
            add("parakeet_110m_tdt.tar.bz2.part")
        }
        modelsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in keepNames) {
                file.delete()
            }
        }
    }

    companion object {
        /** Parakeet 110M TDT (~103 MB dl / ~130 MB disk) + Silero VAD (2.3 MB) + Qwen3 Q4 (376 MB) + Ad Tagger (12 MB). */
        const val PARAKEET_BUNDLE_ESTIMATED_BYTES: Long = 500L * 1024L * 1024L
    }
}

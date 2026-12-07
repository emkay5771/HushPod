package app.hushpod.automute.engine

import android.content.Context
import java.io.File

data class ModelPaths(
    val whisperBaseEn: File,
    val whisperTinyEn: File,
    val whisperSmallEn: File,
    val sileroVad: File,
    val qwenEmbedder: File,
    val adTagger: File
) {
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
        adTagger = File(modelsDir, "ad_tagger.onnx")
    )

    fun isTierModelReady(tier: WhisperModelTier): Boolean {
        val p = getPaths()
        val file = p.whisperFileFor(tier)
        return file.exists() && file.length() == tier.modelSizeBytes
    }

    fun areWordMuteModelsReady(tier: WhisperModelTier = HushCastPrefs.getWhisperModelTier(context)): Boolean {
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
     * True only when the user has previously downloaded on-device models (including legacy or
     * outdated model files) that are no longer complete/current — never true for brand-new users.
     */
    fun hasOutdatedOrIncompleteModels(): Boolean {
        if (areWordMuteModelsReady()) return false
        val dir = File(context.noBackupFilesDir, "hushcast_models")
        if (!dir.exists()) return false
        return dir.listFiles()?.any { it.isFile && it.length() > 0L } == true
    }

    fun totalDownloadedBytes(): Long {
        val p = getPaths()
        return listOf(p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad, p.qwenEmbedder, p.adTagger)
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
        val tier = HushCastPrefs.getWhisperModelTier(context)
        val p = ensureTierModel(tier, shouldAbort, onProgress)
        Downloads.fetch(
            Transcriber.SILERO_VAD_URL,
            p.sileroVad,
            Transcriber.SILERO_VAD_SHA256,
            shouldAbort,
            expectedSize = Transcriber.SILERO_VAD_SIZE,
            verifyExistingSha = true
        ) { done, total ->
            onProgress(ModelDownloadProgress("Voice detector (1 MB)", done, total))
        }
        return p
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
            listOf(p.whisperBaseEn, p.whisperTinyEn, p.whisperSmallEn, p.sileroVad, p.qwenEmbedder, p.adTagger).forEach { f ->
                add(f.name)
                add(f.name + ".part")
            }
        }
        modelsDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in keepNames) {
                file.delete()
            }
        }
    }
}

package app.hushpod.automute.nativebridge

private fun readArmCpuFeatures(): Set<String> = try {
    java.io.File("/proc/cpuinfo").takeIf { it.canRead() }?.useLines { lines ->
        lines.firstOrNull { it.startsWith("Features", ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.lowercase()
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()
    } ?: emptySet()
} catch (_: Throwable) {
    emptySet()
}

internal object ArmCpuFeatures {
    private val features: Set<String> by lazy { readArmCpuFeatures() }
    val hasDotProd: Boolean by lazy { "asimddp" in features }
    val hasI8mm: Boolean by lazy {
        "i8mm" in features && "asimddp" in features && ("asimdhp" in features || "fphp" in features)
    }
}

private fun hasArmDotProd(features: Set<String>): Boolean = "asimddp" in features

private fun hasArmI8mm(features: Set<String>): Boolean =
    "i8mm" in features && "asimddp" in features && ("asimdhp" in features || "fphp" in features)

private fun loadNativeWithDotProd(baseName: String) {
    val features = readArmCpuFeatures()
    if (hasArmI8mm(features)) {
        try {
            System.loadLibrary("${baseName}_i8mm")
            return
        } catch (_: UnsatisfiedLinkError) {
        }
    }
    if (hasArmDotProd(features)) {
        try {
            System.loadLibrary("${baseName}_dp")
            return
        } catch (_: UnsatisfiedLinkError) {
        }
    }
    System.loadLibrary(baseName)
}

internal object AudioJni {
    val isAvailable: Boolean = try {
        System.loadLibrary("hushcast_audio")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    @JvmStatic
    external fun pcmNew(capacity: Int): Long

    @JvmStatic
    external fun pcmAppend(pcm: Long, x: FloatArray, offset: Int, count: Int)

    @JvmStatic
    external fun pcmSize(pcm: Long): Int

    @JvmStatic
    external fun pcmFree(pcm: Long)

    @JvmStatic
    external fun pcmKeepTail(pcm: Long, keepSamples: Int)

    @JvmStatic
    external fun pcmCopy(pcm: Long, startSample: Int, count: Int): FloatArray

    @JvmStatic
    external fun pcmRms(pcm: Long, startSample: Int, endSample: Int): Float

    @JvmStatic
    external fun resamplerNew(inRate: Int, outRate: Int): Long

    @JvmStatic
    external fun resamplerProcess(handle: Long, input: FloatArray, offset: Int, count: Int): FloatArray

    @JvmStatic
    external fun resamplerFinish(handle: Long): FloatArray

    @JvmStatic
    external fun resamplerFree(handle: Long)

    @JvmStatic
    external fun fftNew(n: Int): Long

    @JvmStatic
    external fun fftTransform(handle: Long, re: DoubleArray, im: DoubleArray, inverse: Boolean)

    @JvmStatic
    external fun fftFree(handle: Long)

    @JvmStatic
    external fun mp3Open(path: String): Long

    @JvmStatic
    external fun mp3SampleRate(handle: Long): Int

    @JvmStatic
    external fun mp3Channels(handle: Long): Int

    @JvmStatic
    external fun mp3TotalFrames(handle: Long): Long

    @JvmStatic
    external fun mp3ReadChunk(handle: Long, midOut: FloatArray, sideOut: FloatArray?): Int

    @JvmStatic
    external fun mp3Seek(handle: Long, frameIndex: Long): Boolean

    @JvmStatic
    external fun mp3Close(handle: Long)
}

internal object TaggerJni {
    init {
        // Load libonnxruntime.so first so dlopen("libonnxruntime.so") in tagger_jni.cpp resolves cleanly.
        runCatching { System.loadLibrary("onnxruntime") }
        System.loadLibrary("hushcast_audio")
    }

    @JvmStatic
    external fun loadFromFile(path: String, threads: Int): Long

    @JvmStatic
    external fun loadFromBytes(modelBytes: ByteArray, threads: Int): Long

    @JvmStatic
    external fun probs(
        handle: Long,
        emb: FloatArray,
        feats: FloatArray,
        n: Int,
        embDim: Int,
        featCount: Int
    ): FloatArray

    @JvmStatic
    external fun free(handle: Long)
}

internal object LlamaJni {
    init {
        loadNativeWithDotProd("hushcast_llama")
    }

    @JvmStatic
    external fun load(path: String, threads: Int): Long

    @JvmStatic
    external fun dim(handle: Long): Int

    @JvmStatic
    external fun embed(handle: Long, texts: Array<ByteArray>): FloatArray

    @JvmStatic
    external fun setThreads(handle: Long, threads: Int)

    @JvmStatic
    external fun free(handle: Long)
}

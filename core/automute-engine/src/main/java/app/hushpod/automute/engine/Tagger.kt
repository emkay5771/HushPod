package app.hushpod.automute.engine

import app.hushpod.automute.nativebridge.TaggerJni
import java.io.File

/**
 * The tagger (model/ad_tagger.onnx) through ONNX Runtime's C API via [TaggerJni],
 * sharing `libonnxruntime.so` with `sherpa-onnx`. Input: one 1024-float unit embedding
 * and one 28-float feature row per segment; output: 5 probabilities per segment, row-major,
 * columns in [Decoder.CLASSES] order. Small and fast; CPU is fine.
 */
class Tagger private constructor(
    private var handle: Long,
) : AutoCloseable {
    constructor(modelBytes: ByteArray) : this(
        TaggerJni.loadFromBytes(modelBytes, CpuTopology.performanceCoreCount().coerceAtLeast(1))
    )

    constructor(modelFile: File) : this(
        TaggerJni.loadFromFile(modelFile.absolutePath, CpuTopology.performanceCoreCount().coerceAtLeast(1))
    )

    fun probs(emb: FloatArray, feats: FloatArray): FloatArray {
        check(handle != 0L) { "Tagger closed" }
        val n = feats.size / SegmentFeatures.COUNT
        require(emb.size == n * EMB_DIM) { "need $n x $EMB_DIM embeddings, got ${emb.size} floats" }
        if (n == 0) return FloatArray(0)
        return TaggerJni.probs(handle, emb, feats, n, EMB_DIM, SegmentFeatures.COUNT)
    }

    override fun close() {
        val h = handle
        if (h != 0L) {
            handle = 0L
            TaggerJni.free(h)
        }
    }

    companion object {
        const val EMB_DIM = 1024
        const val TAGGER_URL = "https://raw.githubusercontent.com/emkay5771/HushCast/5f3b525c2f69763ab9bec3f0c4f9b3e6f68eb0be/model/ad_tagger.onnx"
        const val TAGGER_SHA256 = "c58f1db750e9148b337311642af0bdcf5a352dc9984c1cd2c8f197cdbc4bd351"
        const val TAGGER_SIZE = 11_867_080L
    }
}

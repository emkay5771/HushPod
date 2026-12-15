package app.hushpod.automute

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.hushpod.automute.engine.SegmentFeatures
import app.hushpod.automute.engine.Tagger
import app.hushpod.automute.nativebridge.AudioJni
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class NativeLibrariesSmokeTest {

    @Test
    fun audioJni_loadsAndAppendsPcmSamples() {
        assertTrue("libhushcast_audio.so must load cleanly", AudioJni.isAvailable)
        val pcm = AudioJni.pcmNew(256)
        assertTrue(pcm != 0L)
        try {
            val samples = FloatArray(128) { idx -> (idx / 128f) - 0.5f }
            AudioJni.pcmAppend(pcm, samples, 0, samples.size)
            assertEquals(128, AudioJni.pcmSize(pcm))
        } finally {
            AudioJni.pcmFree(pcm)
        }
    }

    @Test
    fun sherpaOnnx_jniLoadsCleanly() {
        System.loadLibrary("onnxruntime")
        System.loadLibrary("sherpa-onnx-jni")
        val cls = Class.forName("com.k2fsa.sherpa.onnx.OfflineRecognizer")
        assertTrue(cls.name.endsWith("OfflineRecognizer"))
    }

    @Test
    fun tagger_runsInferenceViaSharedOnnxRuntimeCApi() {
        val modelFile = File("/data/local/tmp/ad_tagger.onnx")
        assumeTrue("Push model/ad_tagger.onnx to /data/local/tmp/ad_tagger.onnx to run real inference", modelFile.exists())

        Tagger(modelFile).use { tagger ->
            val emb = FloatArray(Tagger.EMB_DIM) { 0.01f }
            val feats = FloatArray(SegmentFeatures.COUNT) { 0.1f }
            val probs = tagger.probs(emb, feats)
            assertEquals(5, probs.size)
            probs.forEach { p ->
                assertTrue("Probability must be finite: $p", p.isFinite())
                assertTrue("Probability must be in [0, 1]: $p", p in 0f..1f)
            }
        }
    }
}

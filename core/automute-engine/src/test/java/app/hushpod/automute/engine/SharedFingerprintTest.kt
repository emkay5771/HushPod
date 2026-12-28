package app.hushpod.automute.engine

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * The phone, the browser and the worker must make the same fingerprint from the same sound.
 * shared/fingerprint-test-cases.json is also read by web-player/test/fingerprint.test.mjs and
 * desktop-worker/tests/test_fingerprint_shared.py.
 */
class SharedFingerprintTest {

    private val cases: List<JSONObject> = run {
        val file = listOf("../../shared", "../shared", "shared").map { File(it, "fingerprint-test-cases.json") }.first { it.exists() }
        JSONObject(file.readText()).getJSONArray("cases").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    }

    /** Same steps as desktop-worker/tests/fingerprint_recipe.py. */
    private fun buildPcm(recipe: JSONArray): FloatArray {
        val out = ArrayList<Float>()
        for (r in 0 until recipe.length()) {
            val part = recipe.getJSONArray(r)
            val count = part.getInt(1)
            val seed = part.getInt(2)
            if (part.getString(0) == "silence") {
                repeat(count) { out.add(0f) }
                continue
            }
            var s = seed.toLong()
            for (i in 0 until count) {
                s = (s * 1664525L + 1013904223L) and 0xFFFFFFFFL
                val noise = (s ushr 16).toInt() - 32768
                val halfPeriod = 8 + ((i / 4000) * 5 + seed) % 29
                val tone = if ((i / halfPeriod) % 2 == 0) 9000 else -9000
                out.add((tone + Math.floorDiv(noise, 16)) / 32768f)
            }
        }
        return out.toFloatArray()
    }

    private fun check(case: JSONObject, fp: AudioFingerprinter.Fingerprint) {
        val name = case.getString("name")
        val expected = case.getJSONArray("hashes")
        assertEquals(name, case.getLong("durationMs"), fp.durationMs)
        assertArrayEquals(
            name,
            IntArray(expected.length()) { expected.getInt(it) },
            IntArray(fp.hashes.size) { fp.hashes[it].toInt() and 0xFFFF }
        )
        assertEquals(name, case.getString("active"), fp.active.joinToString("") { if (it) "1" else "0" })
    }

    @Test
    fun samePcm_givesTheSharedFingerprint() = cases.forEach { check(it, AudioFingerprinter.compute(buildPcm(it.getJSONArray("recipe")))) }

    @Test
    fun audioInUnevenPieces_givesTheSameFingerprint() = cases.forEach { case ->
        val pcm = buildPcm(case.getJSONArray("recipe"))
        AudioFingerprinter.Streaming().use { streaming ->
            var at = 0
            var n = 1
            while (at < pcm.size) {
                streaming.push(pcm.copyOfRange(at, minOf(pcm.size, at + n)))
                at += n
                n = (n * 7 + 3) % 9001
            }
            check(case, streaming.finish())
        }
    }

    @Test
    fun bytesFromPython_areReadTheSame_andWrittenBackUnchanged() = cases.forEach { case ->
        val bytes = Base64.getDecoder().decode(case.getString("bytesBase64"))
        val fp = AudioFingerprinter.Fingerprint.fromCompressedBytes(bytes, "", "")
        check(case, fp)
        check(case, AudioFingerprinter.Fingerprint.fromCompressedBytes(fp.toCompressedBytes(), "", ""))
    }
}

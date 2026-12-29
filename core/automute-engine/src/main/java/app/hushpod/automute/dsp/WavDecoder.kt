package app.hushpod.automute.dsp

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Reads 16-bit PCM WAV files, mixing stereo down to mono. */
object WavDecoder {
    class Sound(val samples: FloatArray, val sampleRateHz: Int)

    /** Null when [bytes] isn't a 16-bit PCM WAV file. */
    fun decode(bytes: ByteArray): Sound? {
        if (bytes.size < 12 || !bytes.hasTag(0, "RIFF") || !bytes.hasTag(8, "WAVE")) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var channels = 0
        var rate = 0
        var at = 12
        while (at + 8 <= bytes.size) {
            val start = at + 8
            val size = buffer.getInt(at + 4).toLong() and 0xFFFFFFFFL
            if (bytes.hasTag(at, "fmt ") && size >= 16 && start + 16 <= bytes.size) {
                val format = buffer.getShort(start).toInt() and 0xFFFF
                if (format != PCM && format != EXTENSIBLE || buffer.getShort(start + 14).toInt() != 16) return null
                channels = buffer.getShort(start + 2).toInt()
                rate = buffer.getInt(start + 4)
            } else if (bytes.hasTag(at, "data")) {
                if (channels < 1 || rate < 1) return null
                val frames = (minOf(size, (bytes.size - start).toLong()) / (2 * channels)).toInt()
                if (frames == 0) return null
                val samples = FloatArray(frames) { frame ->
                    var sum = 0f
                    for (c in 0 until channels) sum += buffer.getShort(start + 2 * (frame * channels + c))
                    sum / channels / 32768f
                }
                return Sound(samples, rate)
            }
            // Parts with an odd length are followed by an empty byte.
            val next = start + size + (size and 1L)
            if (next > bytes.size) return null
            at = next.toInt()
        }
        return null
    }

    private const val PCM = 1
    private const val EXTENSIBLE = 0xFFFE

    private fun ByteArray.hasTag(at: Int, tag: String) = tag.indices.all { this[at + it].toInt() == tag[it].code }
}

package app.hushpod.automute.dsp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavDecoderTest {
    private fun part(tag: String, body: ByteArray, size: Int = body.size): ByteArray =
        tag.toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(size).array() + body +
            ByteArray(body.size and 1)

    private fun format(channels: Int, rate: Int, bits: Int = 16, kind: Int = 1): ByteArray =
        part(
            "fmt ",
            ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(kind.toShort()).putShort(channels.toShort()).putInt(rate)
                .putInt(rate * channels * bits / 8).putShort((channels * bits / 8).toShort()).putShort(bits.toShort())
                .array()
        )

    private fun samples(vararg values: Int): ByteArray =
        ByteBuffer.allocate(values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            .apply { values.forEach { putShort(it.toShort()) } }.array()

    private fun wav(vararg parts: ByteArray): ByteArray =
        part("RIFF", parts.fold("WAVE".toByteArray()) { all, next -> all + next })

    @Test
    fun `mono samples keep their rate and level`() {
        val sound = WavDecoder.decode(wav(format(1, 44100), part("data", samples(0, 16384, -32768))))!!
        assertEquals(44100, sound.sampleRateHz)
        assertArrayEquals(floatArrayOf(0f, 0.5f, -1f), sound.samples, 0f)
    }

    @Test
    fun `stereo is mixed to mono`() {
        val sound = WavDecoder.decode(wav(format(2, 48000), part("data", samples(16384, 0, -16384, -16384))))!!
        assertEquals(48000, sound.sampleRateHz)
        assertArrayEquals(floatArrayOf(0.25f, -0.5f), sound.samples, 0f)
    }

    @Test
    fun `other parts are skipped, odd lengths included`() {
        val file = wav(part("LIST", ByteArray(3)), format(1, 22050), part("fact", ByteArray(4)), part("data", samples(16384)))
        assertArrayEquals(floatArrayOf(0.5f), WavDecoder.decode(file)!!.samples, 0f)
    }

    @Test
    fun `a file that was cut short plays what's there`() {
        val file = wav(format(1, 44100), part("data", samples(16384, 16384), size = 4000))
        assertEquals(2, WavDecoder.decode(file)!!.samples.size)
    }

    @Test
    fun `anything else is refused`() {
        assertNull(WavDecoder.decode(ByteArray(0)))
        assertNull(WavDecoder.decode("not a sound at all".toByteArray()))
        assertNull(WavDecoder.decode(wav(format(1, 44100, bits = 8), part("data", ByteArray(4)))))
        assertNull(WavDecoder.decode(wav(format(1, 44100, kind = 3), part("data", ByteArray(4)))))
        assertNull(WavDecoder.decode(wav(part("data", samples(1)))))
        assertNull(WavDecoder.decode(wav(format(1, 44100))))
        assertNull(WavDecoder.decode(wav(format(1, 44100), part("junk", ByteArray(2), size = -2), part("data", samples(1)))))
    }
}

package app.hushpod.local

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4ChaptersTest {
    private fun source(data: ByteArray) = object : ByteSource {
        override val size = data.size.toLong()
        override fun read(position: Long, length: Int): ByteArray {
            if (position < 0 || length < 0 || position + length > data.size) throw IOException("past the end")
            return data.copyOfRange(position.toInt(), position.toInt() + length)
        }
    }

    private fun bytes(write: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

    private fun box(type: String, vararg parts: ByteArray) = bytes {
        writeInt(8 + parts.sumOf { it.size })
        writeBytes(type)
        parts.forEach { write(it) }
    }

    private fun ints(vararg v: Int) = bytes { v.forEach(::writeInt) }

    private fun chpl(vararg chapters: Pair<Long, String>, count: Int = chapters.size) = box("chpl", bytes {
        writeInt(0x01000000); writeInt(0); writeByte(count)
        for ((ms, title) in chapters) {
            writeLong(ms * 10_000L)
            title.toByteArray().let { writeByte(it.size); write(it) }
        }
    })

    /** A file whose audio track (1) points to a text track (2) with one title per sample. */
    private fun textTrackFile(titles: List<String>, seconds: Int, handler: String = "text"): ByteArray {
        val samples = titles.map { t -> bytes { t.toByteArray().let { writeShort(it.size); write(it) } } }
        val mdat = box("mdat", *samples.toTypedArray())
        fun tkhd(id: Int) = box("tkhd", ints(0, 0, 0, id))
        val table = box(
            "stbl",
            box("stts", ints(0, 1, samples.size, seconds * 1000)),
            box("stsz", ints(0, 0, samples.size), ints(*samples.map { it.size }.toIntArray())),
            box("stsc", ints(0, 1, 1, samples.size, 1)),
            box("stco", ints(0, 1, 8))
        )
        val text = box(
            "trak", tkhd(2),
            box(
                "mdia", box("mdhd", ints(0, 0, 0, 1000, 0)),
                box("hdlr", ints(0, 0), handler.toByteArray(), ints(0)), box("minf", table)
            )
        )
        return mdat + box("moov", box("trak", tkhd(1), box("tref", box("chap", ints(2)))), text)
    }

    @Test
    fun `reads the list in the user data`() {
        val file = box("ftyp", ints(0)) + box("moov", box("udta", chpl(0L to "Opening", 61_500L to "Hörprobe")))
        assertEquals(
            listOf(0L to "Opening", 61_500L to "Hörprobe"),
            Mp4Chapters.read(source(file)).map { it.startTimeMs to it.title }
        )
    }

    @Test
    fun `reads the text track`() {
        assertEquals(
            listOf(0L to "One", 90_000L to "Two", 180_000L to "Three"),
            Mp4Chapters.read(source(textTrackFile(listOf("One", "Two", "Three"), 90))).map { it.startTimeMs to it.title }
        )
    }

    @Test
    fun `a track of pictures gives no titles`() {
        assertTrue(Mp4Chapters.read(source(textTrackFile(listOf("One", "Two"), 90, handler = "vide"))).isEmpty())
    }

    @Test
    fun `one chapter is no chapter list`() {
        assertTrue(Mp4Chapters.read(source(box("moov", box("udta", chpl(0L to "All"))))).isEmpty())
    }

    @Test
    fun `broken files give nothing or what is there, and never crash`() {
        assertTrue(Mp4Chapters.read(source(ByteArray(0))).isEmpty())
        assertTrue(Mp4Chapters.read(source("not an mp4 at all".toByteArray())).isEmpty())
        val promisedMore = box("moov", box("udta", chpl(0L to "A", 1_000L to "B", count = 200)))
        assertEquals(2, Mp4Chapters.read(source(promisedMore)).size)
        val whole = textTrackFile(listOf("One", "Two", "Three"), 90)
        for (cut in whole.indices) Mp4Chapters.read(source(whole.copyOf(cut)))
        // Any single damaged byte.
        for (i in whole.indices) Mp4Chapters.read(source(whole.copyOf().also { it[i] = 0xFF.toByte() }))
    }
}

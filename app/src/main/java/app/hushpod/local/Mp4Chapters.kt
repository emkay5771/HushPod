package app.hushpod.local

import app.hushpod.api.chapters.PodcastChapter
import java.io.IOException
import java.nio.charset.Charset

/** Random access to a file, so a 600 MB book isn't read from start to end to find its chapter list. */
interface ByteSource {
    val size: Long

    /** Reads exactly [length] bytes from [position]; throws when the file ends first. */
    fun read(position: Long, length: Int): ByteArray
}

/**
 * The chapters saved in an M4B or M4A audiobook. There are two ways to save them, and many files have both:
 *  - a text track that the audio track points to (QuickTime, Apple Books, iTunes);
 *  - a list called `chpl` in the file's user data (Nero; most converters). It holds 255 chapters at most.
 *
 * The files come from anywhere, so every count and size in them is checked before it is used.
 */
object Mp4Chapters {
    private const val MAX_CHAPTERS = 5_000
    private const val MAX_TABLE_BYTES = 8 * 1024 * 1024
    private const val MAX_TITLE_BYTES = 4_096

    private class Box(val type: String, val start: Long, val end: Long)

    /** Empty when the file has no chapters or isn't a readable MP4. */
    fun read(source: ByteSource): List<PodcastChapter> = try {
        val moov = boxes(source, 0L, source.size).firstOrNull { it.type == "moov" }
        if (moov == null) {
            emptyList()
        } else {
            val fromTrack = runCatching { textTrack(source, moov) }.getOrDefault(emptyList())
            val fromList = runCatching { nero(source, moov) }.getOrDefault(emptyList())
            // The track wins a tie: it's the one players show, and it isn't cut off at 255.
            if (fromList.size > fromTrack.size) fromList else fromTrack
        }
    } catch (_: IOException) {
        emptyList()
    }

    private fun boxes(source: ByteSource, from: Long, to: Long): List<Box> {
        val out = ArrayList<Box>()
        var at = from
        while (at + 8 <= to && out.size < 1_000) {
            val head = Bytes(source.read(at, 8))
            var size = head.u32()
            val type = String(head.bytes(4), Charsets.ISO_8859_1)
            var headLength = 8L
            if (size == 1L) {
                if (at + 16 > to) break
                size = Bytes(source.read(at + 8, 8)).i64()
                headLength = 16L
            } else if (size == 0L) {
                size = to - at
            }
            if (size < headLength || size > to - at) break
            out += Box(type, at + headLength, at + size)
            at += size
        }
        return out
    }

    private fun child(source: ByteSource, parent: Box, vararg path: String): Box? {
        var box = parent
        for (type in path) {
            box = boxes(source, box.start, box.end).firstOrNull { it.type == type } ?: return null
        }
        return box
    }

    private fun content(source: ByteSource, box: Box): Bytes {
        val length = box.end - box.start
        if (length > MAX_TABLE_BYTES) throw IOException("Box ${box.type} is too large")
        return Bytes(source.read(box.start, length.toInt()))
    }

    // ---- Nero list ----

    private fun nero(source: ByteSource, moov: Box): List<PodcastChapter> {
        val box = child(source, moov, "udta", "chpl") ?: return emptyList()
        val b = content(source, box)
        val version = b.u8()
        b.skip(3)
        if (version > 0) b.skip(4)
        val count = b.u8()
        val out = ArrayList<PodcastChapter>(count)
        repeat(count) {
            if (b.left < 9) return@repeat
            val start = b.i64() / 10_000L // in units of 100 nanoseconds
            val length = b.u8()
            if (b.left < length) return@repeat
            out += PodcastChapter(startTimeMs = start.coerceAtLeast(0L), title = text(b.bytes(length)))
        }
        return clean(out)
    }

    // ---- Text track ----

    private fun textTrack(source: ByteSource, moov: Box): List<PodcastChapter> {
        val tracks = boxes(source, moov.start, moov.end).filter { it.type == "trak" }
        val chapterIds = tracks.flatMapTo(HashSet()) { trak ->
            val chap = child(source, trak, "tref", "chap") ?: return@flatMapTo emptyList<Long>()
            val b = content(source, chap)
            List((b.left / 4).coerceAtMost(16)) { b.u32() }
        }
        if (chapterIds.isEmpty()) return emptyList()
        for (trak in tracks) {
            if (trackId(source, trak) !in chapterIds) continue
            // A book can also point to a track of chapter pictures: only text gives titles.
            val handler = child(source, trak, "mdia", "hdlr")?.let { content(source, it) } ?: continue
            handler.skip(8)
            if (String(handler.bytes(4), Charsets.ISO_8859_1) !in setOf("text", "sbtl")) continue
            val chapters = titlesOf(source, trak)
            if (chapters.isNotEmpty()) return chapters
        }
        return emptyList()
    }

    private fun trackId(source: ByteSource, trak: Box): Long {
        val b = child(source, trak, "tkhd")?.let { content(source, it) } ?: return -1L
        val version = b.u8()
        b.skip(3 + if (version == 1) 16 else 8)
        return b.u32()
    }

    private fun titlesOf(source: ByteSource, trak: Box): List<PodcastChapter> {
        val head = child(source, trak, "mdia", "mdhd")?.let { content(source, it) } ?: return emptyList()
        val version = head.u8()
        head.skip(3 + if (version == 1) 16 else 8)
        val perSecond = head.u32()
        if (perSecond <= 0L) return emptyList()
        val table = child(source, trak, "mdia", "minf", "stbl") ?: return emptyList()

        val sizes = child(source, table, "stsz")?.let { sampleSizes(content(source, it)) } ?: return emptyList()
        val starts = child(source, table, "stts")?.let { sampleStarts(content(source, it), sizes.size) } ?: return emptyList()
        val offsets = sampleOffsets(source, table, sizes) ?: return emptyList()

        val out = ArrayList<PodcastChapter>(sizes.size)
        for (i in 0 until minOf(sizes.size, starts.size, offsets.size)) {
            val size = sizes[i]
            if (size < 2 || size > MAX_TITLE_BYTES) continue
            if (offsets[i] < 0L || offsets[i] + size > source.size) continue
            val b = Bytes(source.read(offsets[i], size.toInt()))
            val length = b.u16().coerceAtMost(b.left)
            out += PodcastChapter(startTimeMs = starts[i] * 1_000L / perSecond, title = text(b.bytes(length)))
        }
        return clean(out)
    }

    private fun sampleSizes(b: Bytes): List<Long> {
        b.skip(4)
        val same = b.u32()
        val count = b.u32().coerceAtMost(MAX_CHAPTERS.toLong()).toInt()
        if (same > 0L) return List(count) { same }
        return List(count.coerceAtMost(b.left / 4)) { b.u32() }
    }

    /** When each sample starts, in the track's own units. */
    private fun sampleStarts(b: Bytes, samples: Int): List<Long> {
        b.skip(4)
        val runs = b.u32()
        val out = ArrayList<Long>(samples)
        var at = 0L
        var run = 0L
        while (run < runs && b.left >= 8 && out.size < samples) {
            val count = b.u32()
            val length = b.u32()
            var i = 0L
            while (i < count && out.size < samples) {
                out += at
                at += length
                i++
            }
            run++
        }
        return out
    }

    /** Where each sample is in the file: samples are packed into chunks, and the chunks' places are listed. */
    private fun sampleOffsets(source: ByteSource, table: Box, sizes: List<Long>): List<Long>? {
        val chunks: List<Long> = child(source, table, "stco")?.let { box ->
            val b = content(source, box)
            b.skip(4)
            List(b.u32().coerceAtMost((b.left / 4).toLong()).toInt()) { b.u32() }
        } ?: child(source, table, "co64")?.let { box ->
            val b = content(source, box)
            b.skip(4)
            List(b.u32().coerceAtMost((b.left / 8).toLong()).toInt()) { b.i64() }
        } ?: return null
        val b = child(source, table, "stsc")?.let { content(source, it) } ?: return null
        b.skip(4)
        val runs = List(b.u32().coerceAtMost((b.left / 12).toLong()).toInt()) {
            val first = b.u32()
            val perChunk = b.u32()
            b.skip(4)
            first to perChunk
        }
        if (runs.isEmpty()) return null

        val out = ArrayList<Long>(sizes.size)
        var run = 0
        for (chunk in chunks.indices) {
            while (run + 1 < runs.size && runs[run + 1].first <= chunk + 1L) run++
            var at = chunks[chunk]
            var i = 0L
            while (i < runs[run].second && out.size < sizes.size) {
                out += at
                at += sizes[out.size - 1]
                i++
            }
            if (out.size >= sizes.size) break
        }
        return out
    }

    /** UTF-8, unless the text says it's UTF-16. */
    private fun text(raw: ByteArray): String {
        val utf16: Charset? = when {
            raw.size < 2 -> null
            raw[0] == 0xFE.toByte() && raw[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            raw[0] == 0xFF.toByte() && raw[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            else -> null
        }
        val text = if (utf16 != null) String(raw, 2, raw.size - 2, utf16) else String(raw, Charsets.UTF_8)
        return text.trim { it <= ' ' }
    }

    /** One entry isn't a chapter list: it's the whole book. */
    private fun clean(chapters: List<PodcastChapter>): List<PodcastChapter> =
        chapters.sortedBy { it.startTimeMs }.distinctBy { it.startTimeMs }.takeIf { it.size > 1 }.orEmpty()

    private class Bytes(private val data: ByteArray) {
        private var at = 0
        val left: Int get() = data.size - at

        private fun need(count: Int) {
            if (count < 0 || left < count) throw IOException("The file ends too early")
        }

        fun skip(count: Int) {
            need(count)
            at += count
        }

        fun bytes(count: Int): ByteArray {
            need(count)
            at += count
            return data.copyOfRange(at - count, at)
        }

        fun u8(): Int {
            need(1)
            return data[at++].toInt() and 0xFF
        }

        fun u16(): Int = (u8() shl 8) or u8()
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()
        fun i64(): Long = (u32() shl 32) or u32()
    }
}

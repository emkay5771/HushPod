package app.hushpod.automute.engine

/**
 * Methodology #3: Sub-Second Pre-Pass (Sponsor Chapters + Show-Notes Timestamps).
 *
 * Runs in < 1 ms before any Whisper or Qwen3 neural inference starts, emitting immediate
 * sponsor skip spans from:
 * 1. Native episode chapters tagged with sponsor/ad keywords.
 * 2. Timestamped lines in show notes / episode descriptions (e.g. `00:12:30 - Sponsor: Acme`
 *    or `[14:20 - 15:50] Ad break`).
 */
object ShowNotesPrePass {

    enum class Source {
        CHAPTER_TAG,
        SHOW_NOTES_TIMESTAMP
    }

    data class ChapterInput(
        val title: String,
        val startMs: Long,
        val endMs: Long
    )

    data class PrePassAdSpan(
        val startMs: Long,
        val endMs: Long,
        val label: String,
        val source: Source,
        val confidence: Float
    )

    private val SPONSOR_KEYWORDS = Regex(
        """\b(sponsor|sponsors|sponsored|ad\s*break|advertisement|commercial|promo|partner|brought\s+to\s+you|paid\s+promotion)\b""",
        RegexOption.IGNORE_CASE
    )

    // Matches range timestamps like "[05:10 - 06:40] Sponsor: Acme" or "12:30-14:00 Ad"
    private val RANGE_LINE_REGEX = Regex(
        """(?m)^\s*[\[(]?(\d{1,2}:\d{2}(?::\d{2})?)\s*[-–—]\s*(\d{1,2}:\d{2}(?::\d{2})?)[\])]?\s*[:\-–—]?\s*(.+?)\s*$"""
    )

    // Matches single timestamps like "00:12:30 - Sponsor: BetterHelp" or "(14:20) Squarespace Ad"
    private val SINGLE_LINE_REGEX = Regex(
        """(?m)^\s*[\[(]?(\d{1,2}:\d{2}(?::\d{2})?)[\])]?\s*[:\-–—]?\s*(.+?)\s*$"""
    )

    private const val DEFAULT_FALLBACK_AD_DURATION_MS = 60_000L
    private const val MAX_SINGLE_PREPASS_AD_MS = 300_000L

    fun parseTimestampMs(raw: String): Long? {
        val parts = raw.trim().split(":")
        return when (parts.size) {
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val s = parts[1].toLongOrNull() ?: return null
                if (s >= 60) return null
                (m * 60L + s) * 1000L
            }
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val s = parts[2].toLongOrNull() ?: return null
                if (m >= 60 || s >= 60) return null
                (h * 3600L + m * 60L + s) * 1000L
            }
            else -> null
        }
    }

    fun isSponsorTitle(title: String): Boolean = SPONSOR_KEYWORDS.containsMatchIn(title)

    fun extract(
        chapters: List<ChapterInput> = emptyList(),
        showNotes: String? = null,
        episodeDurationMs: Long = Long.MAX_VALUE
    ): List<PrePassAdSpan> {
        val results = ArrayList<PrePassAdSpan>()

        // 1. Native sponsor chapters
        for (ch in chapters) {
            if (ch.endMs > ch.startMs && isSponsorTitle(ch.title)) {
                val clampedEnd = ch.endMs.coerceAtMost(episodeDurationMs)
                if (clampedEnd > ch.startMs) {
                    results.add(
                        PrePassAdSpan(
                            startMs = ch.startMs,
                            endMs = clampedEnd,
                            label = ch.title.trim().ifEmpty { "Sponsor Chapter" },
                            source = Source.CHAPTER_TAG,
                            confidence = 0.95f
                        )
                    )
                }
            }
        }

        // 2. Show notes timestamps
        if (!showNotes.isNullOrBlank()) {
            // First collect all timestamped entries to infer end times for single-timestamp lines
            val rangeMatchedLines = HashSet<Int>()
            val lines = showNotes.lines()

            for ((lineIdx, line) in lines.withIndex()) {
                val m = RANGE_LINE_REGEX.find(line) ?: continue
                val startMs = parseTimestampMs(m.groupValues[1]) ?: continue
                val endMs = parseTimestampMs(m.groupValues[2]) ?: continue
                val title = m.groupValues[3].trim()
                rangeMatchedLines.add(lineIdx)
                if (endMs > startMs && isSponsorTitle(title)) {
                    results.add(
                        PrePassAdSpan(
                            startMs = startMs,
                            endMs = endMs.coerceAtMost(episodeDurationMs),
                            label = title,
                            source = Source.SHOW_NOTES_TIMESTAMP,
                            confidence = 0.90f
                        )
                    )
                }
            }

            // Collect all single-timestamp lines in order so we know the next chapter's startMs
            data class TsEntry(val startMs: Long, val title: String)
            val singleEntries = ArrayList<TsEntry>()
            for ((lineIdx, line) in lines.withIndex()) {
                if (lineIdx in rangeMatchedLines) continue
                val m = SINGLE_LINE_REGEX.find(line) ?: continue
                val startMs = parseTimestampMs(m.groupValues[1]) ?: continue
                val title = m.groupValues[2].trim()
                singleEntries.add(TsEntry(startMs, title))
            }
            singleEntries.sortBy { it.startMs }

            for (i in singleEntries.indices) {
                val cur = singleEntries[i]
                if (!isSponsorTitle(cur.title)) continue
                val nextStart = singleEntries.getOrNull(i + 1)?.startMs
                val rawEnd = when {
                    nextStart != null && nextStart > cur.startMs ->
                        (nextStart).coerceAtMost(cur.startMs + MAX_SINGLE_PREPASS_AD_MS)
                    else -> cur.startMs + DEFAULT_FALLBACK_AD_DURATION_MS
                }
                val endMs = rawEnd.coerceAtMost(episodeDurationMs)
                if (endMs > cur.startMs) {
                    results.add(
                        PrePassAdSpan(
                            startMs = cur.startMs,
                            endMs = endMs,
                            label = cur.title,
                            source = Source.SHOW_NOTES_TIMESTAMP,
                            confidence = 0.85f
                        )
                    )
                }
            }
        }

        // Deduplicate overlapping spans (prefer CHAPTER_TAG over SHOW_NOTES_TIMESTAMP)
        val sorted = results.sortedWith(
            compareBy<PrePassAdSpan> { it.startMs }.thenByDescending { it.confidence }
        )
        val deduped = ArrayList<PrePassAdSpan>(sorted.size)
        for (span in sorted) {
            val prev = deduped.lastOrNull()
            if (prev != null && span.startMs < prev.endMs) {
                if (span.endMs > prev.endMs) {
                    deduped[deduped.lastIndex] = prev.copy(endMs = span.endMs)
                }
            } else {
                deduped.add(span)
            }
        }
        return deduped
    }
}

package app.hushpod.automute.pipeline

import app.hushpod.automute.engine.SentenceSplitter
import app.hushpod.automute.engine.Word
import app.hushpod.automute.storage.AutoMuteDao
import app.hushpod.automute.storage.WordIndexBlob
import kotlinx.serialization.json.Json

/**
 * The words of a file that's still being filtered, from the chunks saved up to now. Each [read] only takes the new
 * ones: a book in one file has hundreds.
 */
class WordsSoFar(private val dao: AutoMuteDao, fileSha256: String) {
    private val key = AutoMuteAnalyzer.checkpointKeyParakeet(fileSha256)
    private val words = ArrayList<Word>()
    private var next = 0

    /** Null while there are none. */
    suspend fun read(): WordIndexBlob? {
        while (true) {
            val chunks = dao.getCheckpointsFrom(key, next, CHUNKS_AT_ONCE)
            // A gap means the rest belongs to a run that's going over them again.
            for (chunk in chunks) {
                if (chunk.chunkIndex != next) return blob()
                AutoMuteAnalyzer.mergeChunkWords(chunk.chunkStartSec, json.decodeFromString(chunk.wordsJson), words)
                next++
            }
            if (chunks.size < CHUNKS_AT_ONCE) return blob()
        }
    }

    private fun blob(): WordIndexBlob? {
        if (words.isEmpty()) return null
        val copy = words.toList()
        return WordIndexBlob(copy, SentenceSplitter.split(copy))
    }

    private companion object {
        /** Their text together stays well under the 2 MB Android can read at a time. */
        const val CHUNKS_AT_ONCE = 32
        val json = Json { ignoreUnknownKeys = true }
    }
}

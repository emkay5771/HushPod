package app.hushpod.api.sync.websync

import android.content.Context
import app.hushpod.automute.storage.AutoMuteDatabase
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.ConcurrentHashMap

/**
 * Uploads encrypted gzipped word-level transcripts (`WordIndexBlob`) for scanned episodes so the
 * web player can render a follow-along, searchable transcript with filtered words masked.
 */
class WebSyncTranscripts(
    context: Context,
    private val session: WebSyncSession,
    private val store: WebSyncStateStore,
    private val state: WebSyncState,
    private val syncKey: ByteArray,
) {
    private val appContext = context.applicationContext
    private val hmacKey = WebSyncCrypto.deriveRecordHmacKey(syncKey)

    /** Uploads up to [limit]. Returns true when there are more waiting. */
    suspend fun uploadMissing(scans: List<EpisodeAnalysisStatusEntity>, limit: Int = PER_RUN): Boolean {
        val dao = AutoMuteDatabase.getInstance(appContext).dao()
        val waiting = scans.filter {
            it.fileSha256 !in state.uploadedTranscripts && it.fileSha256 !in unavailable
        }
        for (status in waiting.take(limit)) {
            currentCoroutineContext().ensureActive()
            val sha = status.fileSha256
            val entity = dao.getWordIndex(sha)
            val raw = entity?.compressedBlob
            if (raw == null || raw.isEmpty() || raw.size > MAX_TRANSCRIPT_BYTES) {
                unavailable += sha
                continue
            }
            val keyHash = WebSyncCrypto.hmacKeyHash(hmacKey, sha)
            val blob = WebSyncCrypto.encryptBlob(syncKey, raw, "transcript|$keyHash")
            val res = session.call { api, token -> api.putTranscript(token, keyHash, blob) }
            if (!res.isSuccess) return false
            state.uploadedTranscripts += sha
            store.save(state)
        }
        return waiting.size > limit
    }

    private companion object {
        const val PER_RUN = 4
        // Server accepts up to 4 MB; leave room for the 1+12+16 byte AES-GCM envelope.
        const val MAX_TRANSCRIPT_BYTES = 3_800_000

        val unavailable: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}

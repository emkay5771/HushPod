package app.hushpod.api.sync.websync

import android.content.Context
import android.util.Log
import app.hushpod.automute.engine.AudioDecoder
import app.hushpod.automute.engine.AudioFingerprinter
import app.hushpod.automute.storage.EpisodeAnalysisStatusEntity
import app.hushpod.manager.DatabaseManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores an encrypted fingerprint of each downloaded, scanned episode. The browser compares it with
 * the copy the publisher gives it, so skips and bleeps land in the right place when the ads differ.
 */
class WebSyncFingerprints(
    context: Context,
    private val session: WebSyncSession,
    private val store: WebSyncStateStore,
    private val state: WebSyncState,
    private val syncKey: ByteArray,
) {
    private val appContext = context.applicationContext
    private val hmacKey = WebSyncCrypto.deriveRecordHmacKey(syncKey)

    /** Uploads up to [limit]. Returns true when there are more to do. */
    suspend fun uploadMissing(scans: List<EpisodeAnalysisStatusEntity>, limit: Int = PER_RUN): Boolean {
        val episodes = DatabaseManager.build(appContext).podcastEpisodes()
        val waiting = scans.filter { it.fileSha256 !in state.uploadedFingerprints && it.fileSha256 !in otherFile }
            .mapNotNull { status ->
                val file = episodes.getSyncNullable(status.episodeId)?.episode?.craftDownloadFile(appContext, createDir = false)
                file?.takeIf { it.isFile && it.length() > 0 }?.let { status.fileSha256 to it }
            }
        for ((sha, file) in waiting.take(limit)) {
            currentCoroutineContext().ensureActive()
            val fingerprint = withContext(Dispatchers.Default) {
                if (sha256(file) != sha) null else compute(file, sha)
            }
            if (fingerprint == null) { // downloaded again since the scan, or can't be read
                otherFile += sha
                continue
            }
            val keyHash = WebSyncCrypto.hmacKeyHash(hmacKey, sha)
            val blob = WebSyncCrypto.encryptBlob(syncKey, fingerprint, "fingerprint|$keyHash")
            val res = session.call { api, token -> api.putFingerprint(token, keyHash, blob) }
            if (!res.isSuccess) return false // plan without filtering, or a server problem: next time
            state.uploadedFingerprints += sha
            store.save(state)
        }
        return waiting.size > limit
    }

    private suspend fun compute(file: File, sha: String): ByteArray? {
        val job = currentCoroutineContext()
        return try {
            AudioFingerprinter.Streaming().use { streaming ->
                AudioDecoder.decode(
                    path = file.absolutePath,
                    shouldAbort = { !job.isActive },
                    onPcmChunk = { chunkStartSec, pcm ->
                        // Each piece repeats the last few seconds of the one before.
                        val chunkStart = Math.round(chunkStartSec * AudioFingerprinter.SAMPLE_RATE)
                        val from = (streaming.totalSamples - chunkStart).toInt().coerceIn(0, pcm.size)
                        streaming.push(pcm.toFloatArray(from))
                    },
                )
                job.ensureActive()
                streaming.finish(fileSha256 = sha).takeIf { it.hashes.isNotEmpty() }?.toCompressedBytes()
            }
        } catch (e: Exception) {
            job.ensureActive()
            Log.w("WebSync", "No fingerprint for ${sha.take(12)}: ${e.message}")
            null
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val PER_RUN = 2

        /** Files that aren't the ones that were scanned. Checked again after the app restarts. */
        val otherFile: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}

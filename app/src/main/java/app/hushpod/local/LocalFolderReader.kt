package app.hushpod.local

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Reads folders and files the listener gave HushPod access to, through Android's folder picker. */
class LocalFolderReader(context: Context) {
    private val app = context.applicationContext

    /**
     * Everything in [documentId] and the folders inside it.
     * @throws IOException when it can't be read: moved, renamed, deleted, on a card that's out, or access was taken away.
     */
    suspend fun read(treeUri: Uri, documentId: String): FoundFolder = withContext(Dispatchers.IO) {
        try {
            val name = displayName(treeUri, documentId) ?: throw FileNotFoundException("The folder isn't there")
            val budget = intArrayOf(MAX_FILES)
            readInto(treeUri, documentId, name, "", 0, budget)
        } catch (e: SecurityException) {
            throw IOException("No access to the folder", e)
        } catch (e: IllegalArgumentException) {
            // The phone's own storage answers like this for a folder that no longer exists.
            throw IOException("The folder isn't there", e)
        } catch (e: UnsupportedOperationException) {
            throw IOException("This place can't list its files", e)
        }
    }

    private suspend fun readInto(
        treeUri: Uri,
        documentId: String,
        name: String,
        prefix: String,
        depth: Int,
        budget: IntArray
    ): FoundFolder {
        coroutineContext.ensureActive()
        val audio = ArrayList<FoundFile>()
        val images = ArrayList<FoundFile>()
        val inside = ArrayList<Pair<String, String>>()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val cursor = app.contentResolver.query(children, COLUMNS, null, null, null)
            ?: throw FileNotFoundException("The folder can't be listed")
        cursor.use { c ->
            while (c.moveToNext() && budget[0] > 0) {
                val id = c.getString(0) ?: continue
                val childName = c.getString(1) ?: continue
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!childName.startsWith(".")) inside += id to childName
                    continue
                }
                val isAudio = LocalFolderRules.isAudio(childName)
                if (!isAudio && !LocalFolderRules.isImage(childName)) continue
                val file = FoundFile(
                    path = prefix + childName.replace('/', '_'),
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id).toString(),
                    size = if (c.isNull(3)) 0L else c.getLong(3),
                    modified = if (c.isNull(4)) 0L else c.getLong(4)
                )
                if (isAudio) {
                    audio += file
                    budget[0]--
                } else {
                    images += file
                }
            }
        }
        val folders = if (depth >= MAX_DEPTH) {
            emptyList()
        } else {
            inside.map { (id, childName) ->
                readInto(treeUri, id, childName, "$prefix${childName.replace('/', '_')}/", depth + 1, budget)
            }
        }
        return FoundFolder(name = name, documentId = documentId, audio = audio, images = images, folders = folders, prefix = prefix)
    }

    private fun displayName(treeUri: Uri, documentId: String): String? =
        app.contentResolver.query(
            DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }

    /** The tags in the file; empty tags when it can't be read, so one bad file doesn't stop the folder. */
    suspend fun tags(uri: String): FileTags = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(app, Uri.parse(uri))
            fun text(key: Int) = retriever.extractMetadata(key)?.trim().orEmpty()
            fun number(key: Int) = text(key).substringBefore('/').trim().toIntOrNull()?.takeIf { it > 0 }
            FileTags(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                author = sequenceOf(
                    MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST,
                    MediaMetadataRetriever.METADATA_KEY_ARTIST,
                    MediaMetadataRetriever.METADATA_KEY_AUTHOR
                ).map(::text).firstOrNull { it.isNotEmpty() }.orEmpty(),
                genre = text(MediaMetadataRetriever.METADATA_KEY_GENRE),
                track = number(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER),
                disc = number(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER),
                durationMs = text(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0L
            )
        } catch (_: RuntimeException) {
            FileTags()
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** The cover picture saved inside an audio file. */
    suspend fun embeddedPicture(uri: String): ByteArray? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(app, Uri.parse(uri))
            retriever.embeddedPicture
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun bytes(uri: String, limit: Int): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            app.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                val data = input.readNBytes(limit + 1)
                data.takeIf { it.size <= limit }
            }
        }.getOrNull()
    }

    /** The chapters saved in an M4B or M4A file. */
    suspend fun mp4Chapters(uri: String): List<app.hushpod.api.chapters.PodcastChapter> = withContext(Dispatchers.IO) {
        try {
            app.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { fd ->
                FileInputStream(fd.fileDescriptor).channel.use { channel -> Mp4Chapters.read(ChannelSource(channel, fd)) }
            }.orEmpty()
        } catch (_: IOException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
    }

    private class ChannelSource(private val channel: FileChannel, fd: ParcelFileDescriptor) : ByteSource {
        override val size: Long = fd.statSize.takeIf { it > 0L } ?: channel.size()

        override fun read(position: Long, length: Int): ByteArray {
            val buffer = ByteBuffer.allocate(length)
            var at = position
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer, at)
                if (n <= 0) throw IOException("The file ends too early")
                at += n
            }
            return buffer.array()
        }
    }

    companion object {
        /** More than the longest audiobook, and few enough that picking the whole phone by mistake ends soon. */
        const val MAX_FILES = 3_000
        private const val MAX_DEPTH = 6

        private val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
    }
}

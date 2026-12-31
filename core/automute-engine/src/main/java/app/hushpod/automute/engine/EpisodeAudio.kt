package app.hushpod.automute.engine

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import java.io.File

/**
 * An episode's audio: a file HushPod downloaded, or one in a folder the user picked, which Android only hands over
 * by its content:// address.
 */
class EpisodeAudio private constructor(private val context: Context, val address: String) {

    val isContent: Boolean = isContent(address)

    /** The downloaded file. Not for [isContent]. */
    val file: File get() = File(address)

    fun exists(): Boolean = if (isContent) lengthOrNull() != null else file.exists()

    fun length(): Long = if (isContent) lengthOrNull() ?: 0L else file.length()

    fun attachTo(extractor: MediaExtractor) {
        if (isContent) extractor.setDataSource(context, Uri.parse(address), null) else extractor.setDataSource(address)
    }

    private fun lengthOrNull(): Long? = runCatching {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(address), "r")?.use { it.length.coerceAtLeast(0L) }
    }.getOrNull()

    companion object {
        fun of(context: Context, address: String) = EpisodeAudio(context.applicationContext, address)
        fun of(context: Context, file: File) = EpisodeAudio(context.applicationContext, file.absolutePath)
        fun isContent(address: String): Boolean = address.startsWith("content://", ignoreCase = true)
    }
}

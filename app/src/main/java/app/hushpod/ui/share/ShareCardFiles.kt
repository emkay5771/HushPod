package app.hushpod.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale

/** Pictures for the sharing cards: loads the covers, saves the finished card and shares it. */
internal object ShareCardFiles {

    /** Also in `res/xml/file_paths.xml`: the only folder other apps can be given a card from. */
    private const val FOLDER = "share_cards"
    private const val COVER_TIMEOUT_MS = 3_000L

    /** The app that receives a card can still be reading it, so only cards from an earlier day are deleted. */
    internal const val KEEP_MS = 24L * 60 * 60 * 1000
    internal const val MAX_FILES = 12

    /** The covers in the same order. One that fails or takes too long has no picture; it never holds up the card. */
    suspend fun loadCovers(context: Context, podcasts: List<Pair<String, String>>, sizePx: Int): List<ShareCardCover> =
        coroutineScope {
            val loader = SingletonImageLoader.get(context)
            podcasts.map { (title, url) ->
                async {
                    val picture = if (url.isBlank()) null else withTimeoutOrNull(COVER_TIMEOUT_MS) {
                        try {
                            val request = ImageRequest.Builder(context)
                                .data(url)
                                .size(sizePx)
                                .allowHardware(false)
                                .build()
                            (loader.execute(request) as? SuccessResult)?.image?.toBitmap()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    ShareCardCover(title, picture)
                }
            }.awaitAll()
        }

    /** Saves [card] as a PNG and returns an address other apps can read, or null if there's no room for it. */
    suspend fun save(context: Context, card: Bitmap, name: String): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val folder = File(context.cacheDir, FOLDER).apply { mkdirs() }
            cleanUp(folder, System.currentTimeMillis())
            val file = File(folder, fileName(name, System.currentTimeMillis()))
            file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
    }

    /** Opens the phone's share sheet with the picture, the text, or both. */
    fun share(context: Context, picture: Uri?, text: String?, subject: String?, title: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (picture != null) "image/png" else "text/plain"
            if (text != null) putExtra(Intent.EXTRA_TEXT, text)
            if (subject != null) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (picture != null) {
                putExtra(Intent.EXTRA_STREAM, picture)
                // Lets the share sheet itself show the picture.
                clipData = ClipData.newRawUri(null, picture)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(send, title))
    }

    internal fun fileName(name: String, nowMs: Long): String {
        val slug = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-')
        return "hushpod-${slug.ifEmpty { "card" }}-$nowMs.png"
    }

    /** Deletes cards older than [KEEP_MS], and the oldest ones beyond [MAX_FILES] - 1 so the next one fits. */
    internal fun cleanUp(folder: File, nowMs: Long) {
        val files = folder.listFiles { file -> file.isFile }.orEmpty().sortedByDescending { it.lastModified() }
        files.forEachIndexed { index, file ->
            if (index >= MAX_FILES - 1 || nowMs - file.lastModified() > KEEP_MS) file.delete()
        }
    }
}

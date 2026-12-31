package app.hushpod.background.car

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import app.hushpod.utils.sha256
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Podcast, episode and folder show artwork for the car as content:// URIs: Android Auto only loads local artwork
 * (content:// or android.resource://), not web addresses.
 *
 * The web address travels in the URI. The first read fetches it through Coil and keeps a copy in
 * `cacheDir/car_artwork/`; later reads use the copy. The provider isn't exported: the car reads only the
 * URIs the session grants it ([StationMosaicProvider.grantReadPermission]).
 */
class CarArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        val ctx = context ?: throw FileNotFoundException("No context")
        val url = urlOf(ctx, uri) ?: throw FileNotFoundException("Not an artwork URI")
        val file = cachedOrFetched(ctx, url) ?: throw FileNotFoundException("Artwork unavailable")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? {
        val ctx = context ?: return null
        val url = urlOf(ctx, uri) ?: return null
        val file = cacheFile(ctx, url)
        if (!file.exists()) return null
        val head = ByteArray(4)
        val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(-1)
        return if (read == 4 && head[1] == 'P'.code.toByte() && head[2] == 'N'.code.toByte()) "image/png" else "image/jpeg"
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val DIR = "car_artwork"
        private const val PATH = "art"
        private const val SIZE_PX = 512
        private const val FETCH_TIMEOUT_MS = 8_000L
        private const val MAX_CACHE_FILES = 300
        private const val B64_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

        private val locks = ConcurrentHashMap<String, Any>()

        fun authority(context: Context): String = "${context.packageName}.carartwork"

        /** The content:// URI for web artwork at [url]; null when [url] isn't an http(s) address. */
        fun uriFor(context: Context, url: String?): Uri? {
            val clean = url?.trim().orEmpty()
            if (app.hushpod.local.LocalCovers.fileFor(context, clean) != null) return build(context, clean)
            if (!clean.startsWith("https://", ignoreCase = true) && !clean.startsWith("http://", ignoreCase = true)) {
                return null
            }
            return build(context, clean)
        }

        private fun build(context: Context, clean: String): Uri =
            Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(authority(context))
                .appendPath(PATH)
                .appendPath(Base64.encodeToString(clean.toByteArray(Charsets.UTF_8), B64_FLAGS))
                .build()

        /** A web address, or the cover of a folder show in HushPod's own storage. No other file is ever given out. */
        private fun urlOf(context: Context, uri: Uri): String? {
            val segments = uri.pathSegments
            if (segments.size != 2 || segments[0] != PATH) return null
            val url = runCatching { String(Base64.decode(segments[1], B64_FLAGS), Charsets.UTF_8) }.getOrNull()
                ?: return null
            return url.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) ||
                    app.hushpod.local.LocalCovers.fileFor(context, it) != null
            }
        }

        private fun cacheFile(context: Context, url: String): File =
            File(File(context.cacheDir, DIR), url.sha256().take(32))

        private fun cachedOrFetched(context: Context, url: String): File? {
            val target = cacheFile(context, url)
            val lock = locks.computeIfAbsent(target.name) { Any() }
            synchronized(lock) {
                if (target.exists() && target.length() > 0L) {
                    target.setLastModified(System.currentTimeMillis())
                    return target
                }
                target.parentFile?.mkdirs()
                val bitmap = fetch(context, url) ?: return null
                val tmp = File(target.parentFile, target.name + ".tmp")
                val ok = runCatching {
                    FileOutputStream(tmp).use { out ->
                        if (bitmap.hasAlpha()) bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                        else bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    }
                }.getOrDefault(false)
                if (!ok || !tmp.renameTo(target)) {
                    tmp.delete()
                    return null
                }
                trimCache(target.parentFile)
                return target
            }
        }

        private fun fetch(context: Context, url: String): Bitmap? = runBlocking {
            withTimeoutOrNull(FETCH_TIMEOUT_MS) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .size(SIZE_PX)
                    .allowHardware(false)
                    .build()
                val result = runCatching { SingletonImageLoader.get(context).execute(request) }.getOrNull()
                (result as? SuccessResult)?.image?.toBitmap()
            }
        }

        private fun trimCache(dir: File?) {
            val files = dir?.listFiles { f -> f.isFile && !f.name.endsWith(".tmp") } ?: return
            if (files.size <= MAX_CACHE_FILES) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_CACHE_FILES)
                .forEach { it.delete() }
        }
    }
}

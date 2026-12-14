package app.hushpod.background.car

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.FileProvider
import app.hushpod.scanner.ScannerPalette
import app.hushpod.utils.sha256
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Generates and caches 256x256 2x2 station artwork mosaic PNGs in `cacheDir/station_mosaics/`
 * and returns a `content://<applicationId>.fileprovider/station_mosaics/...` URI readable by Android Auto.
 */
object StationMosaicProvider {

    private const val SIZE_PX = 256
    private const val GAP_PX = 6f
    private const val CORNER_PX = 24f
    private const val MAX_CACHE_FILES = 30
    private const val TILE_TIMEOUT_MS = 2_000L

    private val signatureLocks = ConcurrentHashMap<String, Mutex>()

    fun grantReadPermission(context: Context, callingPackage: String?, items: List<androidx.media3.common.MediaItem>) {
        val fileProviderAuthority = "${context.packageName}.fileprovider"
        for (item in items) {
            val uri = item.mediaMetadata.artworkUri ?: continue
            if (uri.scheme == "content" && uri.authority == fileProviderAuthority) {
                grantReadPermission(context, uri, callingPackage)
            }
        }
    }

    fun grantReadPermission(context: Context, uri: Uri, callingPackage: String?) {
        val targets = buildSet {
            if (!callingPackage.isNullOrBlank()) add(callingPackage)
            add("com.google.android.projection.gearhead")
            add("com.google.android.gms")
        }
        for (pkg in targets) {
            runCatching {
                context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    suspend fun getOrCreateMosaicUri(
        context: Context,
        stationKey: String,
        accentColorHex: String,
        artworkUrls: List<String>
    ): Uri? = runCatching {
        val cleanUrls = artworkUrls.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(4)
        val cacheSignature = "$stationKey|$accentColorHex|${cleanUrls.joinToString("|")}".sha256().take(24)
        val dir = File(context.cacheDir, "station_mosaics").apply { mkdirs() }
        val targetFile = File(dir, "mosaic_$cacheSignature.png")
        val lock = signatureLocks.computeIfAbsent(cacheSignature) { Mutex() }

        lock.withLock {
            if (!targetFile.exists() || targetFile.length() == 0L) {
                val palette = ScannerPalette.derive(accentColorHex)
                val bitmaps = loadBitmaps(context, cleanUrls)
                val mosaic = renderMosaicBitmap(
                    bitmaps = bitmaps,
                    containerArgb = palette.containerArgb,
                    accentArgb = palette.accentArgb
                )
                val tmpFile = File(dir, "mosaic_$cacheSignature.png.tmp")
                FileOutputStream(tmpFile).use { out ->
                    mosaic.compress(Bitmap.CompressFormat.PNG, 92, out)
                }
                mosaic.recycle()
                if (!tmpFile.renameTo(targetFile)) {
                    tmpFile.copyTo(targetFile, overwrite = true)
                    tmpFile.delete()
                }
                enforceLruCap(dir)
            } else {
                targetFile.setLastModified(System.currentTimeMillis())
            }
        }

        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetFile
        )
    }.getOrNull()

    private fun enforceLruCap(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".png") } ?: return
        if (files.size <= MAX_CACHE_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_CACHE_FILES)
            .forEach { it.delete() }
    }

    private suspend fun loadBitmaps(context: Context, urls: List<String>): List<Bitmap> {
        if (urls.isEmpty()) return emptyList()
        val loader = SingletonImageLoader.get(context)
        return coroutineScope {
            urls.map { url ->
                async {
                    withTimeoutOrNull(TILE_TIMEOUT_MS) {
                        val req = ImageRequest.Builder(context)
                            .data(url)
                            .size(128)
                            .allowHardware(false)
                            .build()
                        val res = runCatching { loader.execute(req) }.getOrNull()
                        if (res is SuccessResult) res.image.toBitmap() else null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun renderMosaicBitmap(
        bitmaps: List<Bitmap>,
        containerArgb: Int,
        accentArgb: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = containerArgb
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat()),
            CORNER_PX,
            CORNER_PX,
            bgPaint
        )

        val cell = (SIZE_PX - GAP_PX * 3f) / 2f
        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentArgb
            alpha = 65
            style = Paint.Style.FILL
        }

        for (slot in 0 until 4) {
            val col = slot % 2
            val row = slot / 2
            val left = GAP_PX + col * (cell + GAP_PX)
            val top = GAP_PX + row * (cell + GAP_PX)
            val dst = RectF(left, top, left + cell, top + cell)
            val bmp = bitmaps.getOrNull(slot) ?: bitmaps.getOrNull(slot % bitmaps.size.coerceAtLeast(1))
            if (bmp != null) {
                val side = minOf(bmp.width, bmp.height)
                val xOff = (bmp.width - side) / 2
                val yOff = (bmp.height - side) / 2
                val src = Rect(xOff, yOff, xOff + side, yOff + side)
                canvas.drawBitmap(bmp, src, dst, tilePaint)
            } else {
                canvas.drawRoundRect(dst, 14f, 14f, placeholderPaint)
            }
        }
        return out
    }
}

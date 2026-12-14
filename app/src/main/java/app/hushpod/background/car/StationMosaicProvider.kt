package app.hushpod.background.car

import android.content.Context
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
import java.io.File
import java.io.FileOutputStream

/**
 * Generates and caches 256x256 2x2 station artwork mosaic PNGs in `cacheDir/station_mosaics/`
 * and returns a `content://<applicationId>.fileprovider/station_mosaics/...` URI readable by Android Auto.
 */
object StationMosaicProvider {

    private const val SIZE_PX = 256
    private const val GAP_PX = 6f
    private const val CORNER_PX = 24f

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

        if (!targetFile.exists() || targetFile.length() == 0L) {
            val palette = ScannerPalette.derive(accentColorHex)
            val bitmaps = loadBitmaps(context, cleanUrls)
            val mosaic = renderMosaicBitmap(
                bitmaps = bitmaps,
                containerArgb = palette.containerArgb,
                accentArgb = palette.accentArgb
            )
            FileOutputStream(targetFile).use { out ->
                mosaic.compress(Bitmap.CompressFormat.PNG, 92, out)
            }
            mosaic.recycle()
        }

        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetFile
        )
    }.getOrNull()

    private suspend fun loadBitmaps(context: Context, urls: List<String>): List<Bitmap> {
        if (urls.isEmpty()) return emptyList()
        val loader = SingletonImageLoader.get(context)
        val loaded = ArrayList<Bitmap>(urls.size)
        for (url in urls) {
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(128)
                .allowHardware(false)
                .build()
            val res = runCatching { loader.execute(req) }.getOrNull()
            if (res is SuccessResult) {
                loaded += res.image.toBitmap()
            }
        }
        return loaded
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
                val src = Rect(0, 0, bmp.width, bmp.height)
                canvas.drawBitmap(bmp, src, dst, tilePaint)
            } else {
                canvas.drawRoundRect(dst, 14f, 14f, placeholderPaint)
            }
        }
        return out
    }
}

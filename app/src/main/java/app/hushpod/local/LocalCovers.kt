package app.hushpod.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import app.hushpod.utils.sha256
import com.materialkolor.ktx.themeColorOrNull
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Covers of folder shows, kept in HushPod's own storage so they still show when the folder is gone. */
object LocalCovers {
    private const val DIR = "local_covers"
    private const val MAX_SIDE = 1_000
    /** Pictures bigger than this are skipped, not loaded into memory. */
    const val MAX_BYTES = 24 * 1024 * 1024

    fun dir(context: Context): File = File(context.applicationContext.filesDir, DIR)

    /** The cover at [address], when it's one of ours: the car gets its pictures from here. */
    fun fileFor(context: Context, address: String?): File? {
        val path = address?.takeIf { it.startsWith("file://") }?.let { Uri.parse(it).path } ?: return null
        val file = File(path)
        return file.takeIf { it.canonicalFile.parentFile == dir(context).canonicalFile }
    }

    class Cover(val address: String, val seedColor: Int)

    /** Saves [picture] as a cover, or draws a plain one with the show's name when there's no usable picture. */
    suspend fun save(context: Context, picture: ByteArray?, title: String): Cover = withContext(Dispatchers.IO) {
        val bitmap = picture?.let(::decode) ?: draw(title)
        val dir = dir(context).apply { mkdirs() }
        // Named after what's in it, so a new picture gets a new address and no old copy of it is shown.
        val file = File(dir, (picture?.let { "${it.size}:${it.contentHashCode()}" } ?: "drawn:$title").sha256().take(32) + ".jpg")
        if (!file.exists()) {
            val part = File(dir, "${file.name}.${System.nanoTime()}.part")
            FileOutputStream(part).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            part.renameTo(file)
        }
        val seed = runCatching { bitmap.asImageBitmap().themeColorOrNull()?.toArgb() }.getOrNull() ?: 0
        Cover(Uri.fromFile(file).toString(), seed)
    }

    /** Deletes covers no show uses: they're made while a folder is previewed, and not every folder is added. */
    fun deleteUnused(context: Context, inUse: Set<String>) {
        val old = System.currentTimeMillis() - 60 * 60 * 1_000L
        dir(context).listFiles().orEmpty().forEach {
            if (it.lastModified() < old && Uri.fromFile(it).toString() !in inUse) it.delete()
        }
    }

    private fun decode(data: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun draw(title: String): Bitmap {
        val side = 800
        val bitmap = createBitmap(side, side)
        val canvas = Canvas(bitmap)
        val hue = ((title.hashCode() % 360) + 360) % 360
        canvas.drawColor(Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.45f, 0.38f)))
        val line = Paint().apply { color = Color.argb(60, 255, 255, 255) }
        canvas.drawRect(0f, 0f, 28f, side.toFloat(), line)
        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (title.length > 40) 64f else 84f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, text, side - 160)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setMaxLines(6)
            .build()
        canvas.save()
        canvas.translate(92f, (side - layout.height) / 2f)
        layout.draw(canvas)
        canvas.restore()
        return bitmap
    }
}

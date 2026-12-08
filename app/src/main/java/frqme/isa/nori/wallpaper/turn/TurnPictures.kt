package frqme.isa.nori.wallpaper.turn

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import frqme.isa.nori.wallpaper.WallpaperPreset
import frqme.isa.nori.wallpaper.WallpaperSource
import java.io.FileInputStream
import kotlin.math.max

/** The two wallpapers a turn moves between, each already fitted to its own screen shape. */
class TurnPictures(val portrait: ImageBitmap, val landscape: ImageBitmap)

internal object TurnPictureLoader {
    /** Run off the main thread. [shortPx] and [longPx] are the screen's sides. */
    fun load(
        context: Context,
        portrait: WallpaperPreset,
        landscape: WallpaperPreset,
        shortPx: Int,
        longPx: Int,
    ): TurnPictures? {
        val p = render(context, portrait.source, shortPx, longPx) ?: return null
        val l = render(context, landscape.source, longPx, shortPx) ?: return null
        return TurnPictures(p.asImageBitmap(), l.asImageBitmap())
    }

    /** The wallpaper fitted to [w] x [h] the way Fill mode shows it. Run off the main thread. */
    internal fun render(context: Context, source: WallpaperSource, w: Int, h: Int): Bitmap? = when (source) {
        is WallpaperSource.Solid -> Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.eraseColor(source.argb) }
        is WallpaperSource.Gradient -> gradient(source.argbColors, w, h)
        is WallpaperSource.ImageUri -> decode(context, source.uri)?.let { cover(it, w, h) }
        is WallpaperSource.DepthImage -> decode(context, source.backgroundUri)?.let { cover(it, w, h) }
        is WallpaperSource.VideoUri -> firstFrame(context, source.uri)?.let { cover(it, w, h) }
        is WallpaperSource.Resource -> BitmapFactory.decodeResource(context.resources, source.resId)?.let { cover(it, w, h) }
    }

    private fun gradient(colors: List<Int>, w: Int, h: Int): Bitmap? {
        if (colors.isEmpty()) return null
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val shaderColors = if (colors.size == 1) intArrayOf(colors[0], colors[0]) else colors.toIntArray()
        val paint = Paint().apply {
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), shaderColors, null, Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        return bitmap
    }

    /** Fills [w] x [h] the way the home screen's Fill mode does: scaled to cover, centred. */
    private fun cover(source: Bitmap, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val scale = max(w.toFloat() / source.width, h.toFloat() / source.height)
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((w - source.width * scale) / 2f, (h - source.height * scale) / 2f)
        }
        Canvas(out).drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        if (source !== out) source.recycle()
        return out
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1600 && bounds.outHeight / (sample * 2) >= 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return open(context, uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    internal fun firstFrame(context: Context, uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun open(context: Context, uri: Uri): java.io.InputStream? =
        if (uri.scheme == "file") uri.path?.let { FileInputStream(it) } else context.contentResolver.openInputStream(uri)
}

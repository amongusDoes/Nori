package frqme.isa.nori.wallpaper

import android.media.MediaMetadataRetriever
import android.graphics.Bitmap
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.max
import kotlin.math.min

/** What the launcher is drawing behind its widgets. Written by the root, read by the clock. */
object WallpaperBackdrop {
    var preset by mutableStateOf<WallpaperPreset?>(null)
    var fit by mutableStateOf(WallpaperFit.FILL)

    /** True while the system wallpaper (maybe a live wallpaper) is shown instead of Hina's own. */
    var useSystem by mutableStateOf(false)

    /** Whether the system wallpaper says dark text reads well on it. Null if unknown. */
    var systemDarkText by mutableStateOf<Boolean?>(null)
}

private class LumaGrid(val width: Int, val height: Int, val values: FloatArray) {
    val mean: Float = if (values.isEmpty()) 0.5f else values.average().toFloat()
}

/**
 * Measures how bright the wallpaper really is behind a screen rectangle, so
 * text can pick a readable color. Returns null when it cannot tell (video,
 * raw resources), and callers fall back to the palette heuristic.
 */
object WallpaperLuminance {
    private val cache = LruCache<String, LumaGrid>(6)

    suspend fun average(
        context: Context,
        preset: WallpaperPreset,
        fit: WallpaperFit,
        viewport: IntSize,
        rect: Rect,
    ): Float? = withContext(Dispatchers.Default) {
        if (viewport.width <= 0 || viewport.height <= 0 || rect.width <= 0f || rect.height <= 0f) {
            return@withContext null
        }
        when (val source = preset.source) {
            is WallpaperSource.Solid -> luma(source.argb)
            is WallpaperSource.Gradient -> gradientLuma(source.argbColors, viewport, rect)
            is WallpaperSource.ImageUri -> imageLuma(context, source.uri, fit, viewport, rect)
            is WallpaperSource.VideoUri -> imageLuma(context, source.uri, fit, viewport, rect, video = true)
            // The depth cutout is aligned to a cropped background, so always Fill here.
            is WallpaperSource.DepthImage ->
                imageLuma(context, source.backgroundUri, WallpaperFit.FILL, viewport, rect)
            else -> null
        }
    }

    private inline fun forEachSample(rect: Rect, block: (Float, Float) -> Unit) {
        for (iy in 0 until 6) {
            for (ix in 0 until 8) {
                block(
                    rect.left + rect.width * (ix + 0.5f) / 8f,
                    rect.top + rect.height * (iy + 0.5f) / 6f,
                )
            }
        }
    }

    private fun gradientLuma(colors: List<Int>, viewport: IntSize, rect: Rect): Float? {
        if (colors.isEmpty()) return null
        val lumas = colors.map(::luma)
        if (lumas.size == 1) return lumas[0]
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        var sum = 0f
        var n = 0
        forEachSample(rect) { x, y ->
            val t = ((x * w + y * h) / (w * w + h * h)).coerceIn(0f, 1f)
            val pos = t * (lumas.size - 1)
            val i = pos.toInt().coerceAtMost(lumas.size - 2)
            val f = pos - i
            sum += lumas[i] * (1f - f) + lumas[i + 1] * f
            n++
        }
        return sum / n
    }

    private fun imageLuma(
        context: Context,
        uri: Uri,
        fit: WallpaperFit,
        viewport: IntSize,
        rect: Rect,
        video: Boolean = false,
    ): Float? {
        val grid = grid(context, uri, video) ?: return null
        val vw = viewport.width.toFloat()
        val vh = viewport.height.toFloat()
        val gw = grid.width.toFloat()
        val gh = grid.height.toFloat()
        val scale = if (fit == WallpaperFit.FIT) min(vw / gw, vh / gh) else max(vw / gw, vh / gh)
        val offX = (vw - gw * scale) / 2f
        val offY = (vh - gh * scale) / 2f
        // Fit leaves bars filled by a dimmed, blurred copy of the image.
        val barLuma = grid.mean * 0.78f
        var sum = 0f
        var n = 0
        forEachSample(rect) { x, y ->
            val gx = (x - offX) / scale
            val gy = (y - offY) / scale
            sum += if (gx < 0f || gy < 0f || gx >= gw || gy >= gh) {
                barLuma
            } else {
                grid.values[gy.toInt() * grid.width + gx.toInt()]
            }
            n++
        }
        return sum / n
    }

    private fun videoGrid(context: Context, uri: Uri): LumaGrid? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val full = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (full == null) {
                null
            } else {
                val scale = 256f / max(full.width, full.height)
                val bmp = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        full,
                        (full.width * scale).toInt().coerceAtLeast(1),
                        (full.height * scale).toInt().coerceAtLeast(1),
                        true,
                    )
                } else {
                    full
                }
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                LumaGrid(bmp.width, bmp.height, FloatArray(px.size) { luma(px[it]) })
            }
        } catch (e: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun grid(context: Context, uri: Uri, video: Boolean = false): LumaGrid? {
        val key = cacheKey(uri)
        cache.get(key)?.let { return it }
        if (video) return videoGrid(context, uri)?.also { cache.put(key, it) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = open(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        val values = FloatArray(px.size) { luma(px[it]) }
        return LumaGrid(w, h, values).also { cache.put(key, it) }
    }

    private fun cacheKey(uri: Uri): String {
        val modified = if (uri.scheme == "file") uri.path?.let { File(it).lastModified() } ?: 0L else 0L
        return "$uri#$modified"
    }

    private fun open(context: Context, uri: Uri): InputStream? = runCatching {
        if (uri.scheme == "file") uri.path?.let { FileInputStream(it) } else context.contentResolver.openInputStream(uri)
    }.getOrNull()

    private fun luma(argb: Int): Float {
        val r = AColor.red(argb) / 255f
        val g = AColor.green(argb) / 255f
        val b = AColor.blue(argb) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }
}

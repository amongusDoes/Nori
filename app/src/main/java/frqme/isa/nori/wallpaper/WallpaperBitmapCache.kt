package frqme.isa.nori.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import kotlin.math.max

/**
 * Wallpaper pictures, decoded once, off the main thread, and kept in memory.
 *
 * A picture that is decoded inside composition holds the whole first frame back. After a rotation
 * that frame is the one the screen is waiting for, and while it is late the window shows nothing.
 * So the wallpapers of both orientations are decoded ahead of time, and a wallpaper that is already
 * here is drawn on the very first frame.
 */
object WallpaperBitmapCache {
    private const val MAX_BYTES = 96 * 1024 * 1024

    /** Longest side kept: the screen's with room to spare. Bigger pictures are decoded smaller. */
    private const val LONGEST_EDGE = 3072

    private val cache = object : LruCache<String, ImageBitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun peek(uri: Uri): ImageBitmap? = cache.get(uri.toString())

    /** True when the picture of [preset] is in memory, or needs no decoding (gradients, video). */
    fun isReady(preset: WallpaperPreset?): Boolean = when (val source = preset?.source) {
        is WallpaperSource.ImageUri -> peek(source.uri) != null
        is WallpaperSource.DepthImage -> peek(source.backgroundUri) != null
        else -> true
    }

    suspend fun warm(context: Context, source: WallpaperSource) {
        when (source) {
            is WallpaperSource.ImageUri -> load(context, source.uri)
            is WallpaperSource.DepthImage -> load(context, source.backgroundUri)
            else -> Unit
        }
    }

    suspend fun load(context: Context, uri: Uri): ImageBitmap? = withContext(Dispatchers.IO) {
        val key = uri.toString()
        cache.get(key)?.let { return@withContext it }
        val decoded = runCatching { decode(context, uri) }.getOrNull() ?: return@withContext null
        decoded.asImageBitmap().also { cache.put(key, it) }
    }

    private fun open(context: Context, uri: Uri): java.io.InputStream? =
        if (uri.scheme == "file") uri.path?.let { FileInputStream(it) } else context.contentResolver.openInputStream(uri)

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= LONGEST_EDGE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return open(context, uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }
}

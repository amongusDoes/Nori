package frqme.isa.nori.wallpaper.outline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import frqme.isa.nori.wallpaper.WallpaperSource
import frqme.isa.nori.wallpaper.depth.DepthCache
import frqme.isa.nori.wallpaper.depth.DepthPipeline
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.max

/**
 * Outline maps per picture and screen shape, kept in the cache folder. A picture without a clear
 * subject leaves a marker so it is not tried again. The cache can be cleared by the system; the
 * maps are simply built again in the background.
 */
internal object OutlineMapStore {
    private const val VERSION = 1
    private const val KEEP = 40

    private fun dir(context: Context): File = File(context.cacheDir, "outline-maps").also { it.mkdirs() }

    /** The picture's own file and the file its subject mask comes from, or null for pictures with no subject. */
    private fun sourceOf(source: WallpaperSource): Pair<Uri, Uri?>? = when (source) {
        is WallpaperSource.ImageUri -> source.uri to null
        is WallpaperSource.DepthImage -> source.backgroundUri to source.cutoutUri
        else -> null
    }

    private fun key(context: Context, source: WallpaperSource, mw: Int, mh: Int): String? {
        val (picture, _) = sourceOf(source) ?: return null
        val base = DepthCache.keyFor(context, picture) ?: return null
        return "${base}_${mw}x${mh}_v$VERSION"
    }

    /** True when maps, or the note that there is no subject, already exist. */
    fun settled(context: Context, source: WallpaperSource, mw: Int, mh: Int): Boolean {
        val key = key(context, source, mw, mh) ?: return true
        return File(dir(context), "$key.map").isFile || File(dir(context), "$key.none").isFile
    }

    fun load(context: Context, source: WallpaperSource, mw: Int, mh: Int): OutlineMaps? = runCatching {
        val key = key(context, source, mw, mh) ?: return null
        val file = File(dir(context), "$key.map")
        if (!file.isFile) return null
        val bytes = GZIPInputStream(file.inputStream().buffered()).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes)
        if (buffer.int != VERSION) return null
        val w = buffer.int
        val h = buffer.int
        if (w != mw || h != mh) return null
        val cx = buffer.float
        val cy = buffer.float
        val field = IntArray(w * h)
        val order = IntArray(w * h)
        buffer.asIntBuffer().also { ints ->
            ints.get(field)
            ints.get(order)
        }
        file.setLastModified(System.currentTimeMillis())
        OutlineMaps(w, h, field, order, cx, cy)
    }.getOrNull()

    /** Builds and stores the maps unless they exist. Heavy; call off the main thread. */
    suspend fun prepare(context: Context, source: WallpaperSource, mw: Int, mh: Int) {
        val key = key(context, source, mw, mh) ?: return
        if (settled(context, source, mw, mh)) return
        val directory = dir(context)
        val (picture, cutoutFile) = sourceOf(source) ?: return
        val maps = runCatching {
            val cutout: Bitmap = if (cutoutFile != null) {
                DepthPipeline.open(context, cutoutFile)?.use { BitmapFactory.decodeStream(it) }
                    ?: return
            } else {
                DepthPipeline.cutout(context, picture).cutout
            }
            val alpha = fittedAlpha(cutout, mw, mh)
            OutlineMapBuilder.build(alpha, mw, mh, key.hashCode().toLong())
        }.getOrNull()
        if (maps == null) {
            File(directory, "$key.none").writeText("")
            return
        }
        val buffer = ByteBuffer.allocate(20 + maps.width * maps.height * 8)
        buffer.putInt(VERSION).putInt(maps.width).putInt(maps.height).putFloat(maps.centerX).putFloat(maps.centerY)
        buffer.asIntBuffer().also { ints ->
            ints.put(maps.field)
            ints.put(maps.order)
        }
        GZIPOutputStream(File(directory, "$key.map").outputStream().buffered()).use { it.write(buffer.array()) }
        trim(directory)
    }

    /** The mask as the home screen's Fill mode shows the picture: scaled to cover, centred. */
    private fun fittedAlpha(cutout: Bitmap, mw: Int, mh: Int): FloatArray {
        val out = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val scale = max(mw.toFloat() / cutout.width, mh.toFloat() / cutout.height)
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((mw - cutout.width * scale) / 2f, (mh - cutout.height * scale) / 2f)
        }
        Canvas(out).drawBitmap(cutout, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        val pixels = IntArray(mw * mh)
        out.getPixels(pixels, 0, mw, 0, 0, mw, mh)
        out.recycle()
        return FloatArray(mw * mh) { (pixels[it] ushr 24) / 255f }
    }

    private fun trim(directory: File) {
        directory.listFiles { f -> f.extension == "map" }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP)
            ?.forEach { it.delete() }
    }
}

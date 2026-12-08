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
import frqme.isa.nori.wallpaper.depth.NoSubjectException
import frqme.isa.nori.wallpaper.turn.TurnPictureLoader
import kotlinx.coroutines.CancellationException
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.max

internal enum class Prepared { READY, NONE, FAILED, UNSUPPORTED }

/**
 * Outline maps per picture and screen shape, kept in the cache folder. A picture with no clear
 * subject leaves a marker so it is not tried again; a picture that merely failed (for instance
 * while the subject model is still downloading) leaves nothing and is tried again later.
 */
internal object OutlineMapStore {
    private const val VERSION = 2
    private const val KEEP = 40

    /** Pictures that failed for a reason that will not go away; not retried this run. */
    private val failed = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    var modelPending = false
        private set

    private fun dir(context: Context): File = File(context.cacheDir, "outline-maps").also { it.mkdirs() }

    /** Pictures that can have a subject: stills, depth wallpapers, videos (their first frame), bundled images. */
    fun supports(source: WallpaperSource): Boolean = when (source) {
        is WallpaperSource.ImageUri, is WallpaperSource.DepthImage, is WallpaperSource.VideoUri, is WallpaperSource.Resource -> true
        else -> false
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Our own copies never change under the same name, so path, size and time stand for the content. */
    private fun fileIdentity(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: return null)
            return sha1("${file.path}|${file.length()}|${file.lastModified()}")
        }
        return DepthCache.keyFor(context, uri)
    }

    private fun key(context: Context, source: WallpaperSource, mw: Int, mh: Int): String? {
        val identity = when (source) {
            is WallpaperSource.ImageUri -> fileIdentity(context, source.uri)
            is WallpaperSource.DepthImage -> fileIdentity(context, source.backgroundUri)
            is WallpaperSource.VideoUri -> fileIdentity(context, source.uri)
            is WallpaperSource.Resource -> "res-${source.resId}"
            else -> null
        } ?: return null
        return "${identity}_${mw}x${mh}_v$VERSION"
    }

    /** READY or NONE when already settled, null when it still has to be tried. */
    fun status(context: Context, source: WallpaperSource, mw: Int, mh: Int): Prepared? {
        val key = key(context, source, mw, mh) ?: return Prepared.UNSUPPORTED
        if (File(dir(context), "$key.map").isFile) return Prepared.READY
        if (File(dir(context), "$key.none").isFile) return Prepared.NONE
        return null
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

    /** The subject mask of a picture, as a bitmap whose alpha is the subject. Heavy; off the main thread. */
    private suspend fun maskBitmap(context: Context, source: WallpaperSource): Bitmap? = when (source) {
        is WallpaperSource.ImageUri -> DepthPipeline.cutout(context, source.uri).cutout
        is WallpaperSource.DepthImage -> DepthPipeline.open(context, source.cutoutUri)?.use { BitmapFactory.decodeStream(it) }
        // The same first frame the transition shows, so the outline lies on what is on screen.
        is WallpaperSource.VideoUri -> TurnPictureLoader.firstFrame(context, source.uri)?.let { DepthPipeline.cutoutOfFrame(it).cutout }
        is WallpaperSource.Resource -> BitmapFactory.decodeResource(context.resources, source.resId)?.let { DepthPipeline.cutoutOfFrame(it).cutout }
        else -> null
    }

    /** Builds and stores the maps unless they are settled. Heavy; call off the main thread. */
    suspend fun prepare(context: Context, source: WallpaperSource, mw: Int, mh: Int): Prepared {
        val key = key(context, source, mw, mh) ?: return Prepared.UNSUPPORTED
        status(context, source, mw, mh)?.let { return it }
        if (key in failed) return Prepared.FAILED
        val directory = dir(context)
        val maps: OutlineMaps? = try {
            val mask = maskBitmap(context, source) ?: throw IllegalStateException("The picture could not be read")
            OutlineMapBuilder.build(fittedAlpha(mask, mw, mh), mw, mh, key.hashCode().toLong())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (none: NoSubjectException) {
            null
        } catch (failure: Exception) {
            val message = failure.message.orEmpty()
            modelPending = message.contains("module", ignoreCase = true) ||
                message.contains("download", ignoreCase = true) ||
                message.contains("Google Play services", ignoreCase = true)
            // A model still on its way will be there next time; anything else will not change.
            if (!modelPending) failed.add(key)
            return Prepared.FAILED
        }
        modelPending = false
        if (maps == null) {
            File(directory, "$key.none").writeText("")
            return Prepared.NONE
        }
        val buffer = ByteBuffer.allocate(20 + maps.width * maps.height * 8)
        buffer.putInt(VERSION).putInt(maps.width).putInt(maps.height).putFloat(maps.centerX).putFloat(maps.centerY)
        buffer.asIntBuffer().also { ints ->
            ints.put(maps.field)
            ints.put(maps.order)
        }
        GZIPOutputStream(File(directory, "$key.map").outputStream().buffered()).use { it.write(buffer.array()) }
        trim(directory)
        return Prepared.READY
    }

    /** The mask as the home screen's Fill mode shows the picture: scaled to cover, centred. */
    private fun fittedAlpha(mask: Bitmap, mw: Int, mh: Int): FloatArray {
        val out = Bitmap.createBitmap(mw, mh, Bitmap.Config.ARGB_8888)
        val scale = max(mw.toFloat() / mask.width, mh.toFloat() / mask.height)
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((mw - mask.width * scale) / 2f, (mh - mask.height * scale) / 2f)
        }
        Canvas(out).drawBitmap(mask, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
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

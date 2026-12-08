package frqme.isa.nori.wallpaper.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import frqme.isa.nori.wallpaper.DepthBounds
import frqme.isa.nori.wallpaper.DepthSegmentResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min

/**
 * Subject cutout for a wallpaper, in the order the quality is built up:
 * a first look at the picture, a second look at the box around the subject, a shaped
 * opacity, an edge refined against the picture's own colours, and the subject's own
 * colour at the soft edge. Runs once per picture off the main thread and is cached.
 */
object DepthPipeline {
    /** Part of every cache key: bump it when any step below changes. */
    const val MODEL_VERSION = 2

    private const val WORK_EDGE = 1600
    private const val MODEL_EDGE = 1280
    private const val SECOND_LOOK_PAD = 0.12f
    private const val SKIP_SECOND_LOOK_SHARE = 0.85f
    private const val HANDOVER_SHARE = 0.05f
    private const val FILTER_RADIUS = 4
    private const val FILTER_SCALE = 4
    private const val FILTER_EPS = 5e-4f

    suspend fun cutout(context: Context, uri: Uri): DepthSegmentResult = withContext(Dispatchers.IO) {
        val key = DepthCache.keyFor(context, uri)
        if (key != null) DepthCache.read(context, key)?.let { return@withContext it }
        val work = decode(context, uri) ?: throw IllegalStateException("Could not read that wallpaper")
        val result = process(work)
        if (key != null) DepthCache.write(context, key, result)
        result
    }

    /** The cutout of a single frame (a video's first frame, a bundled image). Not cached here. */
    suspend fun cutoutOfFrame(frame: Bitmap): DepthSegmentResult = withContext(Dispatchers.IO) {
        val scaled = scaleDown(frame, WORK_EDGE)
        val work = if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false)
        process(work)
    }

    /** Asks Google Play services to fetch the subject model now, so it is there when it is needed. */
    fun requestModel(context: Context) {
        runCatching {
            val segmenter = SubjectSegmentation.getClient(
                SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build(),
            )
            com.google.android.gms.common.moduleinstall.ModuleInstall.getClient(context)
                .installModules(
                    com.google.android.gms.common.moduleinstall.ModuleInstallRequest.newBuilder()
                        .addApi(segmenter)
                        .build(),
                )
                .addOnCompleteListener { runCatching { segmenter.close() } }
        }
    }

    private fun process(work: Bitmap): DepthSegmentResult {
        val width = work.width
        val height = work.height
        val pixels = IntArray(width * height)
        work.getPixels(pixels, 0, width, 0, 0, width, height)

        val options = SubjectSegmenterOptions.Builder()
            .enableForegroundConfidenceMask()
            .enableForegroundBitmap()
            .build()
        var segmenter: SubjectSegmenter? = null
        try {
            segmenter = SubjectSegmentation.getClient(options)
            Tasks.await(segmenter.getInitTask())
            val probability = look(segmenter, work)
                ?: throw NoSubjectException("No cutout was returned")
            secondLook(segmenter, work, probability)
            return build(pixels, width, height, probability)
        } finally {
            runCatching { segmenter?.close() }
            work.recycle()
        }
    }

    /** The model's confidence per pixel of [bitmap], or null when it gave none. */
    private fun look(segmenter: SubjectSegmenter, bitmap: Bitmap): FloatArray? {
        val fitted = scaleDown(bitmap, MODEL_EDGE)
        val n = fitted.width * fitted.height
        val answer = Tasks.await(segmenter.process(InputImage.fromBitmap(fitted, 0)))
        var confidence: FloatArray? = null
        answer.foregroundConfidenceMask?.let { buffer ->
            if (buffer.capacity() >= n) {
                val out = FloatArray(n)
                buffer.rewind()
                buffer.get(out, 0, n)
                confidence = out
            }
        }
        if (confidence == null) {
            answer.foregroundBitmap?.let { fg ->
                if (fg.width * fg.height == n) {
                    val px = IntArray(n)
                    fg.getPixels(px, 0, fg.width, 0, 0, fg.width, fg.height)
                    confidence = FloatArray(n) { (px[it] ushr 24) / 255f }
                }
            }
        }
        if (fitted !== bitmap) fitted.recycle()
        val found = confidence ?: return null
        return if (fitted.width == bitmap.width && fitted.height == bitmap.height) {
            found
        } else {
            resizeBilinear(found, fitted.width, fitted.height, bitmap.width, bitmap.height)
        }
    }

    /**
     * A tall phone picture is squashed far less when only the box around the subject
     * goes through the model, so the subject gets more cells and fewer missing parts.
     * Inside the box the second answer counts, outside the first, handed over across a
     * strip along each box edge that is not the picture's own edge.
     */
    private fun secondLook(segmenter: SubjectSegmenter, work: Bitmap, probability: FloatArray) {
        val w = work.width
        val h = work.height
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) for (x in 0 until w) {
            if (probability[y * w + x] > 0.5f) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < 0) return
        val padX = ((maxX - minX + 1) * SECOND_LOOK_PAD).toInt()
        val padY = ((maxY - minY + 1) * SECOND_LOOK_PAD).toInt()
        val x0 = max(0, minX - padX)
        val y0 = max(0, minY - padY)
        val x1 = min(w, maxX + 1 + padX)
        val y1 = min(h, maxY + 1 + padY)
        val bw = x1 - x0
        val bh = y1 - y0
        if (bw >= w * SKIP_SECOND_LOOK_SHARE && bh >= h * SKIP_SECOND_LOOK_SHARE) return

        val crop = Bitmap.createBitmap(work, x0, y0, bw, bh)
        val second = try {
            look(segmenter, crop)
        } finally {
            crop.recycle()
        } ?: return
        if (second.none { it > 0.5f }) return

        val softX = bw * HANDOVER_SHARE
        val softY = bh * HANDOVER_SHARE
        for (y in 0 until bh) {
            val wy = edgeWeight(y, bh, y0 > 0, y1 < h, softY)
            for (x in 0 until bw) {
                val weight = min(wy, edgeWeight(x, bw, x0 > 0, x1 < w, softX))
                val i = (y0 + y) * w + (x0 + x)
                probability[i] = probability[i] * (1f - weight) + second[y * bw + x] * weight
            }
        }
    }

    private fun edgeWeight(pos: Int, size: Int, softLow: Boolean, softHigh: Boolean, soft: Float): Float {
        var weight = 1f
        if (softLow) weight = min(weight, smoothstep(0f, soft, pos + 0.5f))
        if (softHigh) weight = min(weight, smoothstep(0f, soft, size - pos - 0.5f))
        return weight
    }

    /** Opacity, refined edge, edge colour. */
    private fun build(pixels: IntArray, w: Int, h: Int, probability: FloatArray): DepthSegmentResult {
        val shaped = MaskShaper.shape(probability, w, h)
        val guide = FloatArray(w * h) {
            val c = pixels[it]
            (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
        }
        val refined = GuidedFilter.refine(shaped, guide, w, h, FILTER_RADIUS, FILTER_EPS, FILTER_SCALE)
        // 0.25..0.75 stretched to 0..1: a crisp edge, and the faint film of texture next to it is gone.
        val alpha = FloatArray(w * h) { ((refined[it] - 0.25f) / 0.5f).coerceIn(0f, 1f) }

        // The subject's own colour, estimated on a grid FILTER_SCALE times smaller.
        val smallR = downscaleMean(FloatArray(w * h) { ((pixels[it] shr 16) and 0xFF) / 255f }, w, h, FILTER_SCALE)
        val smallG = downscaleMean(FloatArray(w * h) { ((pixels[it] shr 8) and 0xFF) / 255f }, w, h, FILTER_SCALE)
        val smallB = downscaleMean(FloatArray(w * h) { (pixels[it] and 0xFF) / 255f }, w, h, FILTER_SCALE)
        val smallA = downscaleMean(alpha, w, h, FILTER_SCALE)
        val colors = EdgeColor.estimate(smallR.data, smallG.data, smallB.data, smallA.data, smallA.width, smallA.height)

        val out = IntArray(w * h)
        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val a = alpha[i]
                val c = pixels[i]
                var r = (c shr 16) and 0xFF
                var g = (c shr 8) and 0xFF
                var b = c and 0xFF
                if (a > 0.01f && a < 0.99f) {
                    r = (sampleSmall(colors.r, smallA.width, smallA.height, x, y) * 255f + 0.5f).toInt().coerceIn(0, 255)
                    g = (sampleSmall(colors.g, smallA.width, smallA.height, x, y) * 255f + 0.5f).toInt().coerceIn(0, 255)
                    b = (sampleSmall(colors.b, smallA.width, smallA.height, x, y) * 255f + 0.5f).toInt().coerceIn(0, 255)
                }
                val alphaByte = (a * 255f + 0.5f).toInt().coerceIn(0, 255)
                out[i] = (alphaByte shl 24) or (r shl 16) or (g shl 8) or b
                if (a > 0.1f) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) throw NoSubjectException("No clear subject found")
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(out, 0, w, 0, 0, w, h)
        return DepthSegmentResult(
            cutout = bitmap,
            bounds = DepthBounds(
                left = minX.toFloat() / w,
                top = minY.toFloat() / h,
                right = (maxX + 1).toFloat() / w,
                bottom = (maxY + 1).toFloat() / h,
            ),
        )
    }

    /** Bilinear read of a small grid at the centre of full-size pixel ([x], [y]). */
    private fun sampleSmall(grid: FloatArray, sw: Int, sh: Int, x: Int, y: Int): Float {
        val fx = ((x + 0.5f) / FILTER_SCALE - 0.5f).coerceIn(0f, (sw - 1).toFloat())
        val fy = ((y + 0.5f) / FILTER_SCALE - 0.5f).coerceIn(0f, (sh - 1).toFloat())
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, sw - 1)
        val y1 = min(y0 + 1, sh - 1)
        val tx = fx - x0
        val ty = fy - y0
        val top = grid[y0 * sw + x0] * (1f - tx) + grid[y0 * sw + x1] * tx
        val bottom = grid[y1 * sw + x0] * (1f - tx) + grid[y1 * sw + x1] * tx
        return top * (1f - ty) + bottom * ty
    }

    private fun scaleDown(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    private fun decode(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > WORK_EDGE * 2) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = open(context, uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val scaled = scaleDown(decoded, WORK_EDGE)
        if (scaled !== decoded) decoded.recycle()
        return if (scaled.isMutable) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false).also { scaled.recycle() }
    }

    internal fun open(context: Context, uri: Uri): java.io.InputStream? =
        if (uri.scheme == "file") uri.path?.let { FileInputStream(it) } else context.contentResolver.openInputStream(uri)
}

/** Finished cutouts, by what the picture is (not where it lives) and the pipeline version. */
internal object DepthCache {
    private const val KEEP = 12

    private fun dir(context: Context): File = File(context.cacheDir, "depth-cutouts").also { it.mkdirs() }

    fun keyFor(context: Context, uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-1")
        DepthPipeline.open(context, uri)?.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        } ?: return null
        digest.update(DepthPipeline.MODEL_VERSION.toString().toByteArray())
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun read(context: Context, key: String): DepthSegmentResult? = runCatching {
        val png = File(dir(context), "$key.png")
        val meta = File(dir(context), "$key.txt")
        if (!png.isFile || !meta.isFile) return null
        val bitmap = BitmapFactory.decodeFile(png.path) ?: return null
        val v = meta.readText().split(",").map { it.toFloat() }
        png.setLastModified(System.currentTimeMillis())
        DepthSegmentResult(bitmap, DepthBounds(v[0], v[1], v[2], v[3]))
    }.getOrNull()

    fun write(context: Context, key: String, result: DepthSegmentResult) {
        runCatching {
            val directory = dir(context)
            File(directory, "$key.png").outputStream().use { result.cutout.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val b = result.bounds
            File(directory, "$key.txt").writeText("${b.left},${b.top},${b.right},${b.bottom}")
            directory.listFiles { f -> f.extension == "png" }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(KEEP)
                ?.forEach { old ->
                    old.delete()
                    File(directory, old.nameWithoutExtension + ".txt").delete()
                }
        }
    }
}

/** The picture holds no subject the model could find, as opposed to the model failing to run. */
class NoSubjectException(message: String) : IllegalStateException(message)

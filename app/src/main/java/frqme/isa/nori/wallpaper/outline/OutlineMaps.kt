package frqme.isa.nori.wallpaper.outline

import frqme.isa.nori.wallpaper.depth.boxMean
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * What the transition shader reads, both as opaque ARGB so nothing is premultiplied away.
 * [field]: R is the pen's line order (0 = no line, 1..255 along the contour), G the depth inside
 * the subject (0 at the edge, 255 deepest), B the signed distance to the edge (negative inside).
 * [order]: R is when the outside is reached when it spreads outward from the subject.
 */
class OutlineMaps(
    val width: Int,
    val height: Int,
    val field: IntArray,
    val order: IntArray,
    val centerX: Float,
    val centerY: Float,
)

object OutlineMapBuilder {
    /** Map pixels the signed distance covers on either side of the edge. */
    const val RANGE = 12f
    const val LONG_EDGE = 720

    private const val MIN_LINE_PIXELS = 40
    private const val MIN_AREA_SHARE = 0.0008f
    private const val DEEP_PERCENTILE = 0.99f
    private const val FAR = 1e20f

    /** The map's size for a screen of [width] x [height]: [LONG_EDGE] at most, shape kept. */
    fun mapSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = min(1f, LONG_EDGE.toFloat() / max(width, height))
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** Null when [alpha] (0..1 per pixel) holds no subject worth an outline. */
    fun build(alpha: FloatArray, w: Int, h: Int, seed: Long): OutlineMaps? {
        val n = w * h
        require(alpha.size == n) { "alpha must be $w x $h" }
        val subject = BooleanArray(n) { alpha[it] > 0.5f }
        val area = subject.count { it }
        if (area < MIN_AREA_SHARE * n || area == n) return null

        val toSubject = distanceTo(subject, w, h)
        val toRest = distanceTo(BooleanArray(n) { !subject[it] }, w, h)
        // The edge lies half a pixel from the nearest pixel centre on either side.
        val signed = FloatArray(n) { if (subject[it]) -(toRest[it] - 0.5f) else toSubject[it] - 0.5f }
        val depth = innerDepth(subject, toRest)
        val arrival = outwardOrder(subject, toSubject, w, h, seed)
        val line = lineOrder(subject, w, h)

        var sumX = 0.0
        var sumY = 0.0
        for (i in 0 until n) if (subject[i]) {
            sumX += i % w + 0.5
            sumY += i / w + 0.5
        }
        val field = IntArray(n) { i ->
            val g = (depth[i] * 255f + 0.5f).toInt().coerceIn(0, 255)
            val sd = signed[i].coerceIn(-RANGE, RANGE)
            val b = ((sd / RANGE * 0.5f + 0.5f) * 255f + 0.5f).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (line[i] shl 16) or (g shl 8) or b
        }
        val order = IntArray(n) { (0xFF shl 24) or (((arrival[it] * 255f + 0.5f).toInt().coerceIn(0, 255)) shl 16) }
        return OutlineMaps(w, h, field, order, (sumX / area / w).toFloat(), (sumY / area / h).toFloat())
    }

    /** Distance from every pixel to the nearest pixel of [source] (0 on it). Exact (Felzenszwalb and Huttenlocher). */
    internal fun distanceTo(source: BooleanArray, w: Int, h: Int): FloatArray {
        val grid = FloatArray(w * h) { if (source[it]) 0f else FAR }
        val n = max(w, h)
        val f = FloatArray(n)
        val d = FloatArray(n)
        val v = IntArray(n)
        val z = FloatArray(n + 1)
        for (x in 0 until w) {
            for (y in 0 until h) f[y] = grid[y * w + x]
            transform1d(f, h, d, v, z)
            for (y in 0 until h) grid[y * w + x] = d[y]
        }
        for (y in 0 until h) {
            for (x in 0 until w) f[x] = grid[y * w + x]
            transform1d(f, w, d, v, z)
            for (x in 0 until w) grid[y * w + x] = d[x]
        }
        return FloatArray(w * h) { sqrt(grid[it]) }
    }

    private fun transform1d(f: FloatArray, n: Int, d: FloatArray, v: IntArray, z: FloatArray) {
        var k = 0
        v[0] = 0
        z[0] = -FAR
        z[1] = FAR
        for (q in 1 until n) {
            var s = ((f[q] + q.toFloat() * q) - (f[v[k]] + v[k].toFloat() * v[k])) / (2f * q - 2f * v[k])
            while (s <= z[k]) {
                k--
                s = ((f[q] + q.toFloat() * q) - (f[v[k]] + v[k].toFloat() * v[k])) / (2f * q - 2f * v[k])
            }
            k++
            v[k] = q
            z[k] = s
            z[k + 1] = FAR
        }
        k = 0
        for (q in 0 until n) {
            while (z[k + 1] < q) k++
            val dx = (q - v[k]).toFloat()
            d[q] = dx * dx + f[v[k]]
        }
    }

    /** 0 on the edge to 1 at the deepest point (its 99th percentile, so one spike does not flatten the rest). */
    private fun innerDepth(subject: BooleanArray, toRest: FloatArray): FloatArray {
        val depths = FloatArray(subject.count { it })
        var k = 0
        for (i in subject.indices) if (subject[i]) depths[k++] = toRest[i]
        depths.sort()
        val deep = max(depths[((depths.size - 1) * DEEP_PERCENTILE).toInt()], 1f)
        return FloatArray(subject.size) { if (subject[it]) (toRest[it] / deep).coerceIn(0f, 1f) else 0f }
    }

    /**
     * Outwards from the subject. The distance is roughened with noise so the front is not a plain
     * offset of the silhouette, then turned into a rank so area arrives at a steady rate.
     */
    private fun outwardOrder(subject: BooleanArray, toSubject: FloatArray, w: Int, h: Int, seed: Long): FloatArray {
        val random = Random(seed)
        val coarse = valueNoise(w, h, w / 9f, random)
        val fine = valueNoise(w, h, w / 28f, random)
        val longest = max(w, h)
        val outside = IntArray(subject.count { !it })
        var k = 0
        for (i in subject.indices) if (!subject[i]) outside[k++] = i
        // Sorting (float bits, index) pairs: non-negative float bits order like the floats.
        val keys = LongArray(outside.size) { j ->
            val i = outside[j]
            val noise = 0.6f * coarse[i] + 0.4f * fine[i]
            val warped = toSubject[i] * (0.75f + 0.5f * noise) + noise * 0.08f * longest
            (warped.toRawBits().toLong() shl 32) or i.toLong()
        }
        keys.sort()
        val order = FloatArray(subject.size)
        val last = max(keys.size - 1, 1).toFloat()
        for (rank in keys.indices) order[(keys[rank] and 0xFFFFFFFFL).toInt()] = rank / last
        return boxMean(order, w, h, 2)
    }

    private fun valueNoise(w: Int, h: Int, cell: Float, random: Random): FloatArray {
        val gw = ceil(w / cell).toInt() + 2
        val gh = ceil(h / cell).toInt() + 2
        val grid = FloatArray(gw * gh) { random.nextFloat() }
        fun smooth(t: Float) = t * t * (3f - 2f * t)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val fy = y / cell
            val y0 = fy.toInt()
            val ty = smooth(fy - y0)
            for (x in 0 until w) {
                val fx = x / cell
                val x0 = fx.toInt()
                val tx = smooth(fx - x0)
                val a = grid[y0 * gw + x0]
                val b = grid[y0 * gw + x0 + 1]
                val c = grid[(y0 + 1) * gw + x0]
                val d = grid[(y0 + 1) * gw + x0 + 1]
                out[y * w + x] = (a * (1f - tx) + b * tx) * (1f - ty) + (c * (1f - tx) + d * tx) * ty
            }
        }
        return out
    }

    /**
     * R of the field. Each closed edge (the outline, and any hole in the subject) gets its own
     * order: 1 at its top pixel up to 255 half way round, the same from both sides, so two pens
     * set off together and meet. Tiny edges get no line, and none runs along the picture's border.
     */
    private fun lineOrder(subject: BooleanArray, w: Int, h: Int): IntArray {
        val n = w * h
        val edge = BooleanArray(n)
        for (y in 2 until h - 2) for (x in 2 until w - 2) {
            val i = y * w + x
            if (subject[i] && (!subject[i - 1] || !subject[i + 1] || !subject[i - w] || !subject[i + w])) edge[i] = true
        }
        val value = IntArray(n)
        val best = FloatArray(n) { FAR }
        val queue = PriorityQueue<Long>()
        val steps = intArrayOf(-w - 1, -w, -w + 1, -1, 1, w - 1, w, w + 1)
        val seen = BooleanArray(n)
        val group = IntArray(n)
        val along = FloatArray(n) { FAR }

        fun neighbours(i: Int, action: (Int, Float) -> Unit) {
            val x = i % w
            for (s in steps.indices) {
                val dx = if (s == 0 || s == 3 || s == 5) -1 else if (s == 2 || s == 4 || s == 7) 1 else 0
                val nx = x + dx
                if (nx < 0 || nx >= w) continue
                val j = i + steps[s]
                if (j < 0 || j >= n) continue
                action(j, if (steps[s] == -w || steps[s] == w || steps[s] == -1 || steps[s] == 1) 1f else 1.4142135f)
            }
        }

        for (start in 0 until n) {
            if (!edge[start] || seen[start]) continue
            // The closed edge this pixel is on.
            val members = ArrayList<Int>()
            val stack = ArrayDeque<Int>()
            seen[start] = true
            stack.add(start)
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                members.add(i)
                neighbours(i) { j, _ -> if (edge[j] && !seen[j]) { seen[j] = true; stack.add(j) } }
            }
            if (members.size < MIN_LINE_PIXELS) continue
            // Walking distance from the top pixel; the nearer way round is what a graph walk finds.
            val top = members.minWith(compareBy({ it / w }, { it % w }))
            queue.clear()
            along[top] = 0f
            queue.add(top.toLong())
            while (queue.isNotEmpty()) {
                val packed = queue.poll()
                val i = (packed and 0xFFFFFFFFL).toInt()
                val d = java.lang.Float.intBitsToFloat((packed ushr 32).toInt())
                if (d > along[i]) continue
                neighbours(i) { j, step ->
                    if (edge[j] && d + step < along[j]) {
                        along[j] = d + step
                        queue.add((( d + step).toRawBits().toLong() shl 32) or j.toLong())
                    }
                }
            }
            var farthest = 1f
            for (i in members) if (along[i] < FAR && along[i] > farthest) farthest = along[i]
            for (i in members) {
                val share = (along[i] / farthest).coerceIn(0f, 1f)
                group[i] = 1 + (share * 254f + 0.5f).toInt().coerceIn(0, 254)
            }
        }

        // The order spreads from each edge pixel to the pixels around it, the nearest edge winning.
        for (i in 0 until n) if (group[i] > 0) {
            best[i] = 0f
            value[i] = group[i]
            queue.add((0f.toRawBits().toLong() shl 32) or i.toLong())
        }
        while (queue.isNotEmpty()) {
            val packed = queue.poll()
            val i = (packed and 0xFFFFFFFFL).toInt()
            val d = java.lang.Float.intBitsToFloat((packed ushr 32).toInt())
            if (d > best[i]) continue
            neighbours(i) { j, step ->
                val nd = d + step
                if (nd < RANGE && nd < best[j]) {
                    best[j] = nd
                    value[j] = value[i]
                    queue.add((nd.toRawBits().toLong() shl 32) or j.toLong())
                }
            }
        }
        return value
    }
}

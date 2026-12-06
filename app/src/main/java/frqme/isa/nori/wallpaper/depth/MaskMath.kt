package frqme.isa.nori.wallpaper.depth

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** A single-channel float image. */
internal class Grid(val data: FloatArray, val width: Int, val height: Int)

/** Bilinear resize with pixel-centre alignment. */
internal fun resizeBilinear(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
    if (sw == dw && sh == dh) return src.copyOf()
    val out = FloatArray(dw * dh)
    val xRatio = sw.toFloat() / dw
    val yRatio = sh.toFloat() / dh
    for (y in 0 until dh) {
        val fy = ((y + 0.5f) * yRatio - 0.5f).coerceIn(0f, (sh - 1).toFloat())
        val y0 = fy.toInt()
        val y1 = min(y0 + 1, sh - 1)
        val ty = fy - y0
        for (x in 0 until dw) {
            val fx = ((x + 0.5f) * xRatio - 0.5f).coerceIn(0f, (sw - 1).toFloat())
            val x0 = fx.toInt()
            val x1 = min(x0 + 1, sw - 1)
            val tx = fx - x0
            val top = src[y0 * sw + x0] * (1f - tx) + src[y0 * sw + x1] * tx
            val bottom = src[y1 * sw + x0] * (1f - tx) + src[y1 * sw + x1] * tx
            out[y * dw + x] = top * (1f - ty) + bottom * ty
        }
    }
    return out
}

/** Average of each [factor] x [factor] block; blocks at the right and bottom may be smaller. */
internal fun downscaleMean(src: FloatArray, w: Int, h: Int, factor: Int): Grid {
    if (factor <= 1) return Grid(src, w, h)
    val dw = ceil(w / factor.toFloat()).toInt()
    val dh = ceil(h / factor.toFloat()).toInt()
    val out = FloatArray(dw * dh)
    for (by in 0 until dh) {
        val y0 = by * factor
        val y1 = min(h, y0 + factor)
        for (bx in 0 until dw) {
            val x0 = bx * factor
            val x1 = min(w, x0 + factor)
            var sum = 0f
            for (y in y0 until y1) for (x in x0 until x1) sum += src[y * w + x]
            out[by * dw + bx] = sum / ((y1 - y0) * (x1 - x0))
        }
    }
    return Grid(out, dw, dh)
}

/** Mean over a (2r+1) square window, shrinking at the borders; O(n) through running sums. */
internal fun boxMean(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
    val tmp = FloatArray(src.size)
    val out = FloatArray(src.size)
    val prefix = DoubleArray(max(w, h) + 1)
    for (y in 0 until h) {
        val row = y * w
        for (x in 0 until w) prefix[x + 1] = prefix[x] + src[row + x]
        for (x in 0 until w) {
            val lo = max(0, x - r)
            val hi = min(w, x + r + 1)
            tmp[row + x] = ((prefix[hi] - prefix[lo]) / (hi - lo)).toFloat()
        }
    }
    for (x in 0 until w) {
        for (y in 0 until h) prefix[y + 1] = prefix[y] + tmp[y * w + x]
        for (y in 0 until h) {
            val lo = max(0, y - r)
            val hi = min(h, y + r + 1)
            out[y * w + x] = ((prefix[hi] - prefix[lo]) / (hi - lo)).toFloat()
        }
    }
    return out
}

/**
 * Turns the model's confidence into an opacity per pixel.
 *
 * Sure pixels are the core. Unsure pixels that hang together with the core count
 * as subject, so a doubtful head on a sure body stays whole. Everything else gets a
 * plain feather, and small holes fully inside the subject are filled.
 */
object MaskShaper {
    const val CORE = 0.8f
    const val CANDIDATE = 0.14f
    const val FULL = 0.2f
    const val FEATHER_LOW = 0.35f
    const val FEATHER_HIGH = 0.65f

    /** Holes bigger than this share of the picture are real gaps (between an arm and a body). */
    const val MAX_HOLE_SHARE = 0.02f

    fun shape(confidence: FloatArray, width: Int, height: Int): FloatArray {
        val n = width * height
        require(confidence.size == n) { "mask size does not match" }
        val alpha = FloatArray(n) { smoothstep(FEATHER_LOW, FEATHER_HIGH, confidence[it]) }
        growFromCore(confidence, width, height, alpha)
        fillHoles(alpha, width, height)
        return alpha
    }

    private fun growFromCore(conf: FloatArray, w: Int, h: Int, alpha: FloatArray) {
        val n = w * h
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        for (i in 0 until n) if (conf[i] >= CORE) {
            seen[i] = true
            queue[tail++] = i
        }
        fun push(j: Int) {
            if (!seen[j] && conf[j] >= CANDIDATE) {
                seen[j] = true
                queue[tail++] = j
            }
        }
        while (head < tail) {
            val i = queue[head++]
            alpha[i] = max(alpha[i], smoothstep(CANDIDATE, FULL, conf[i]))
            val x = i % w
            val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }
    }

    private fun fillHoles(alpha: FloatArray, w: Int, h: Int) {
        val n = w * h
        val reached = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        fun push(j: Int) {
            if (!reached[j] && alpha[j] < 0.5f) {
                reached[j] = true
                queue[tail++] = j
            }
        }
        // Background that touches the picture's edge is the real background.
        for (x in 0 until w) {
            push(x)
            push((h - 1) * w + x)
        }
        for (y in 0 until h) {
            push(y * w)
            push(y * w + w - 1)
        }
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            val y = i / w
            if (x > 0) push(i - 1)
            if (x < w - 1) push(i + 1)
            if (y > 0) push(i - w)
            if (y < h - 1) push(i + w)
        }
        // What is left is enclosed by the subject. Fill the small pockets.
        val limit = (n * MAX_HOLE_SHARE).toInt()
        for (start in 0 until n) {
            if (alpha[start] >= 0.5f || reached[start]) continue
            head = 0
            tail = 0
            reached[start] = true
            queue[tail++] = start
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                if (x > 0) push(i - 1)
                if (x < w - 1) push(i + 1)
                if (y > 0) push(i - w)
                if (y < h - 1) push(i + w)
            }
            if (tail <= limit) for (k in 0 until tail) alpha[queue[k]] = 1f
        }
    }
}

/**
 * Guided filter (He, Sun, Tang), fast form: the linear model is fitted on a grid
 * [scale] times smaller and applied to every full-size pixel, so the edge lands on the
 * picture's own contour.
 */
object GuidedFilter {
    fun refine(
        p: FloatArray,
        guide: FloatArray,
        width: Int,
        height: Int,
        radius: Int,
        eps: Float,
        scale: Int,
    ): FloatArray {
        val sp = downscaleMean(p, width, height, scale)
        val si = downscaleMean(guide, width, height, scale)
        val w = sp.width
        val h = sp.height
        val n = w * h
        val meanI = boxMean(si.data, w, h, radius)
        val meanP = boxMean(sp.data, w, h, radius)
        val corrI = boxMean(FloatArray(n) { si.data[it] * si.data[it] }, w, h, radius)
        val corrIp = boxMean(FloatArray(n) { si.data[it] * sp.data[it] }, w, h, radius)
        val a = FloatArray(n)
        val b = FloatArray(n)
        for (i in 0 until n) {
            val variance = corrI[i] - meanI[i] * meanI[i]
            val covariance = corrIp[i] - meanI[i] * meanP[i]
            a[i] = covariance / (variance + eps)
            b[i] = meanP[i] - a[i] * meanI[i]
        }
        val meanA = resizeBilinear(boxMean(a, w, h, radius), w, h, width, height)
        val meanB = resizeBilinear(boxMean(b, w, h, radius), w, h, width, height)
        return FloatArray(width * height) { (meanA[it] * guide[it] + meanB[it]).coerceIn(0f, 1f) }
    }
}

/**
 * Subject colour at soft edges. An edge pixel is a mix of subject and background, so
 * its own colour carries a fringe of the old background. Blur fusion (Forte and Pitie,
 * 2021) estimates the subject's colour from alpha-weighted local means.
 */
object EdgeColor {
    class Colors(val r: FloatArray, val g: FloatArray, val b: FloatArray)

    fun estimate(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        alpha: FloatArray,
        w: Int,
        h: Int,
        radii: IntArray = intArrayOf(11, 1),
    ): Colors {
        val n = w * h
        val image = arrayOf(r, g, b)
        var fg = arrayOf(r.copyOf(), g.copyOf(), b.copyOf())
        var bg = arrayOf(r.copyOf(), g.copyOf(), b.copyOf())
        val inverse = FloatArray(n) { 1f - alpha[it] }
        for (radius in radii) {
            val blurAlpha = boxMean(alpha, w, h, radius)
            val blurInverse = boxMean(inverse, w, h, radius)
            val nextFg = Array(3) { FloatArray(n) }
            val nextBg = Array(3) { FloatArray(n) }
            for (c in 0 until 3) {
                val blurF = boxMean(FloatArray(n) { fg[c][it] * alpha[it] }, w, h, radius)
                val blurB = boxMean(FloatArray(n) { bg[c][it] * inverse[it] }, w, h, radius)
                for (i in 0 until n) {
                    val f = blurF[i] / (blurAlpha[i] + 1e-5f)
                    val bk = blurB[i] / (blurInverse[i] + 1e-5f)
                    val residual = image[c][i] - alpha[i] * f - inverse[i] * bk
                    nextFg[c][i] = (f + alpha[i] * residual).coerceIn(0f, 1f)
                    nextBg[c][i] = (bk + inverse[i] * residual).coerceIn(0f, 1f)
                }
            }
            fg = nextFg
            bg = nextBg
        }
        return Colors(fg[0], fg[1], fg[2])
    }
}

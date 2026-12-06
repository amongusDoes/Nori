package frqme.isa.nori.wallpaper.depth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DepthMathTest {
    private fun grid(w: Int, h: Int, f: (Int, Int) -> Float) = FloatArray(w * h) { f(it % w, it / w) }

    @Test
    fun smoothstepEndsAndMiddle() {
        assertEquals(0f, smoothstep(0.2f, 0.8f, 0.1f), 1e-6f)
        assertEquals(1f, smoothstep(0.2f, 0.8f, 0.9f), 1e-6f)
        assertEquals(0.5f, smoothstep(0.2f, 0.8f, 0.5f), 1e-6f)
    }

    @Test
    fun resizeKeepsAConstantImage() {
        val out = resizeBilinear(FloatArray(12) { 0.4f }, 4, 3, 9, 7)
        assertTrue(out.all { abs(it - 0.4f) < 1e-5f })
    }

    @Test
    fun boxMeanOfConstantIsConstant() {
        val out = boxMean(FloatArray(50) { 0.7f }, 10, 5, 2)
        assertTrue(out.all { abs(it - 0.7f) < 1e-5f })
    }

    @Test
    fun emptyMaskStaysEmpty() {
        assertTrue(MaskShaper.shape(FloatArray(100), 10, 10).all { it == 0f })
    }

    @Test
    fun unsureRingBesideTheCoreCountsButALoneSpeckDoesNot() {
        val conf = grid(20, 20) { x, y ->
            when {
                x in 5..10 && y in 5..10 -> 0.9f
                x in 3..12 && y in 3..12 -> 0.25f
                x == 17 && y == 17 -> 0.25f
                else -> 0f
            }
        }
        val alpha = MaskShaper.shape(conf, 20, 20)
        assertTrue(alpha[4 * 20 + 4] > 0.9f)
        assertEquals(0f, alpha[17 * 20 + 17], 1e-6f)
    }

    @Test
    fun smallHoleInsideTheSubjectIsFilled() {
        val conf = grid(20, 20) { x, y -> if (x in 9..10 && y in 9..10) 0f else 0.9f }
        val alpha = MaskShaper.shape(conf, 20, 20)
        assertEquals(1f, alpha[9 * 20 + 9], 1e-6f)
    }

    @Test
    fun aLargeEnclosedGapStaysBackground() {
        val conf = grid(30, 30) { x, y ->
            val outer = x in 4..25 && y in 4..25
            val inner = x in 6..23 && y in 6..23
            if (outer && !inner) 0.9f else 0f
        }
        val alpha = MaskShaper.shape(conf, 30, 30)
        assertEquals(0f, alpha[15 * 30 + 15], 1e-6f)
    }

    @Test
    fun guidedFilterKeepsAConstantImage() {
        val p = FloatArray(80) { 0.5f }
        val guide = grid(10, 8) { x, y -> (x * 7 + y * 3) % 10 / 10f }
        val out = GuidedFilter.refine(p, guide, 10, 8, radius = 2, eps = 1e-3f, scale = 1)
        assertTrue(out.all { abs(it - 0.5f) < 1e-3f })
    }

    @Test
    fun guidedFilterRemovesNoiseInFlatAreasAndKeepsTheEdgeWhereTheGuideHasIt() {
        val w = 40
        val h = 12
        val guide = grid(w, h) { x, _ -> if (x < 20) 0.1f else 0.9f }
        val ideal = grid(w, h) { x, _ -> if (x < 20) 0.2f else 0.8f }
        // The same two levels with a checkerboard of +-0.15 on top (no clamping involved).
        val noisy = grid(w, h) { x, y -> ideal[y * w + x] + if ((x + y) % 2 == 0) 0.15f else -0.15f }
        val refined = GuidedFilter.refine(noisy, guide, w, h, radius = 3, eps = 1e-3f, scale = 1)
        fun error(a: FloatArray) = a.indices.sumOf { abs(a[it] - ideal[it]).toDouble() } / a.size
        assertTrue("noise should shrink a lot", error(refined) < error(noisy) * 0.3)
        // Far from the edge the levels are kept, and the step is still between x=19 and x=20.
        val row = 6 * w
        assertEquals(0.2f, refined[row + 5], 0.03f)
        assertEquals(0.8f, refined[row + 35], 0.03f)
        assertTrue(refined[row + 19] < 0.5f)
        assertTrue(refined[row + 20] > 0.5f)
    }

    @Test
    fun edgeColourRecoversTheSubjectOverARedBackground() {
        val w = 21
        val alpha = FloatArray(w) { if (it < 10) 1f else if (it == 10) 0.5f else 0f }
        val r = FloatArray(w) { if (it < 10) 0f else if (it == 10) 0.5f else 1f }
        val g = FloatArray(w)
        val b = FloatArray(w) { if (it < 10) 1f else if (it == 10) 0.5f else 0f }
        val colors = EdgeColor.estimate(r, g, b, alpha, w, 1)
        assertTrue("blue at the edge", colors.b[10] > 0.9f)
        assertTrue("no red fringe", colors.r[10] < 0.1f)
    }
}

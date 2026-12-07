package frqme.isa.nori.wallpaper.outline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

class OutlineMapBuilderTest {
    private val side = 80

    private fun square(x0: Int, x1: Int, y0: Int, y1: Int) =
        FloatArray(side * side) { if ((it % side) in x0..x1 && (it / side) in y0..y1) 1f else 0f }

    private fun channel(pixel: Int, shift: Int) = (pixel shr shift) and 0xFF
    private fun signed(maps: OutlineMaps, x: Int, y: Int) =
        (channel(maps.field[y * maps.width + x], 0) / 255f * 2f - 1f) * OutlineMapBuilder.RANGE

    @Test
    fun distanceMatchesBruteForce() {
        val w = 17
        val h = 11
        val random = Random(7)
        val source = BooleanArray(w * h) { random.nextInt(12) == 0 }
        source[5] = true
        val fast = OutlineMapBuilder.distanceTo(source, w, h)
        for (i in source.indices) {
            var best = Float.MAX_VALUE
            for (j in source.indices) if (source[j]) {
                val dx = (i % w - j % w).toFloat()
                val dy = (i / w - j / w).toFloat()
                best = min(best, sqrt(dx * dx + dy * dy))
            }
            assertEquals(best, fast[i], 1e-3f)
        }
    }

    @Test
    fun noSubjectGivesNoMaps() {
        assertNull(OutlineMapBuilder.build(FloatArray(side * side), side, side, 1L))
    }

    @Test
    fun aTinySpeckGivesNoMaps() {
        assertNull(OutlineMapBuilder.build(square(40, 41, 40, 41), side, side, 1L))
    }

    @Test
    fun signedDistanceIsNegativeInsideAndPositiveOutside() {
        val maps = OutlineMapBuilder.build(square(25, 54, 25, 54), side, side, 1L)!!
        assertTrue(signed(maps, 40, 40) < -5f)
        assertTrue(signed(maps, 5, 5) > 5f)
        // Next to the edge the distance is about half a pixel either side.
        assertEquals(-0.5f, signed(maps, 25, 40), 0.2f)
        assertEquals(0.5f, signed(maps, 24, 40), 0.2f)
    }

    @Test
    fun depthIsDeepestAtTheCentreAndZeroOutside() {
        val maps = OutlineMapBuilder.build(square(25, 54, 25, 54), side, side, 1L)!!
        assertTrue(channel(maps.field[40 * side + 40], 8) >= 240)
        assertEquals(0, channel(maps.field[5 * side + 5], 8))
    }

    @Test
    fun theLineOrderRunsFromTheTopAroundBothWays() {
        val maps = OutlineMapBuilder.build(square(25, 54, 25, 54), side, side, 1L)!!
        val start = channel(maps.field[25 * side + 25], 16)
        val opposite = channel(maps.field[54 * side + 54], 16)
        val farAway = channel(maps.field[5 * side + 5], 16)
        assertTrue("starts at the top", start in 1..10)
        assertTrue("ends half way round", opposite >= 245)
        assertEquals("no line far from the edge", 0, farAway)
        // Both ways round reach the far corner at the same time: the two other corners match.
        val a = channel(maps.field[25 * side + 54], 16)
        val b = channel(maps.field[54 * side + 25], 16)
        assertTrue(kotlin.math.abs(a - b) <= 12)
    }

    @Test
    fun theOutsideArrivesFromNearToFar() {
        val maps = OutlineMapBuilder.build(square(25, 54, 25, 54), side, side, 3L)!!
        var nearSum = 0f
        var nearCount = 0
        var farSum = 0f
        var farCount = 0
        for (y in 0 until side) for (x in 0 until side) {
            val sd = signed(maps, x, y)
            val arrival = channel(maps.order[y * side + x], 16) / 255f
            if (sd > 0f && sd < 3f) { nearSum += arrival; nearCount++ }
            if (sd >= RANGE_FAR) { farSum += arrival; farCount++ }
        }
        assertTrue(nearCount > 0 && farCount > 0)
        assertTrue(nearSum / nearCount < farSum / farCount)
    }

    @Test
    fun theCentreIsTheSubjectsCentre() {
        val maps = OutlineMapBuilder.build(square(25, 54, 25, 54), side, side, 1L)
        assertNotNull(maps)
        assertEquals(0.5f, maps!!.centerX, 0.01f)
        assertEquals(0.5f, maps.centerY, 0.01f)
    }

    private companion object {
        // The signed distance saturates at the map's range, so "far" is anything at that range.
        const val RANGE_FAR = 11.9f
    }
}

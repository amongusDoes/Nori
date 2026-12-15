package frqme.isa.nori.wallpaper.turn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnMathTest {
    @Test
    fun rollReadsUprightClockwiseAndAnticlockwise() {
        assertEquals(0f, TurnMath.roll(0f, 9.81f)!!, 0.01f)
        assertEquals(90f, TurnMath.roll(-9.81f, 0f)!!, 0.01f)
        assertEquals(-90f, TurnMath.roll(9.81f, 0f)!!, 0.01f)
    }

    @Test
    fun rollIsUnknownWhenLyingFlat() {
        assertNull(TurnMath.roll(0.4f, 0.4f))
        assertNotNull(TurnMath.roll(0f, 9f))
    }

    @Test
    fun leanTakesTheShortWayRound() {
        assertEquals(20f, TurnMath.lean(170f, -170f), 0.001f)
        assertEquals(90f, TurnMath.lean(90f, 0f), 0.001f)
    }

    @Test
    fun engagesOnlyPastTheEngageAngle() {
        assertTrue(TurnMath.engages(55f, 0f, 50f))
        assertFalse(TurnMath.engages(40f, 0f, 50f))
        assertTrue(TurnMath.engages(-60f, 0f, 50f))
    }

    @Test
    fun fromASideOnlyTowardsUprightEngages() {
        assertTrue(TurnMath.engages(20f, 90f, 50f))
        assertFalse(TurnMath.engages(100f, 90f, 50f))
        assertFalse(TurnMath.engages(150f, 90f, 50f))
    }

    @Test
    fun upsideDownNeverEngages() {
        assertFalse(TurnMath.engages(170f, 0f, 50f))
    }

    @Test
    fun aTurnIsCalledOffBelowTheReleaseLine() {
        assertFalse(TurnMath.releases(45f, 0f, 50f))
        assertTrue(TurnMath.releases(30f, 0f, 50f))
    }

    @Test
    fun commitsFromTheCommitLean() {
        assertFalse(TurnMath.commits(60f, 0f))
        assertTrue(TurnMath.commits(70f, 0f))
    }

    @Test
    fun sideIsTheWayTheHandLeansOrUprightFromASide() {
        assertEquals(90f, TurnMath.side(60f, 0f), 0f)
        assertEquals(-90f, TurnMath.side(-60f, 0f), 0f)
        assertEquals(0f, TurnMath.side(20f, 90f), 0f)
    }

    @Test
    fun handAngleStartsAtRestAndArrivesShortOfTheSide() {
        assertEquals(0f, TurnMath.handAngle(50f, 0f, 90f, 50f), 0.001f)
        assertEquals(90f, TurnMath.handAngle(82f, 0f, 90f, 50f), 0.001f)
        val middle = TurnMath.handAngle(66f, 0f, 90f, 50f)
        assertTrue(middle > 0f && middle < 90f)
    }

    @Test
    fun springClosesInWithoutOvershootingFromRest() {
        var m = TurnMath.Motion(0f, 0f)
        var previous = 0f
        repeat(90) {
            m = TurnMath.springStep(m, 90f, 1f / 60f, 15f)
            assertTrue("never goes back", m.angle >= previous - 1e-4f)
            assertTrue("never passes the target", m.angle <= 90f + 1e-3f)
            previous = m.angle
        }
        assertEquals(90f, m.angle, 0.5f)
    }

    @Test
    fun springStepsAddUpWhateverTheFrameLength() {
        var coarse = TurnMath.Motion(0f, 0f)
        coarse = TurnMath.springStep(coarse, 90f, 0.2f, 15f)
        var fine = TurnMath.Motion(0f, 0f)
        repeat(20) { fine = TurnMath.springStep(fine, 90f, 0.01f, 15f) }
        assertEquals(coarse.angle, fine.angle, 0.01f)
    }

    @Test
    fun coverScaleIsOneWhenTheBoxFitsAndGrowsWhenTurned() {
        assertEquals(1f, TurnMath.coverScale(1080f, 2400f, 1080f, 2400f, 0f), 1e-4f)
        // A landscape box turned a quarter fills a portrait screen exactly.
        assertEquals(1f, TurnMath.coverScale(2400f, 1080f, 1080f, 2400f, 90f), 1e-4f)
        assertTrue(TurnMath.coverScale(1080f, 2400f, 1080f, 2400f, 45f) > 1.2f)
    }

    @Test
    fun landscapeFadesInBetweenTheMiddleThirds() {
        assertEquals(0f, TurnMath.landscapeWeight(0f), 0f)
        assertEquals(0f, TurnMath.landscapeWeight(20f), 0f)
        assertEquals(0.5f, TurnMath.landscapeWeight(45f), 0.01f)
        assertEquals(1f, TurnMath.landscapeWeight(90f), 0f)
        assertEquals(1f, TurnMath.landscapeWeight(-90f), 0f)
    }

    @Test
    fun displayRotationMapsToTheSideTheHandTurnedTo() {
        assertEquals(0f, TurnMath.restDegrees(0), 0f)
        assertEquals(-90f, TurnMath.restDegrees(1), 0f)
        assertEquals(90f, TurnMath.restDegrees(3), 0f)
    }

    @Test
    fun theRevealWaitsForBothTheFrameAndTheWallpaper() {
        assertFalse(TurnMath.revealReady(frameCommitted = false, wallpaperReady = true, waitedMillis = 100, limitMillis = 900))
        assertFalse(TurnMath.revealReady(frameCommitted = true, wallpaperReady = false, waitedMillis = 100, limitMillis = 900))
        assertTrue(TurnMath.revealReady(frameCommitted = true, wallpaperReady = true, waitedMillis = 100, limitMillis = 900))
    }

    @Test
    fun theRevealStartsAnywayAfterTheLimit() {
        assertTrue(TurnMath.revealReady(frameCommitted = false, wallpaperReady = false, waitedMillis = 900, limitMillis = 900))
    }

    @Test
    fun theFadeInReachesOneAndStaysThere() {
        var alpha = 0f
        var previous = 0f
        repeat(30) {
            alpha = TurnMath.fadeIn(alpha, 1f / 60f, 0.14f)
            assertTrue(alpha >= previous)
            previous = alpha
        }
        assertEquals(1f, alpha, 0f)
    }
}

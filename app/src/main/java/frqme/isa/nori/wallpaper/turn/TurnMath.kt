package frqme.isa.nori.wallpaper.turn

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Arithmetic of the turn. Angles are degrees clockwise as the person sees the phone:
 * 0 is upright portrait, +90 is turned clockwise onto its right side (the display
 * then shows reverse landscape) and -90 is turned anticlockwise.
 */
object TurnMath {
    const val SIDE = 90f

    /** Gravity in the screen plane below this (of 9.81) means the phone lies flat. */
    private const val FLAT_GRAVITY = 6f

    /** The turn is called off this far below the angle that started it. */
    private const val RELEASE_MARGIN = 12f

    /** From this lean on, the hand is committed and the picture finishes the turn. */
    private const val COMMIT_LEAN = 68f

    /** The picture is fully turned this far short of a side: a hand rarely gets all the way. */
    private const val ARRIVE_SHORT = 10f

    /** Leaning further than this from where the display stands means upside down. */
    private const val UPSIDE_DOWN_LEAN = 120f

    /** Where the landscape picture fades in and out, as a share of a quarter turn. */
    private const val FADE_FROM = 0.3f
    private const val FADE_TO = 0.7f

    fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * Clockwise lean from gravity in the screen plane, or null when the phone lies too flat.
     * Upright gravity reads +y; turned clockwise, x reads negative.
     */
    fun roll(gravityX: Float, gravityY: Float): Float? {
        if (hypot(gravityX, gravityY) < FLAT_GRAVITY) return null
        return Math.toDegrees(atan2(-gravityX, gravityY).toDouble()).toFloat()
    }

    /** Shortest distance between two angles, 0..180. */
    fun lean(roll: Float, rest: Float): Float {
        val difference = abs(roll - rest) % 360f
        return if (difference > 180f) 360f - difference else difference
    }

    /** A turn starts once the phone leans this far from where the display stands. */
    fun engages(roll: Float, rest: Float, engageDegrees: Float): Boolean {
        val lean = lean(roll, rest)
        if (lean > UPSIDE_DOWN_LEAN) return false
        // From a side the only way is back towards upright; past it is over upside down.
        if (rest != 0f && abs(roll) > SIDE) return false
        return lean >= engageDegrees
    }

    fun releases(roll: Float, rest: Float, engageDegrees: Float): Boolean =
        lean(roll, rest) < engageDegrees - RELEASE_MARGIN

    fun commits(roll: Float, rest: Float): Boolean = lean(roll, rest) >= COMMIT_LEAN

    /** Where a turn started at [roll] is headed: the side the hand leans to, or upright from a side. */
    fun side(roll: Float, rest: Float): Float = when {
        rest != 0f -> 0f
        roll >= 0f -> SIDE
        else -> -SIDE
    }

    /**
     * The angle the picture aims for while the hand moves: [rest] at the engage angle, so nothing
     * jumps when the turn starts, and fully at [towards] a little short of the side.
     */
    fun handAngle(roll: Float, rest: Float, towards: Float, engageDegrees: Float): Float {
        val progress = smoothstep(engageDegrees, SIDE - ARRIVE_SHORT, lean(roll, rest))
        return rest + (towards - rest) * progress
    }

    class Motion(val angle: Float, val speed: Float)

    /**
     * One step of a critically damped spring, in closed form: it lags the hand a little,
     * never overshoots from rest, and swallows sensor jitter. [omega] is the rate per second;
     * 15 settles to a few percent in about a quarter of a second.
     */
    fun springStep(from: Motion, target: Float, seconds: Float, omega: Float): Motion {
        val offset = from.angle - target
        val carried = from.speed + omega * offset
        val decay = exp(-omega * seconds)
        val newOffset = (offset + carried * seconds) * decay
        val newSpeed = (carried - omega * (offset + carried * seconds)) * decay
        return Motion(target + newOffset, newSpeed)
    }

    /** Scale a [boxWidth] x [boxHeight] picture needs, turned by [degrees], to cover the screen. */
    fun coverScale(boxWidth: Float, boxHeight: Float, screenWidth: Float, screenHeight: Float, degrees: Float): Float {
        val radians = Math.toRadians(degrees.toDouble())
        val c = abs(cos(radians)).toFloat()
        val s = abs(sin(radians)).toFloat()
        return maxOf((screenWidth * c + screenHeight * s) / boxWidth, (screenWidth * s + screenHeight * c) / boxHeight)
    }

    /** How much of the landscape picture shows when the picture stands at [angle]. */
    fun landscapeWeight(angle: Float): Float = smoothstep(FADE_FROM, FADE_TO, abs(angle) / SIDE)

    /**
     * The overlay may start to fade away once the window has drawn a frame in the new orientation
     * and the wallpaper under it is ready, or once waiting has gone on too long.
     */
    fun revealReady(frameCommitted: Boolean, wallpaperReady: Boolean, waitedMillis: Long, limitMillis: Long): Boolean =
        (frameCommitted && wallpaperReady) || waitedMillis >= limitMillis

    /** One step of a linear fade up to 1 over [duration] seconds. */
    fun fadeIn(current: Float, seconds: Float, duration: Float): Float =
        if (duration <= 0f) 1f else (current + seconds / duration).coerceAtMost(1f)

    /** Where the display stands, from Surface.ROTATION_* (0, 1, 2, 3). */
    fun restDegrees(surfaceRotation: Int): Float = when (surfaceRotation) {
        1 -> -SIDE
        2 -> 180f
        3 -> SIDE
        else -> 0f
    }
}

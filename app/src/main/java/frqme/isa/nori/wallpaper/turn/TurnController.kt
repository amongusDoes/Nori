package frqme.isa.nori.wallpaper.turn

import android.view.WindowManager
import android.app.Activity
import android.content.pm.ActivityInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** What the overlay draws. [angle] is the picture's angle from upright portrait. */
@Stable
class TurnState {
    var angle by mutableFloatStateOf(0f)

    /** Where the display stands: 0 portrait, -90 or +90 landscape. */
    var restDegrees by mutableFloatStateOf(0f)

    /** Which landscape the display uses (-90 or +90), for when the window is wide. */
    var landscapeRest by mutableFloatStateOf(-90f)

    /** The overlay covers the home screen while the picture is off rest. */
    var visible by mutableStateOf(false)
    var coverAlpha by mutableFloatStateOf(1f)
}

/**
 * Follows the phone's physical tilt and drives a turn.
 *
 * At rest it only listens, slowly. Once the phone leans the engage angle away from where
 * the display stands, the activity's orientation is held (so Android cannot switch halfway),
 * the overlay goes up, and a critically damped spring pulls the picture towards the hand.
 * Past the commit lean the picture finishes into the side, then the display is switched
 * under it and the overlay fades out. A hand that gives up before that calls the turn off.
 *
 * Everything runs on the main thread; the frame clock comes from the composition's scope.
 */
class TurnController(
    private val activity: Activity,
    private val state: TurnState,
    private val scope: CoroutineScope,
) : SensorEventListener {

    private enum class Phase { Rest, Following, Settling, Cancelling, Waiting, Syncing, Revealing }

    private val sensors = activity.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? =
        sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val readsGravity = sensor?.type == Sensor.TYPE_GRAVITY

    var engageDegrees = 50f

    /** True while a turn may start: home idle, both pictures ready, auto-rotate on. */
    var allowed: () -> Boolean = { false }

    /** True when the wallpaper for the display standing at [rest] (0 or +-90) is in memory and will draw at once. */
    var wallpaperReady: (Float) -> Boolean = { true }

    private var phase = Phase.Rest
    private var rest = 0f
    private var towards = 0f
    private var target = 0f
    private var motion = TurnMath.Motion(0f, 0f)
    private var listening = false
    private var fast = false
    private var frames: Job? = null
    private var waitingSince = 0L
    private var syncSince = 0L
    private var frameCommitted = false
    private var revealStart = 0L

    // Without a gravity sensor the accelerometer is smoothed instead.
    private var smoothX = 0f
    private var smoothY = 9.81f

    fun start() {
        if (listening || sensor == null) return
        listening = true
        register(fast = false)
    }

    fun stop() {
        if (!listening) return
        listening = false
        sensors?.unregisterListener(this)
        abort()
    }

    private fun displayRest(): Float = TurnMath.restDegrees(activity.display?.rotation ?: 0)

    /**
     * The window's shape changed. This is what tells a switch has really happened: the window is
     * wide or tall exactly when the display has turned, whereas the display's own callback can
     * arrive after the window has already been laid out.
     */
    fun onWindowShape(landscape: Boolean) {
        if (phase == Phase.Waiting && landscape == (towards != 0f)) {
            rest = towards
            motion = TurnMath.Motion(towards, 0f)
            state.restDegrees = rest
            state.angle = towards
            if (rest != 0f) state.landscapeRest = rest
            startReveal()
        }
    }

    /** The display's rotation changed (from DisplayManager); [degrees] is where it stands now. */
    fun onDisplayChanged(degrees: Float) {
        if (degrees != 0f && degrees != 180f) state.landscapeRest = degrees
        when {
            phase == Phase.Waiting && degrees == towards -> {
                rest = degrees
                motion = TurnMath.Motion(towards, 0f)
                state.restDegrees = rest
                state.angle = towards
                startReveal()
            }
            phase == Phase.Rest || phase == Phase.Syncing || phase == Phase.Revealing -> {
                rest = degrees
                state.restDegrees = degrees
                if (phase == Phase.Rest) state.angle = degrees
            }
            else -> {
                // Android switched the display by itself mid-turn (the hold arrived late). Finish the
                // turn into the side it chose: the picture is already on its way there, and springing
                // back to where it started would be a second spin.
                if (degrees == rest) return
                rest = degrees
                towards = degrees
                target = degrees
                state.restDegrees = degrees
                phase = Phase.Settling
                ensureFrames()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val x: Float
        val y: Float
        if (readsGravity) {
            x = event.values[0]
            y = event.values[1]
        } else {
            smoothX += 0.2f * (event.values[0] - smoothX)
            smoothY += 0.2f * (event.values[1] - smoothY)
            x = smoothX
            y = smoothY
        }
        val roll = TurnMath.roll(x, y)
        if (roll == null) {
            if (phase == Phase.Following || phase == Phase.Settling) cancel()
            return
        }
        when (phase) {
            Phase.Rest -> {
                // At rest the picture stands where the display really stands, so a stale value can
                // never make a finished turn look like the start of another.
                val actual = displayRest()
                if (actual != rest) {
                    rest = actual
                    state.restDegrees = actual
                    state.angle = actual
                    if (actual != 0f && actual != 180f) state.landscapeRest = actual
                }
                if (allowed() && TurnMath.engages(roll, rest, engageDegrees)) begin(roll) else adjustRate(roll)
            }
            Phase.Following -> when {
                !allowed() || TurnMath.releases(roll, rest, engageDegrees) -> cancel()
                TurnMath.commits(roll, rest) -> {
                    phase = Phase.Settling
                    target = towards
                }
                else -> target = TurnMath.handAngle(roll, rest, towards, engageDegrees)
            }
            Phase.Settling -> if (!allowed() || TurnMath.releases(roll, rest, engageDegrees)) cancel()
            else -> Unit
        }
    }

    private fun begin(roll: Float) {
        towards = TurnMath.side(roll, rest)
        motion = TurnMath.Motion(rest, 0f)
        target = TurnMath.handAngle(roll, rest, towards, engageDegrees)
        phase = Phase.Following
        if (rest != 0f && rest != 180f) state.landscapeRest = rest
        state.restDegrees = rest
        state.angle = rest
        // The cover fades in (see tick) instead of cutting the home content away at once.
        state.coverAlpha = 0f
        state.visible = true
        // Held for the whole turn: a switch halfway would stall the picture.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
        if (!fast) register(fast = true)
        ensureFrames()
    }

    private fun cancel() {
        if (phase == Phase.Cancelling) return
        phase = Phase.Cancelling
        target = rest
        ensureFrames()
    }

    private fun commitSwitch() {
        if (towards != 0f) state.landscapeRest = towards
        if (displayRest() == towards) {
            // The display already stands on this side (Android got there first): nothing to wait for.
            rest = towards
            motion = TurnMath.Motion(towards, 0f)
            state.restDegrees = rest
            state.angle = towards
            startReveal()
            return
        }
        phase = Phase.Waiting
        waitingSince = SystemClock.uptimeMillis()
        // The system's own turning animation is switched off well before this point (see
        // SmoothRotation): a window attribute set now reaches the system after the request below.
        // The display turns against the hand: clockwise (+90) shows reverse landscape.
        activity.requestedOrientation = when {
            towards > 0f -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            towards < 0f -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    private fun startReveal() {
        phase = Phase.Syncing
        syncSince = SystemClock.uptimeMillis()
        frameCommitted = false
        // Nothing is revealed until the window has really drawn a frame in this orientation and the
        // wallpaper under the picture is ready; a fixed delay would be a guess at both.
        val decor = activity.window.decorView
        decor.viewTreeObserver.registerFrameCommitCallback { frameCommitted = true }
        decor.invalidate()
        ensureFrames()
    }

    private fun finishReveal() {
        phase = Phase.Rest
        rest = displayRest()
        state.restDegrees = rest
        state.angle = rest
        state.visible = false
        state.coverAlpha = 1f
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    /** Stops everything and puts the screen back as it was. */
    private fun abort() {
        frames?.cancel()
        if (phase != Phase.Rest) {
            phase = Phase.Rest
            state.visible = false
            state.coverAlpha = 1f
            state.angle = rest
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun adjustRate(roll: Float) {
        val lean = TurnMath.lean(roll, rest)
        if (!fast && lean >= engageDegrees * 0.5f) {
            register(fast = true)
        } else if (fast && lean < engageDegrees * 0.35f) {
            register(fast = false)
        }
    }

    private fun register(fast: Boolean) {
        val manager = sensors ?: return
        manager.unregisterListener(this)
        manager.registerListener(
            this,
            sensor,
            if (fast) SensorManager.SENSOR_DELAY_GAME else SensorManager.SENSOR_DELAY_UI,
        )
        this.fast = fast
    }

    private fun ensureFrames() {
        if (frames?.isActive == true) return
        frames = scope.launch {
            var last = withFrameNanos { it }
            while (phase != Phase.Rest) {
                val now = withFrameNanos { it }
                // A late frame must not make the spring jump.
                val seconds = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                tick(seconds)
            }
        }
    }

    private fun tick(seconds: Float) {
        if (phase != Phase.Revealing && state.coverAlpha < 1f) {
            state.coverAlpha = TurnMath.fadeIn(state.coverAlpha, seconds, FADE_IN_SECONDS)
        }
        when (phase) {
            Phase.Following, Phase.Settling, Phase.Cancelling -> {
                val omega = if (phase == Phase.Following) FOLLOW_RATE else FINISH_RATE
                motion = TurnMath.springStep(motion, target, seconds, omega)
                state.angle = motion.angle
                if (phase == Phase.Settling && arrived(towards)) commitSwitch()
                if (phase == Phase.Cancelling && arrived(rest)) startReveal()
            }
            Phase.Waiting -> {
                // Android declined the switch: go back to where the display stands.
                if (SystemClock.uptimeMillis() - waitingSince > WAIT_MS) {
                    target = rest
                    phase = Phase.Cancelling
                }
            }
            Phase.Syncing -> {
                val waited = SystemClock.uptimeMillis() - syncSince
                if (TurnMath.revealReady(frameCommitted, wallpaperReady(rest), waited, SYNC_LIMIT_MS)) {
                    revealStart = SystemClock.uptimeMillis() + SETTLE_MS
                    phase = Phase.Revealing
                }
            }
            Phase.Revealing -> {
                val progress = ((SystemClock.uptimeMillis() - revealStart) / REVEAL_MS.toFloat()).coerceIn(0f, 1f)
                val eased = 1f - (1f - progress) * (1f - progress) * (1f - progress) * (1f - progress)
                state.coverAlpha = 1f - eased
                if (progress >= 1f) finishReveal()
            }
            Phase.Rest -> Unit
        }
    }

    private fun arrived(goal: Float): Boolean = abs(motion.angle - goal) < 0.8f && abs(motion.speed) < 30f

    private companion object {
        const val FOLLOW_RATE = 15f
        const val FINISH_RATE = 18f
        const val WAIT_MS = 1400L
        const val SYNC_LIMIT_MS = 900L
        const val SETTLE_MS = 40L
        const val REVEAL_MS = 280L
        const val FADE_IN_SECONDS = 0.14f
    }
}

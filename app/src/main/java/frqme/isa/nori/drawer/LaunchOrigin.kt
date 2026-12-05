package frqme.isa.nori.drawer

import android.os.SystemClock

/** Where the last touch started, so an opening app can grow out of the icon that was tapped. */
object LaunchOrigin {
    data class Point(val x: Float, val y: Float)

    private var x = 0f
    private var y = 0f
    private var at = 0L

    fun record(x: Float, y: Float) {
        this.x = x
        this.y = y
        at = SystemClock.uptimeMillis()
    }

    /** The last touch, if it was recent enough to be the tap that started a launch. */
    fun recent(): Point? =
        if (at != 0L && SystemClock.uptimeMillis() - at < 5000L) Point(x, y) else null
}

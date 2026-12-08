package frqme.isa.nori.wallpaper.outline

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/** Which pictures have maps for this screen shape right now, so a change can pick the right path at once. */
object OutlineReadiness {
    private val ready = ConcurrentHashMap.newKeySet<String>()

    fun mark(presetId: String, mapWidth: Int, mapHeight: Int) {
        ready.add("$presetId@${mapWidth}x$mapHeight")
    }

    fun isReady(presetId: String, mapWidth: Int, mapHeight: Int): Boolean =
        ready.contains("$presetId@${mapWidth}x$mapHeight")
}

/** What the background preparation is doing, for the small progress pill. */
object OutlineProgress {
    var active by mutableStateOf(false)
    var done by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)

    /** The subject model is not on the phone yet; preparation resumes when it is. */
    var waitingForModel by mutableStateOf(false)
}

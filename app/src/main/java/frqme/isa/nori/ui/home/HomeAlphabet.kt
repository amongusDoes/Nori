package frqme.isa.nori.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import frqme.isa.nori.drawer.AppInfo
import frqme.isa.nori.settings.IconPackStyle
import frqme.isa.nori.ui.widgets.rememberBackdropInk
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** A to Z, then one bucket for every name that does not start with a Latin letter. */
private val StripLetters: List<Char> = ('A'..'Z').toList() + '#'

/** Accents fold onto their base letter, so an app called "Ärzte" sits under A. */
private fun bucketOf(label: String): Char {
    val first = label.trim().firstOrNull { it.isLetterOrDigit() } ?: return '#'
    val base = Normalizer.normalize(first.toString(), Normalizer.Form.NFD)
        .firstOrNull()?.uppercaseChar() ?: return '#'
    return if (base in 'A'..'Z') base else '#'
}

private enum class StripPhase {
    /** Nothing touched. Only the thin letter strip is on screen. */
    Idle,

    /** A finger is sliding along the strip or over the list. */
    Scrubbing,

    /** The finger lifted without choosing: the list stays for a tap. */
    Held,
}

@Stable
private class StripState {
    var phase by mutableStateOf(StripPhase.Idle)
    var letter by mutableStateOf<Char?>(null)
    var selectedRow by mutableStateOf<Int?>(null)
    var scrollPx by mutableStateOf(0f)

    fun reset() {
        phase = StripPhase.Idle
        letter = null
        selectedRow = null
        scrollPx = 0f
    }
}

/** Where the open list sits, in the coordinates of the strip's parent. */
private class ListGeometry(
    val count: Int,
    val rowPx: Float,
    val topPx: Float,
    val shownPx: Float,
    val leftPx: Float,
    val widthPx: Float,
) {
    val maxScrollPx: Float get() = (count * rowPx - shownPx).coerceAtLeast(0f)

    fun rowAt(x: Float, y: Float, scrollPx: Float): Int? {
        if (x < leftPx || x > leftPx + widthPx || y < topPx || y > topPx + shownPx) return null
        val row = floor((y - topPx + scrollPx) / rowPx).toInt()
        return row.takeIf { it in 0 until count }
    }
}

/** Rows shrink first when a letter has many apps; past the minimum the list scrolls. */
private fun listGeometry(
    count: Int,
    roomPx: Float,
    leftPx: Float,
    widthPx: Float,
    rowPx: Float,
    minRowPx: Float,
): ListGeometry {
    if (count == 0) return ListGeometry(0, rowPx, 0f, 0f, leftPx, widthPx)
    val row = (roomPx / count).coerceIn(minRowPx, rowPx)
    val shown = minOf(row * count, roomPx)
    return ListGeometry(count, row, (roomPx - shown) / 2f, shown, leftPx, widthPx)
}

/** Everything the gesture needs from layout, refreshed on every composition. */
private class StripEnv(
    val letters: List<Char>,
    val groups: Map<Char, List<AppInfo>>,
    val zoneLeftPx: Float,
    val stripTopPx: Float,
    val stripHeightPx: Float,
    val gapPx: Float,
    val geometryFor: (Char) -> ListGeometry,
)

/** Moves the selection to [point]; true when the open letter changed. */
private fun StripState.follow(env: StripEnv, point: Offset): Boolean {
    // Left of the strip the finger is choosing an app, and the letter holds.
    val inList = point.x < env.zoneLeftPx - env.gapPx / 2f
    val current = letter
    val target = if (inList && current != null) {
        current
    } else {
        val index = ((point.y - env.stripTopPx) / env.stripHeightPx * env.letters.size)
            .toInt()
            .coerceIn(0, env.letters.lastIndex)
        env.letters[index]
    }
    val changed = target != current
    if (changed) {
        letter = target
        scrollPx = 0f
    }
    selectedRow = if (inList) env.geometryFor(target).rowAt(point.x, point.y, scrollPx) else null
    phase = StripPhase.Scrubbing
    return changed
}

/**
 * Letter search that lives on the home screen.
 *
 * A thin strip of the letters that have apps sits on the right edge. Slide a
 * finger along it and the letter under the finger opens a list of its apps,
 * centred beside the strip. Slide into the list to choose an app and lift to
 * launch it. Lifting while still on the strip keeps the list open for a tap.
 * While it is open the list owns the screen; Back or a tap outside closes it.
 */
@Composable
fun HomeAlphabetSearch(
    apps: List<AppInfo>,
    iconPack: IconPackStyle,
    packPackage: String?,
    accent: Color,
    onLaunch: (AppInfo) -> Unit,
    onActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val state = remember { StripState() }
    val launch by rememberUpdatedState(onLaunch)
    val groups = remember(apps) { apps.sortedBy { it.label.lowercase() }.groupBy { bucketOf(it.label) } }
    val letters = remember(groups) { StripLetters.filter { !groups[it].isNullOrEmpty() } }
    val active = state.phase != StripPhase.Idle

    LaunchedEffect(active) { onActiveChange(active) }
    DisposableEffect(Unit) { onDispose { onActiveChange(false) } }
    // An app coming or going shifts the rows under the finger, so start over.
    LaunchedEffect(apps) { state.reset() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) state.reset()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = active) { state.reset() }

    val scrimAlpha by animateFloatAsState(
        targetValue = if (active) 0.58f else 0f,
        animationSpec = tween(170),
        label = "alphabet-scrim",
    )
    val ink = rememberBackdropInk()

    Box(modifier.fillMaxSize().clearAndSetSemantics { }) {
        if (scrimAlpha > 0.01f) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
        }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .windowInsetsPadding(WindowInsets.systemGestures),
        ) {
            if (letters.isEmpty()) return@BoxWithConstraints

            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }
            val zoneWidth = 40.dp
            val zoneWidthPx = with(density) { zoneWidth.toPx() }
            val gapPx = with(density) { 12.dp.toPx() }
            val edgePx = with(density) { 16.dp.toPx() }
            val rowPx = with(density) { 48.dp.toPx() }
            val minRowPx = with(density) { 30.dp.toPx() }
            // Sized as the whole alphabet would be: fewer letters make a shorter strip, not taller letters.
            val slot = minOf(20.dp, maxHeight * 0.6f / StripLetters.size)
            val stripHeight = slot * letters.size
            val stripTop = (maxHeight - stripHeight) / 2
            val stripTopPx = with(density) { stripTop.toPx() }
            val stripHeightPx = with(density) { stripHeight.toPx() }
            val zoneLeftPx = widthPx - zoneWidthPx
            val listWidthPx = (zoneLeftPx - gapPx - edgePx).coerceAtLeast(0f)

            val env by rememberUpdatedState(
                StripEnv(
                    letters = letters,
                    groups = groups,
                    zoneLeftPx = zoneLeftPx,
                    stripTopPx = stripTopPx,
                    stripHeightPx = stripHeightPx,
                    gapPx = gapPx,
                    geometryFor = { letter ->
                        listGeometry(groups[letter].orEmpty().size, heightPx, edgePx, listWidthPx, rowPx, minRowPx)
                    },
                ),
            )

            // A held list owns the whole screen: a tap on an app launches it, a drag scrolls
            // a list taller than the screen, a tap anywhere else closes it.
            if (state.phase == StripPhase.Held) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                var last = down.position
                                var strayed = false
                                while (true) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                    if (change == null) {
                                        state.reset()
                                        break
                                    }
                                    change.consume()
                                    if (!change.pressed) {
                                        if (!strayed) {
                                            val e = env
                                            val open = state.letter
                                            val row = open?.let { e.geometryFor(it).rowAt(change.position.x, change.position.y, state.scrollPx) }
                                            val picked = row?.let { e.groups[open]?.getOrNull(it) }
                                            state.reset()
                                            if (picked != null) launch(picked)
                                        }
                                        break
                                    }
                                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                        strayed = true
                                    }
                                    if (strayed) {
                                        val open = state.letter
                                        if (open != null) {
                                            val max = env.geometryFor(open).maxScrollPx
                                            state.scrollPx = (state.scrollPx + last.y - change.position.y).coerceIn(0f, max)
                                        }
                                    }
                                    last = change.position
                                }
                            }
                        },
                )
            }

            // The open letter's apps, beside the strip.
            val openLetter = state.letter
            if (active && openLetter != null) {
                val g = env.geometryFor(openLetter)
                val rowDp = with(density) { g.rowPx.toDp() }
                Box(
                    Modifier
                        .offset { IntOffset(g.leftPx.roundToInt(), g.topPx.roundToInt()) }
                        .size(with(density) { g.widthPx.toDp() }, with(density) { g.shownPx.toDp() })
                        .clipToBounds(),
                ) {
                    Column(
                        Modifier
                            .wrapContentHeight(Alignment.Top, unbounded = true)
                            .offset { IntOffset(0, -state.scrollPx.roundToInt()) },
                    ) {
                        groups[openLetter].orEmpty().forEachIndexed { index, app ->
                            val selected = index == state.selectedRow
                            Row(
                                Modifier
                                    .height(rowDp)
                                    .padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val icon = minOf(40.dp, rowDp - 8.dp)
                                androidx.compose.foundation.Image(
                                    bitmap = app.displayIcon(iconPack, packPackage),
                                    contentDescription = null,
                                    modifier = Modifier.size(icon),
                                )
                                Text(
                                    text = app.label,
                                    color = if (selected) accent else Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // The strip itself, and the only part that takes touches while nothing is open.
            val sliding = if (state.phase == StripPhase.Scrubbing) state.letter else null
            val activeIndex = sliding?.let { letters.indexOf(it) }
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(y = stripTop)
                    .width(zoneWidth)
                    .height(stripHeight)
                    .then(ink.measure)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            fun toParent(local: Offset) = Offset(env.zoneLeftPx + local.x, env.stripTopPx + local.y)
                            // With a list already open, the letter follows the finger at once.
                            var scrubbing = state.phase == StripPhase.Held
                            if (scrubbing) {
                                down.consume()
                                if (state.follow(env, toParent(down.position))) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    state.reset()
                                    return@awaitEachGesture
                                }
                                if (!change.pressed) break
                                if (!scrubbing && abs(change.position.y - down.position.y) > viewConfiguration.touchSlop) {
                                    scrubbing = true
                                }
                                if (scrubbing) {
                                    change.consume()
                                    if (state.follow(env, toParent(change.position))) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }
                            }
                            if (scrubbing) {
                                val open = state.letter
                                val picked = open?.let { l -> state.selectedRow?.let { env.groups[l]?.getOrNull(it) } }
                                if (picked != null) {
                                    state.reset()
                                    launch(picked)
                                } else {
                                    state.selectedRow = null
                                    state.phase = StripPhase.Held
                                }
                            } else if (state.phase == StripPhase.Held) {
                                // A tap on the strip while the list is open closes it.
                                state.reset()
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                letters.forEachIndexed { index, letter ->
                    val distance = activeIndex?.let { abs(it - index) }
                    StripLetter(
                        letter = letter,
                        distance = distance,
                        touched = sliding != null,
                        restInk = ink.color,
                        accent = accent,
                        slot = slot,
                    )
                }
            }
        }
    }
}

/** One letter. Near the finger the letters swell and lean away from the edge, like a wave. */
@Composable
private fun StripLetter(
    letter: Char,
    distance: Int?,
    touched: Boolean,
    restInk: Color,
    accent: Color,
    slot: androidx.compose.ui.unit.Dp,
) {
    val targetSize = when (distance) {
        0 -> 24f
        1 -> 18f
        2 -> 14f
        else -> 11f
    }
    val targetLean = when (distance) {
        0 -> 26f
        1 -> 16f
        2 -> 8f
        else -> 0f
    }
    val springSpec = spring<Float>(dampingRatio = 0.72f, stiffness = 700f)
    val size by animateFloatAsState(targetSize, springSpec, label = "letter-size")
    val lean by animateFloatAsState(targetLean, springSpec, label = "letter-lean")
    val color = when {
        distance == 0 -> accent
        touched && distance != null && distance <= 2 -> Color.White
        touched -> Color.White.copy(alpha = 0.5f)
        else -> restInk.copy(alpha = 0.62f)
    }
    Box(Modifier.height(slot), contentAlignment = Alignment.Center) {
        Text(
            text = letter.toString(),
            color = color,
            fontSize = size.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            // The swollen letter is taller than its slot and must not be cut.
            modifier = Modifier
                .wrapContentHeight(unbounded = true)
                .offset(x = -lean.dp),
        )
    }
}

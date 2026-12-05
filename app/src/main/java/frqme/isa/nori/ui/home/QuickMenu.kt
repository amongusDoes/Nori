package frqme.isa.nori.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import frqme.isa.nori.R
import frqme.isa.nori.drawer.AppInfo
import frqme.isa.nori.settings.IconPackStyle
import frqme.isa.nori.ui.motion.hinaSpring
import kotlin.math.floor
import kotlin.math.roundToInt

private val QuickLetters = listOf("#") + ('A'..'Z').map { it.toString() }

private fun quickKey(label: String): String {
    val first = label.trim().firstOrNull() ?: return "#"
    if (first.isDigit()) return "#"
    val upper = first.uppercaseChar()
    return if (upper in 'A'..'Z') upper.toString() else "#"
}

/**
 * Home-screen quick menu: a dimmed layer with Settings, Wallpaper, Edit and
 * Search, and a letter rail on the right edge. Touch the rail and slide to
 * pick a letter, slide left into the list of apps under it, lift to launch.
 *
 * Opened by a long press or by the corner button, depending on the setting.
 */
@Composable
fun QuickMenuOverlay(
    open: Boolean,
    showButton: Boolean,
    apps: List<AppInfo>,
    iconPack: IconPackStyle,
    packPackage: String?,
    accent: Color,
    onOpenChange: (Boolean) -> Unit,
    onLaunch: (AppInfo) -> Unit,
    onSettings: () -> Unit,
    onWallpaper: () -> Unit,
    onEdit: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = open) { onOpenChange(false) }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f))
                    .pointerInput(Unit) { detectTapGestures { onOpenChange(false) } },
            )
        }

        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(120)),
        ) {
            QuickLetterRail(
                apps = apps,
                iconPack = iconPack,
                packPackage = packPackage,
                accent = accent,
                onLaunch = { app ->
                    onOpenChange(false)
                    onLaunch(app)
                },
            )
        }

        val actions: List<Triple<Int, ImageVector, () -> Unit>> = listOf(
            Triple(R.string.quick_menu_settings, Icons.Rounded.Settings, onSettings),
            Triple(R.string.quick_menu_wallpaper, Icons.Rounded.Image, onWallpaper),
            Triple(R.string.quick_menu_edit, Icons.Rounded.Edit, onEdit),
            Triple(R.string.quick_menu_search, Icons.Rounded.Search, onSearch),
        )
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 22.dp, bottom = if (showButton) 92.dp else 36.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            actions.forEachIndexed { index, (labelRes, icon, onClick) ->
                AnimatedVisibility(
                    visible = open,
                    enter = fadeIn(tween(200, delayMillis = index * 35)) +
                        slideInVertically(tween(260, delayMillis = index * 35, easing = EaseOutQuart)) { it / 2 },
                    exit = fadeOut(tween(100)),
                ) {
                    QuickActionRow(
                        label = stringResource(labelRes),
                        icon = icon,
                        onClick = onClick,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showButton,
            enter = fadeIn(tween(200)) + scaleIn(tween(240, easing = EaseOutQuart), initialScale = 0.8f),
            exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.8f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 28.dp),
        ) {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.92f else 1f,
                animationSpec = hinaSpring(),
                label = "quick-button-press",
            )
            val onAccent = if (accent.luminance() > 0.5f) Color(0xFF0B0F14) else Color.White
            Box(
                Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(RoundedCornerShape(18.dp))
                    .background(accent.copy(alpha = 0.92f))
                    .clickable(interactionSource = interaction, indication = null) { onOpenChange(!open) },
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(targetState = open, animationSpec = tween(160), label = "quick-button-icon") { isOpen ->
                    Icon(
                        imageVector = if (isOpen) Icons.Rounded.Close else Icons.Rounded.Settings,
                        contentDescription = null,
                        tint = onAccent,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * The letter rail and the panel of apps beside it. Letters with no apps are
 * left out. Lifting on the rail keeps the panel open so an app can be tapped.
 */
@Composable
private fun QuickLetterRail(
    apps: List<AppInfo>,
    iconPack: IconPackStyle,
    packPackage: String?,
    accent: Color,
    onLaunch: (AppInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val letters = remember(apps) { QuickLetters.filter { l -> apps.any { quickKey(it.label) == l } } }
    if (letters.isEmpty()) return

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val screenHeightPx = LocalWindowInfo.current.containerSize.height.toFloat()
    val slotDp = 18.dp
    val rowDp = 44.dp
    val panelWidthDp = 220.dp
    val slotPx = with(density) { slotDp.toPx() }
    val rowPx = with(density) { rowDp.toPx() }
    val padPx = with(density) { 8.dp.toPx() }
    val panelWidthPx = with(density) { panelWidthDp.toPx() }
    val gapPx = with(density) { 10.dp.toPx() }
    val enterPanelPx = with(density) { 12.dp.toPx() }
    val marginPx = with(density) { 24.dp.toPx() }

    var railTopPx by remember { mutableStateOf(0f) }
    var railLeftPx by remember { mutableStateOf(0f) }
    var activeIndex by remember { mutableStateOf<Int?>(null) }
    var panelApps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var selectedRow by remember { mutableStateOf<Int?>(null) }
    var inPanel by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }

    fun rowsFor(count: Int): Int =
        minOf(count, ((screenHeightPx - 2 * marginPx - 2 * padPx) / rowPx).toInt().coerceAtLeast(1))

    // Top of the panel relative to the top of the rail, kept on screen.
    fun panelTop(letterIndex: Int, rows: Int): Float {
        val panelHeight = rows * rowPx + 2 * padPx
        val center = (letterIndex + 0.5f) * slotPx
        val minTop = marginPx - railTopPx
        val maxTop = screenHeightPx - marginPx - panelHeight - railTopPx
        return (center - panelHeight / 2f).coerceIn(minTop, maxOf(minTop, maxTop))
    }

    fun clear() {
        activeIndex = null
        panelApps = emptyList()
        selectedRow = null
        inPanel = false
        held = false
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.End))
                .padding(end = 4.dp)
                .width(44.dp)
                .height(slotDp * letters.size)
                .onGloballyPositioned {
                    val p = it.positionInRoot()
                    railTopPx = p.y
                    railLeftPx = p.x
                }
                .pointerInput(letters, apps) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            held = false
                            fun update(position: Offset) {
                                val h = size.height.toFloat()
                                if (h <= 0f) return
                                // Left of the rail the finger is choosing an app, and the letter holds.
                                val wantsPanel = position.x < -enterPanelPx && panelApps.isNotEmpty()
                                inPanel = wantsPanel
                                if (wantsPanel) {
                                    val letterIndex = activeIndex ?: return
                                    val rows = rowsFor(panelApps.size)
                                    val top = panelTop(letterIndex, rows)
                                    val insideX = position.x in -(panelWidthPx + gapPx)..-gapPx
                                    val row = floor((position.y - top - padPx) / rowPx).toInt()
                                    val next = if (insideX && row in 0 until rows) row else null
                                    if (next != selectedRow) {
                                        selectedRow = next
                                        if (next != null) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    return
                                }
                                selectedRow = null
                                val index = (position.y.coerceIn(0f, h) / h * letters.size)
                                    .toInt()
                                    .coerceIn(0, letters.lastIndex)
                                if (index != activeIndex) {
                                    activeIndex = index
                                    panelApps = apps.filter { quickKey(it.label) == letters[index] }
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                            update(down.position)
                            down.consume()
                            while (true) {
                                val change = awaitPointerEvent()
                                    .changes.firstOrNull { it.id == down.id }
                                    ?: break
                                if (!change.pressed) break
                                update(change.position)
                                change.consume()
                            }
                            val picked = if (inPanel) selectedRow?.let { panelApps.getOrNull(it) } else null
                            when {
                                picked != null -> {
                                    clear()
                                    onLaunch(picked)
                                }
                                // Lifted on the rail: leave the list open so an app can be tapped.
                                !inPanel && panelApps.isNotEmpty() -> {
                                    selectedRow = null
                                    held = true
                                }
                                else -> clear()
                            }
                        }
                    }
                },
        ) {
            Column(Modifier.fillMaxSize()) {
                letters.forEachIndexed { index, letter ->
                    val active = index == activeIndex
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = letter,
                            color = if (active) accent else Color.White.copy(alpha = 0.72f),
                            fontSize = if (active) 15.sp else 10.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.offset(x = if (active) (-6).dp else 0.dp),
                        )
                    }
                }
            }
        }

        val index = activeIndex
        if (index != null && panelApps.isNotEmpty()) {
            val rows = rowsFor(panelApps.size)
            val top = panelTop(index, rows)
            val panelHeightDp = with(density) { (rows * rowPx + 2 * padPx).toDp() }
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier
                    .offset {
                        IntOffset(
                            (railLeftPx - gapPx - panelWidthPx).roundToInt(),
                            (railTopPx + top).roundToInt(),
                        )
                    }
                    .width(panelWidthDp)
                    .height(panelHeightDp)
                    .clip(shape)
                    .background(Color(0xFF0E1218).copy(alpha = 0.88f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.10f), shape)
                    .padding(vertical = 8.dp),
            ) {
                panelApps.take(rows).forEachIndexed { row, app ->
                    val selected = row == selectedRow
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(rowDp)
                            .padding(horizontal = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .then(
                                if (selected) Modifier.background(accent.copy(alpha = 0.26f)) else Modifier,
                            )
                            .then(if (held) Modifier.clickable { onLaunch(app) } else Modifier)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.foundation.Image(
                            bitmap = app.displayIcon(iconPack, packPackage),
                            contentDescription = null,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp)),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = app.label,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.86f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

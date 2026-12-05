package frqme.isa.nori.ui.widgets

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import frqme.isa.nori.wallpaper.WallpaperBackdrop
import frqme.isa.nori.wallpaper.WallpaperLuminance

private val InkDark = Color(0xFF0B0F14)
private val InkLight = Color(0xFFF8FAFC)

/** Readable text color for whatever wallpaper sits behind one on-screen element. */
@Immutable
class BackdropInk(val dark: Boolean, val measure: Modifier) {
    val color: Color get() = if (dark) InkDark else InkLight
}

/** Ink provided by the nearest [BackdropInkScope]. Defaults to light text. */
val LocalBackdropInk = compositionLocalOf { InkLight }

/**
 * Samples the wallpaper behind the element that carries [BackdropInk.measure]
 * and decides between dark and light ink. [fallbackDark] is used until the
 * sample is ready, or when the wallpaper cannot be measured.
 */
@Composable
fun rememberBackdropInk(fallbackDark: Boolean = false): BackdropInk {
    val context = LocalContext.current
    val windowSize = LocalWindowInfo.current.containerSize
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val preset = WallpaperBackdrop.preset
    val fit = WallpaperBackdrop.fit
    var luma by remember { mutableStateOf<Float?>(null) }
    val boundsKey = bounds?.let {
        listOf((it.left / 24f).toInt(), (it.top / 24f).toInt(), (it.right / 24f).toInt(), (it.bottom / 24f).toInt())
    }
    LaunchedEffect(preset, fit, boundsKey, windowSize) {
        val b = bounds
        luma = if (b != null && preset != null) {
            WallpaperLuminance.average(context, preset, fit, windowSize, b)
        } else {
            null
        }
    }
    val dark = if (WallpaperBackdrop.useSystem) {
        WallpaperBackdrop.systemDarkText ?: fallbackDark
    } else {
        luma?.let { it > 0.55f } ?: fallbackDark
    }
    val measure = remember { Modifier.onGloballyPositioned { bounds = it.boundsInRoot() } }
    return remember(dark, measure) { BackdropInk(dark, measure) }
}

/** A Box that measures its own backdrop and offers [LocalBackdropInk] to its content. */
@Composable
fun BackdropInkScope(
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val ink = rememberBackdropInk()
    CompositionLocalProvider(LocalBackdropInk provides ink.color) {
        Box(modifier.then(ink.measure), contentAlignment = contentAlignment, content = content)
    }
}

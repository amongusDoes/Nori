package frqme.isa.nori.ui.widgets

import kotlin.math.sin
import kotlin.math.cos
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.key
import androidx.compose.foundation.Canvas
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.AnimatedContent
import frqme.isa.nori.wallpaper.WallpaperLuminance
import frqme.isa.nori.wallpaper.WallpaperBackdrop
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.animateColorAsState
import android.appwidget.AppWidgetHost
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.hct.Hct
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import frqme.isa.nori.R
import frqme.isa.nori.audio.VisualizerState
import frqme.isa.nori.drawer.AppInfo
import frqme.isa.nori.drawer.launchApp
import frqme.isa.nori.settings.IconPackStyle
import java.time.LocalDate
import java.time.LocalTime

/** Dispatches to the actual content of each widget type. */
@Composable
internal fun WidgetContent(
    item: WidgetItem,
    size: DpSize,
    palette: List<Int>,
    hazeState: HazeState,
    host: AppWidgetHost,
    apps: List<AppInfo>,
    dockPackages: List<String>,
    iconPack: IconPackStyle,
    iconRadius: Float,
    packPackage: String?,
    selected: Boolean,
    accent: Color,
    visualizer: VisualizerState,
    onOpenSearch: () -> Unit,
) {
    when (item.type) {
        WidgetType.CLOCK -> ClockWidget(item, size, palette, hazeState, selected)
        WidgetType.MEDIA -> MediaWidget(item, hazeState, selected)
        WidgetType.VISUALIZER -> VisualizerWidget(
            item = item,
            accent = accent,
            state = visualizer,
            hazeState = hazeState,
            selected = selected,
        )
        WidgetType.SHORTCUTS -> ShortcutsWidget(
            item = item,
            hazeState = hazeState,
            apps = apps,
            dockPackages = dockPackages,
            iconPack = iconPack,
            iconRadius = iconRadius,
            packPackage = packPackage,
            selected = selected,
        )
        WidgetType.SEARCH -> SearchWidget(
            item = item,
            hazeState = hazeState,
            accent = accent,
            iconRadius = iconRadius,
            selected = selected,
            onOpenAppSearch = onOpenSearch,
        )
        WidgetType.EXTERNAL -> ExternalAppWidget(
            item = item,
            size = size,
            host = host,
        )
    }
}

/** Shared frosted container. Paper clocks deliberately skip this frame. */
@Composable
private fun GlassWidgetFrame(
    shape: WidgetShape,
    cornerRadius: Float,
    hazeState: HazeState,
    selected: Boolean,
    blur: Float = 18f,
    tintAlpha: Float = 0.13f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val form = when (shape) {
        WidgetShape.SOFT -> RoundedCornerShape(cornerRadius.dp)
        WidgetShape.SQUARE -> RoundedCornerShape((cornerRadius * 0.25f).dp.coerceAtMost(6.dp))
        WidgetShape.PILL -> RoundedCornerShape(50)
    }
    Box(
        modifier
            .shadow(
                elevation = 14.dp,
                shape = form,
                ambientColor = Color.Black.copy(alpha = 0.32f),
                spotColor = Color.Black.copy(alpha = 0.18f),
            )
            .clip(form)
            .border(
                width = 0.75.dp,
                color = Color.White.copy(alpha = if (selected) 0.58f else 0.22f),
                shape = form,
            ),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(form)
                .hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = Color.Transparent,
                        tint = HazeTint(
                            Color.White.copy(
                                alpha = (tintAlpha + if (selected) 0.05f else 0f).coerceIn(0f, 0.5f),
                            ),
                        ),
                        blurRadius = blur.dp,
                        noiseFactor = 0f,
                    ),
                ),
        )
        BackdropInkScope(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
private fun rememberClockText(): Triple<String, String, String> {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            now = LocalTime.now()
        }
    }
    val today = LocalDate.now()
    val time = "%02d:%02d".format(now.hour, now.minute)
    val seconds = "%02d".format(now.second)
    val date = "${today.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}, " +
        "${today.monthValue}/${today.dayOfMonth}"
    return Triple(time, seconds, date)
}

@Composable
private fun ClockWidget(
    item: WidgetItem,
    size: DpSize,
    palette: List<Int>,
    hazeState: HazeState,
    selected: Boolean,
) {
    val (clock, seconds, date) = rememberClockText()
    val timeText = buildString {
        if (item.showTime) append(clock)
        if (item.showSeconds) {
            if (isNotEmpty()) append(':')
            append(seconds)
        }
    }
    val dateText = if (item.showDate) date else ""

    // clockScale touches only the type; the frame keeps the size the user
    // chose by dragging the corner handle.
    val baseTimeSize = (
        (minOf(size.width.value, size.height.value) * 0.34f).coerceIn(18f, 64f) * item.clockScale
        )
    val timeSize = if (item.showSeconds) baseTimeSize * 0.78f else baseTimeSize
    val dateSize = (
        (size.width.value * 0.055f).coerceIn(8f, 14f) * item.clockScale
        ).sp

    // Pick the ink from the wallpaper that is actually behind the clock, not
    // from the palette's accent colors (a white wallpaper with purple art
    // would otherwise get white text).
    val context = LocalContext.current
    val windowSize = LocalWindowInfo.current.containerSize
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val backdropPreset = WallpaperBackdrop.preset
    val backdropFit = WallpaperBackdrop.fit
    var backdropLuma by remember { mutableStateOf<Float?>(null) }
    val boundsKey = bounds?.let {
        listOf((it.left / 24f).toInt(), (it.top / 24f).toInt(), (it.right / 24f).toInt(), (it.bottom / 24f).toInt())
    }
    LaunchedEffect(backdropPreset, backdropFit, boundsKey, windowSize) {
        val b = bounds
        backdropLuma = if (b != null && backdropPreset != null) {
            WallpaperLuminance.average(context, backdropPreset, backdropFit, windowSize, b)
        } else {
            null
        }
    }
    val averageTone = remember(palette) {
        if (palette.isEmpty()) 50.0 else palette.map { Hct.fromInt(it).tone }.average()
    }
    val autoDark = if (WallpaperBackdrop.useSystem) {
        WallpaperBackdrop.systemDarkText ?: (averageTone > 55.0)
    } else {
        backdropLuma?.let { it > 0.55f } ?: (averageTone > 55.0)
    }
    val darkInk = when (item.clockColor) {
        ClockColor.AUTO -> autoDark
        ClockColor.LIGHT -> false
        ClockColor.DARK -> true
    }
    val ink by animateColorAsState(
        targetValue = if (darkInk) Color(0xFF0B0F14) else Color(0xFFF8FAFC),
        label = "clock-ink",
    )
    val paperColor = ink
    val shadow = TextStyle(
        shadow = Shadow(
            color = if (darkInk) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.35f),
            blurRadius = 12f,
        ),
    )

    val fontVersion = ClockFonts.version
    val customFamily = remember(fontVersion) { ClockFonts.familyOrNull(context) }
    val useCustomFont = item.clockFont == ClockFont.CUSTOM && customFamily != null
    val clockFamily: FontFamily = if (useCustomFont) customFamily!! else FontFamily.SansSerif

    val face: @Composable () -> Unit = {
        when (item.clockTheme) {
            ClockTheme.PAPER -> ClockFace(
                item = item,
                time = timeText,
                date = dateText,
                color = paperColor,
                secondary = paperColor.copy(alpha = 0.75f),
                weight = FontWeight.Light,
                timeSize = timeSize.sp,
                dateSize = dateSize,
                shadow = shadow,
                hazeState = hazeState,
                fontFamily = clockFamily,
                spaced = useCustomFont,
                clockStyle = item.clockStyle,
            )

            ClockTheme.MATERIAL -> ClockFace(
                item = item,
                time = timeText,
                date = dateText,
                color = MaterialTheme.colorScheme.onSurface,
                secondary = MaterialTheme.colorScheme.onSurfaceVariant,
                weight = FontWeight.Medium,
                timeSize = timeSize.sp,
                dateSize = dateSize,
                shadow = shadow,
                hazeState = hazeState,
                fontFamily = clockFamily,
                spaced = useCustomFont,
                clockStyle = item.clockStyle,
            )

            ClockTheme.GLASS -> ClockFace(
                item = item,
                time = timeText,
                date = dateText,
                color = ink,
                secondary = ink.copy(alpha = 0.75f),
                weight = FontWeight.Light,
                timeSize = timeSize.sp,
                dateSize = dateSize,
                shadow = shadow,
                hazeState = hazeState,
                fontFamily = clockFamily,
                spaced = useCustomFont,
                clockStyle = item.clockStyle,
            )
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { bounds = it.boundsInRoot() }) {
    when (item.clockTheme) {
        ClockTheme.PAPER -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { face() }

        ClockTheme.MATERIAL -> {
            val form = when (item.shape) {
                WidgetShape.SOFT -> RoundedCornerShape(item.cornerRadius.dp)
                WidgetShape.SQUARE -> RoundedCornerShape((item.cornerRadius * 0.25f).dp.coerceAtMost(6.dp))
                WidgetShape.PILL -> RoundedCornerShape(50)
            }
            Card(
                modifier = Modifier.fillMaxSize(),
                shape = form,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { face() }
            }
        }

        ClockTheme.GLASS -> GlassWidgetFrame(
            shape = item.shape,
            cornerRadius = item.cornerRadius,
            hazeState = hazeState,
            selected = selected,
            tintAlpha = 0.15f,
        ) { face() }
    }
    }
}

/** Frosts the numbers themselves, not the widget frame. */
@Composable
private fun ClockFace(
    item: WidgetItem,
    time: String,
    date: String,
    color: Color,
    secondary: Color,
    weight: FontWeight,
    timeSize: TextUnit,
    dateSize: TextUnit,
    shadow: TextStyle,
    hazeState: HazeState,
    fontFamily: FontFamily,
    spaced: Boolean,
    clockStyle: ClockStyle,
) {
    val timeSpacing = if (spaced) (3f * item.clockScale).sp else (-1.5f * item.clockScale).sp
    val numbers: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (time.isNotEmpty()) {
                val parts = time.split(":")
                val hh = parts.getOrNull(0).orEmpty()
                val mm = parts.getOrNull(1).orEmpty()
                when (clockStyle) {
                    ClockStyle.CLASSIC ->
                        RollingText(time, color, shadow, fontFamily, weight, timeSize, timeSpacing)
                    ClockStyle.STACKED -> {
                        RollingText(hh, color, shadow, fontFamily, FontWeight.Bold, timeSize * 1.2f, timeSpacing, timeSize)
                        RollingText(mm, color, shadow, fontFamily, FontWeight.ExtraLight, timeSize * 1.2f, timeSpacing, timeSize)
                    }
                    ClockStyle.SPLIT -> Row(verticalAlignment = Alignment.CenterVertically) {
                        RollingText(hh, color, shadow, fontFamily, FontWeight.Bold, timeSize, timeSpacing)
                        RollingText(mm, color, shadow, fontFamily, FontWeight.ExtraLight, timeSize, timeSpacing)
                    }
                    ClockStyle.OUTLINE -> Text(
                        text = time,
                        color = color,
                        style = TextStyle(drawStyle = Stroke(width = 3f)),
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = timeSize,
                        letterSpacing = timeSpacing,
                    )
                    ClockStyle.ANALOG -> AnalogClock(color, secondary, (timeSize.value * 1.7f).dp)
                }
            }
            if (date.isNotEmpty()) {
                if (time.isNotEmpty()) Spacer(Modifier.height(2.dp))
                Text(
                    text = date,
                    color = secondary,
                    style = shadow,
                    fontFamily = fontFamily,
                    fontSize = dateSize,
                    letterSpacing = if (spaced) 2.sp else TextUnit.Unspecified,
                )
            }
        }
    }

    if (item.clockGlass) {
        Box(
            Modifier
                .clip(RoundedCornerShape(16.dp))
                .hazeEffect(
                    state = hazeState,
                    style = HazeStyle(
                        backgroundColor = Color.Transparent,
                        tint = HazeTint(Color.White.copy(alpha = 0.18f)),
                        blurRadius = item.clockBlur.dp,
                        noiseFactor = 0f,
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { numbers() }
    } else {
        Box(contentAlignment = Alignment.Center) { numbers() }
    }
}

@Composable
private fun MediaWidget(
    item: WidgetItem,
    hazeState: HazeState,
    selected: Boolean,
) {
    val context = LocalContext.current
    val now by rememberNowPlaying()
    val artwork = now.artwork
    val transition = rememberInfiniteTransition(label = "media-bars")
    val bars = List(4) { index ->
        transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(520 + index * 130, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar-$index",
        )
    }

    GlassWidgetFrame(
        shape = item.shape,
        cornerRadius = item.cornerRadius,
        hazeState = hazeState,
        selected = selected,
        tintAlpha = 0.16f,
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp)) {
            Row(Modifier.weight(1f)) {
                if (item.showArtwork) {
                    Box(
                        Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(0.75.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(12.dp)),
                    ) {
                        if (artwork != null) {
                            Image(
                                bitmap = artwork,
                                contentDescription = stringResource(R.string.widget_album_art),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF6366F1), Color(0xFF0EA5E9), Color(0xFF1E293B)),
                                    ),
                                ),
                            )
                            if (now.playing) {
                                Row(
                                    Modifier.align(Alignment.BottomCenter).padding(bottom = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    bars.forEach { bar ->
                                        Box(
                                            Modifier
                                                .width(3.dp)
                                                .height((bar.value * 20f).dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.9f)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                }
                if (item.showMediaInfo) {
                    Column(Modifier.align(Alignment.CenterVertically)) {
                        Text(
                            text = now.title.ifBlank { stringResource(R.string.now_playing_nothing) },
                            color = LocalBackdropInk.current,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = now.artist.ifBlank { stringResource(R.string.now_playing_start_music) },
                            color = LocalBackdropInk.current.copy(alpha = 0.6f),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!now.hasAccess) {
                            Text(
                                text = stringResource(R.string.widget_content_enable_live_info),
                                color = Color(0xFFA7F3D0),
                                fontSize = 9.sp,
                                modifier = Modifier.clickable { openNotificationAccess(context) },
                            )
                        }
                    }
                }
            }
            if (item.showMediaControls) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MediaButton(R.drawable.ic_widget_prev, stringResource(R.string.media_prev)) {
                        mediaControl(context, now.controller, MediaAction.PREVIOUS)
                    }
                    MediaButton(
                        if (now.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                        if (now.playing) stringResource(R.string.media_pause) else stringResource(R.string.media_play),
                        filled = true,
                    ) {
                        mediaControl(context, now.controller, MediaAction.PLAY_PAUSE)
                    }
                    MediaButton(R.drawable.ic_widget_next, stringResource(R.string.media_next)) {
                        mediaControl(context, now.controller, MediaAction.NEXT)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaButton(
    icon: Int,
    label: String,
    filled: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(if (filled) 38.dp else 32.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = if (filled) 0.92f else 0.1f))
            .border(0.75.dp, Color.White.copy(alpha = if (filled) 0.9f else 0.16f), RoundedCornerShape(50))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(icon),
            contentDescription = label,
            colorFilter = ColorFilter.tint(if (filled) Color(0xFF0F172A) else LocalBackdropInk.current),
            modifier = Modifier.size(if (filled) 18.dp else 15.dp),
        )
    }
}

@Composable
private fun ShortcutsWidget(
    item: WidgetItem,
    hazeState: HazeState,
    apps: List<AppInfo>,
    dockPackages: List<String>,
    iconPack: IconPackStyle,
    iconRadius: Float,
    packPackage: String?,
    selected: Boolean,
) {
    val context = LocalContext.current
    val packages = if (item.shortcutPackages.isNotEmpty()) {
        item.shortcutPackages
    } else {
        dockPackages.take(4)
    }
    val entries = remember(apps, packages) {
        packages.take(4).map { pkg -> apps.firstOrNull { it.packageName == pkg } }
    }
    GlassWidgetFrame(
        shape = item.shape,
        cornerRadius = item.cornerRadius,
        hazeState = hazeState,
        selected = selected,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            entries.forEach { app ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (app == null) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Image(
                            bitmap = app.displayIcon(iconPack, packPackage),
                            contentDescription = app.label,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(iconRadius.dp))
                                .clickable { launchApp(context, app) },
                        )
                    }
                    if (item.showShortcutLabels && app != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = app.label,
                            color = LocalBackdropInk.current.copy(alpha = 0.72f),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Time text where each character rolls up when it changes. */
@Composable
private fun RollingText(
    text: String,
    color: Color,
    style: TextStyle,
    fontFamily: FontFamily,
    weight: FontWeight,
    size: TextUnit,
    letterSpacing: TextUnit,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    Row {
        text.forEachIndexed { index, ch ->
            key(index) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(tween(260, easing = EaseOutQuart)) { it / 2 } + fadeIn(tween(200))) togetherWith
                            (slideOutVertically(tween(160, easing = EaseInCubic)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "clock-digit",
                ) { c ->
                    Text(
                        text = c.toString(),
                        color = color,
                        style = style,
                        fontFamily = fontFamily,
                        fontWeight = weight,
                        fontSize = size,
                        letterSpacing = letterSpacing,
                        lineHeight = lineHeight,
                    )
                }
            }
        }
    }
}

/** Minimal analog face: twelve ticks, hour and minute hands. */
@Composable
private fun AnalogClock(color: Color, secondary: Color, diameter: Dp) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            now = LocalTime.now()
        }
    }
    Canvas(Modifier.size(diameter)) {
        val c = center
        val r = this.size.minDimension / 2f
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90.0)
            val major = i % 3 == 0
            val inner = r * (if (major) 0.82f else 0.9f)
            drawLine(
                color = secondary,
                start = Offset(c.x + (cos(a) * inner).toFloat(), c.y + (sin(a) * inner).toFloat()),
                end = Offset(c.x + (cos(a) * r * 0.97f).toFloat(), c.y + (sin(a) * r * 0.97f).toFloat()),
                strokeWidth = if (major) 3f else 1.5f,
                cap = StrokeCap.Round,
            )
        }
        val minute = now.minute + now.second / 60f
        val hour = (now.hour % 12) + minute / 60f
        fun hand(angleDeg: Double, length: Float, width: Float) {
            val a = Math.toRadians(angleDeg)
            drawLine(
                color = color,
                start = c,
                end = Offset(c.x + (cos(a) * length).toFloat(), c.y + (sin(a) * length).toFloat()),
                strokeWidth = width,
                cap = StrokeCap.Round,
            )
        }
        hand(hour * 30.0 - 90.0, r * 0.5f, 7f)
        hand(minute * 6.0 - 90.0, r * 0.76f, 4.5f)
        drawCircle(color = color, radius = 5f, center = c)
    }
}

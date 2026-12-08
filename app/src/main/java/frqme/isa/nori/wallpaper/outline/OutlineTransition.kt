package frqme.isa.nori.wallpaper.outline

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import frqme.isa.nori.R
import frqme.isa.nori.settings.OutlineReveal
import frqme.isa.nori.settings.OutlineSubject
import frqme.isa.nori.wallpaper.WallpaperPreset
import frqme.isa.nori.wallpaper.WallpaperSource
import frqme.isa.nori.wallpaper.depth.DepthPipeline
import frqme.isa.nori.wallpaper.turn.TurnPictureLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.random.Random

private const val DURATION_SECONDS = 3f
private const val HOLD_SECONDS = 0.25f
private const val FADE_SECONDS = 0.45f

private class Shown(val source: WallpaperSource, val size: IntSize, val bitmap: Bitmap)

private class OutlineRun(
    val old: Bitmap,
    val new: Bitmap?,
    val maps: OutlineMaps?,
    val style: Int,
    val reveal: Int,
)

/**
 * When the wallpaper changes, the new picture's subject is drawn first as a moving outline and the
 * rest of the picture follows. It runs over the whole screen (so the old home content steps aside
 * at once), ends on the new picture, and fades out onto the new home screen. A touch skips ahead.
 *
 * It plays when the new picture's maps already exist (they are built in the background while the
 * setting is on, with a small progress pill), the screen has the same shape before and after, and
 * the picture is shown in Fill mode. Otherwise the change keeps its usual reveal.
 */
@Composable
fun OutlineWallpaperChange(
    enabled: Boolean,
    subject: OutlineSubject,
    revealStyle: OutlineReveal,
    preset: WallpaperPreset?,
    fillMode: Boolean,
    ink: Color,
    presets: List<WallpaperPreset>,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize

    OutlinePreparer(enabled && fillMode, presets, windowSize)

    val subjectNow by rememberUpdatedState(subject)
    val revealNow by rememberUpdatedState(revealStyle)
    var shown by remember { mutableStateOf<Shown?>(null) }
    var run by remember { mutableStateOf<OutlineRun?>(null) }
    var skip by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var coverAlpha by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(enabled, preset?.source, windowSize, fillMode) {
        val w = windowSize.width
        val h = windowSize.height
        if (!enabled || preset == null || w <= 0 || h <= 0 || !fillMode) {
            shown = null
            run = null
            return@LaunchedEffect
        }
        val old = shown
        if (old == null || old.size != windowSize || old.source == preset.source) {
            // Nothing to animate: remember what the screen shows now, ready as a bitmap.
            run = null
            if (old == null || old.size != windowSize || old.source != preset.source) {
                val bitmap = withContext(Dispatchers.IO) {
                    runCatching { TurnPictureLoader.render(context, preset.source, w, h) }.getOrNull()
                }
                shown = bitmap?.let { Shown(preset.source, windowSize, it) }
            }
            return@LaunchedEffect
        }

        // A change on the same screen: start from the old picture at once, load the new one meanwhile.
        skip = false
        progress = 0f
        coverAlpha = 1f
        run = OutlineRun(old.bitmap, null, null, 0, 0)
        val (mw, mh) = OutlineMapBuilder.mapSize(w, h)
        val loaded = withContext(Dispatchers.IO) {
            val bitmap = runCatching { TurnPictureLoader.render(context, preset.source, w, h) }.getOrNull()
            bitmap to OutlineMapStore.load(context, preset.source, mw, mh)
        }
        val newBitmap = loaded.first
        val maps = loaded.second
        shown = newBitmap?.let { Shown(preset.source, windowSize, it) }
        if (newBitmap == null || maps == null) {
            run = null
            return@LaunchedEffect
        }
        OutlineReadiness.mark(preset.id, mw, mh)
        val style = when (subjectNow) {
            OutlineSubject.RANDOM -> Random.nextInt(4)
            else -> subjectNow.ordinal - 1
        }
        val reveal = when (revealNow) {
            OutlineReveal.RANDOM -> Random.nextInt(5)
            else -> revealNow.ordinal - 1
        }
        run = OutlineRun(old.bitmap, newBitmap, maps, style, reveal)

        // The timeline is driven by hand so a touch can run it faster without cutting it off.
        var elapsed = 0f
        var last = withFrameNanos { it }
        while (progress < 1f) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            elapsed += seconds * if (skip) 8f else 1f
            progress = (elapsed / DURATION_SECONDS).coerceAtMost(1f)
        }
        // The new picture stands alone for a moment before the home screen returns.
        var held = 0f
        while (held < HOLD_SECONDS) {
            val now = withFrameNanos { it }
            held += ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f) * if (skip) 8f else 1f
            last = now
        }
        var faded = 0f
        while (faded < FADE_SECONDS) {
            val now = withFrameNanos { it }
            faded += ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f) * if (skip) 3f else 1f
            last = now
            val t = (faded / FADE_SECONDS).coerceIn(0f, 1f)
            coverAlpha = 1f - t * t * (3f - 2f * t)
        }
        run = null
        progress = 0f
        coverAlpha = 1f
    }

    val current = run
    Box(modifier.fillMaxSize()) {
        if (current == null) ProgressPill(Modifier.align(Alignment.TopCenter))
        if (current != null) {
            val lineWidth = with(density) { 3.2.dp.toPx() }
            val rig = remember(current, windowSize, ink) {
                val maps = current.maps
                val newBitmap = current.new
                if (maps == null || newBitmap == null) {
                    null
                } else {
                    runCatching { OutlineRig.create(current, newBitmap, maps, windowSize, ink, lineWidth) }.getOrNull()
                }
            }
            val oldImage = remember(current.old) { current.old.asImageBitmap() }
            Box(
                Modifier
                    .fillMaxSize()
                    // Not interactive: a touch only skips ahead, and nothing reaches the screen below.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.changes.any { it.pressed }) skip = true
                                event.changes.forEach { it.consume() }
                            }
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = coverAlpha }) {
                    val shader = rig
                    if (shader == null) {
                        drawImage(oldImage)
                    } else {
                        shader.draw(progress)
                        drawRect(brush = ShaderBrush(shader.shader))
                    }
                }
            }
        }
    }
}

/** The shader with its pictures and maps attached. */
private class OutlineRig(val shader: RuntimeShader) {
    fun draw(progress: Float) {
        shader.setFloatUniform("progress", progress)
    }

    companion object {
        fun create(
            run: OutlineRun,
            newBitmap: Bitmap,
            maps: OutlineMaps,
            size: IntSize,
            ink: Color,
            lineWidth: Float,
        ): OutlineRig {
            val shader = RuntimeShader(OutlineShader.AGSL)
            val toScreen = Matrix().apply { setScale(size.width.toFloat() / maps.width, size.height.toFloat() / maps.height) }

            fun picture(bitmap: Bitmap) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            }

            val fieldBitmap = Bitmap.createBitmap(maps.field, maps.width, maps.height, Bitmap.Config.ARGB_8888)
            val orderBitmap = Bitmap.createBitmap(maps.order, maps.width, maps.height, Bitmap.Config.ARGB_8888)
            shader.setInputShader("oldPic", picture(run.old))
            shader.setInputShader("newPic", picture(newBitmap))
            shader.setInputShader(
                "fieldSoft",
                BitmapShader(fieldBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                    setLocalMatrix(toScreen)
                },
            )
            // The line order must not be blended with its neighbours, so it is read without filtering.
            shader.setInputShader(
                "fieldHard",
                BitmapShader(fieldBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_NEAREST
                    setLocalMatrix(toScreen)
                },
            )
            shader.setInputShader(
                "orderMap",
                BitmapShader(orderBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                    setLocalMatrix(toScreen)
                },
            )
            shader.setFloatUniform("size", size.width.toFloat(), size.height.toFloat())
            shader.setFloatUniform("mapSize", maps.width.toFloat(), maps.height.toFloat())
            shader.setFloatUniform("lineW", lineWidth)
            shader.setFloatUniform("sdRange", OutlineMapBuilder.RANGE)
            shader.setFloatUniform("ink", ink.red, ink.green, ink.blue)
            shader.setFloatUniform("subject", maps.centerX, maps.centerY)
            shader.setFloatUniform("style", run.style.toFloat())
            shader.setFloatUniform("reveal", run.reveal.toFloat())
            shader.setFloatUniform("progress", 0f)
            return OutlineRig(shader)
        }
    }
}

/** A small pill under the status bar while pictures are being prepared. */
@Composable
private fun ProgressPill(modifier: Modifier = Modifier) {
    if (!OutlineProgress.active) return
    val text = if (OutlineProgress.waitingForModel) {
        stringResource(R.string.outline_waiting_model)
    } else {
        stringResource(R.string.outline_preparing, OutlineProgress.done, OutlineProgress.total)
    }
    val fraction = if (OutlineProgress.total > 0) {
        (OutlineProgress.done.toFloat() / OutlineProgress.total).coerceIn(0f, 1f)
    } else {
        0f
    }
    Row(
        modifier
            .statusBarsPadding()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.66f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(36.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(Color.White),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(text = text, color = Color.White, fontSize = 12.sp)
    }
}

/** Builds maps for the pictures that lack them, one at a time, at low priority, while the home screen is visible. */
@Composable
private fun OutlinePreparer(enabled: Boolean, presets: List<WallpaperPreset>, windowSize: IntSize) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val signature = presets.map { it.id }
    LaunchedEffect(enabled, signature, windowSize) {
        if (!enabled || windowSize.width <= 0) {
            OutlineProgress.active = false
            return@LaunchedEffect
        }
        val (mw, mh) = OutlineMapBuilder.mapSize(windowSize.width, windowSize.height)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.Default) {
                val before = android.os.Process.getThreadPriority(android.os.Process.myTid())
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                try {
                    // What is already built is ready for a change straight away.
                    val pending = ArrayList<WallpaperPreset>()
                    for (preset in presets) {
                        when (OutlineMapStore.status(context, preset.source, mw, mh)) {
                            Prepared.READY -> OutlineReadiness.mark(preset.id, mw, mh)
                            Prepared.NONE, Prepared.UNSUPPORTED -> Unit
                            else -> if (OutlineMapStore.supports(preset.source)) pending.add(preset)
                        }
                    }
                    if (pending.isEmpty()) {
                        OutlineProgress.active = false
                        return@withContext
                    }
                    OutlineProgress.total = pending.size
                    OutlineProgress.done = 0
                    OutlineProgress.waitingForModel = false
                    OutlineProgress.active = true
                    // Ask Google Play services for the subject model up front; the first picture needs it.
                    DepthPipeline.requestModel(context)
                    for (preset in pending) {
                        if (!isActive) break
                        when (OutlineMapStore.prepare(context, preset.source, mw, mh)) {
                            Prepared.READY -> OutlineReadiness.mark(preset.id, mw, mh)
                            Prepared.FAILED -> OutlineProgress.waitingForModel = OutlineMapStore.modelPending
                            else -> Unit
                        }
                        OutlineProgress.done += 1
                        delay(250)
                    }
                } finally {
                    OutlineProgress.active = false
                    android.os.Process.setThreadPriority(before)
                }
            }
        }
    }
}

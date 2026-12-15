package frqme.isa.nori.wallpaper.turn

import frqme.isa.nori.wallpaper.WallpaperBitmapCache
import androidx.compose.runtime.LaunchedEffect
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import frqme.isa.nori.wallpaper.WallpaperFit
import frqme.isa.nori.wallpaper.WallpaperPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Smooth rotation: while the phone is turned by hand, the wallpaper stays level against it and
 * crosses from the portrait picture to the landscape one, then the display switches under a
 * picture that looks the same before and after. The home content is hidden by the overlay while
 * the picture is off rest and fades in at its new layout afterwards.
 *
 * Needs a portrait and a landscape picture it can fit (Fill mode), auto-rotate on and the home
 * screen idle. Otherwise the system turns the screen as usual.
 */
@Composable
fun SmoothRotation(
    engageDegrees: Float,
    canTurn: Boolean,
    portrait: WallpaperPreset?,
    landscape: WallpaperPreset?,
    landscapeFit: WallpaperFit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(view) {
        var c = view.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        c as? Activity
    } ?: return

    val state = remember { TurnState() }
    val scope = rememberCoroutineScope()
    val controller = remember(activity) { TurnController(activity, state, scope) }
    controller.engageDegrees = engageDegrees

    val windowSize = LocalWindowInfo.current.containerSize
    val shortPx = minOf(windowSize.width, windowSize.height)
    val longPx = maxOf(windowSize.width, windowSize.height)
    val pictures by produceState<TurnPictures?>(null, portrait?.source, landscape?.source, shortPx, longPx) {
        value = if (portrait == null || landscape == null || shortPx <= 0) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { TurnPictureLoader.load(context, portrait, landscape, shortPx, longPx) }.getOrNull()
            }
        }
    }

    // Auto-rotate is the person's switch; a turn must never fight it.
    var autoRotate by remember { mutableStateOf(autoRotateOn(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                autoRotate = autoRotateOn(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION),
            false,
            observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    val turnAllowed by rememberUpdatedState(
        canTurn && autoRotate && pictures != null && landscapeFit == WallpaperFit.FILL,
    )
    controller.allowed = { turnAllowed }

    // Both orientations' wallpapers are decoded ahead of time, so the first frame after a switch
    // already has its picture, and the reveal knows when the wallpaper under it is ready.
    LaunchedEffect(portrait?.source, landscape?.source) {
        portrait?.let { WallpaperBitmapCache.warm(context, it.source) }
        landscape?.let { WallpaperBitmapCache.warm(context, it.source) }
    }
    val wallpaperReady by rememberUpdatedState<(Float) -> Boolean> { standing ->
        WallpaperBitmapCache.isReady(if (standing != 0f) landscape else portrait)
    }
    controller.wallpaperReady = { standing -> wallpaperReady(standing) }

    // The system's own rotation animation would play on top of the level picture as a second spin,
    // so it is switched off - but only while a turn can be covered by the picture. Anywhere else a
    // rotation keeps its normal animation instead of cutting to a black frame. It is set while a turn
    // is merely possible, long before one starts: an attribute set at the moment of the switch reaches
    // the system after the request that rotates the screen.
    val jumpCut = (canTurn && autoRotate && pictures != null && landscapeFit == WallpaperFit.FILL) || state.visible
    DisposableEffect(activity, jumpCut) {
        val window = activity.window
        val before = window.attributes.rotationAnimation
        if (jumpCut) {
            window.attributes = window.attributes.apply {
                rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
            }
        }
        onDispose {
            window.attributes = window.attributes.apply { rotationAnimation = before }
        }
    }

    // The sensor runs only while the home screen is visible.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.start()
                Lifecycle.Event.ON_PAUSE -> controller.stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            controller.stop()
        }
    }

    // A switch has happened when the window changes shape; see TurnController.onWindowShape.
    LaunchedEffect(windowSize, controller) {
        controller.onWindowShape(windowSize.width > windowSize.height)
    }

    // Where the display stands: rotation is not a configuration change when only the side flips.
    DisposableEffect(view, controller) {
        val displays = context.getSystemService(DisplayManager::class.java)
        fun rotation(): Float = TurnMath.restDegrees(view.display?.rotation ?: 0)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) = controller.onDisplayChanged(rotation())
        }
        displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        controller.onDisplayChanged(rotation())
        onDispose { displays?.unregisterDisplayListener(listener) }
    }

    val ready = pictures
    if (state.visible && ready != null) {
        Canvas(
            modifier
                .fillMaxSize()
                .graphicsLayer { alpha = state.coverAlpha }
                // The turn is not interactive; swallow touches until the layout is back.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
        ) {
            // The window's own shape decides which side the display stands on, so the picture is
            // never drawn for the wrong one for a frame while a callback catches up.
            val standing = if (size.width > size.height) state.landscapeRest else 0f
            val rotation = standing - state.angle
            val weight = TurnMath.landscapeWeight(state.angle)
            drawTurned(ready.portrait, rotation, 1f)
            if (weight > 0.002f) drawTurned(ready.landscape, rotation, weight)
        }
    }
}

/** Draws [image] centred, turned against the phone by [rotation] and grown to cover the screen. */
private fun DrawScope.drawTurned(image: ImageBitmap, rotation: Float, alpha: Float) {
    val sw = size.width
    val sh = size.height
    val k = TurnMath.coverScale(image.width.toFloat(), image.height.toFloat(), sw, sh, rotation)
    val centre = Offset(sw / 2f, sh / 2f)
    withTransform({
        rotate(rotation, centre)
        scale(k, k, centre)
    }) {
        drawImage(image, topLeft = Offset((sw - image.width) / 2f, (sh - image.height) / 2f), alpha = alpha)
    }
}

private fun autoRotateOn(context: Context): Boolean =
    Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1

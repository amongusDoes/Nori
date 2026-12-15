package frqme.isa.nori.wallpaper

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * Nori's internal root wallpaper renderer.
 *
 * Everything is drawn on our own canvas: stills and looping videos sit in a
 * dedicated graphics layer so a real-time RenderEffect blur can be applied
 * underneath widgets/folders later, with an AGSL grain pass on top.
 */
@Composable
fun WallpaperCanvas(
    preset: WallpaperPreset,
    modifier: Modifier = Modifier,
    blurRadius: () -> Float = { preset.blurRadius },
    grainIntensity: Float = preset.grainIntensity,
    fit: WallpaperFit = WallpaperFit.FILL,
) {
    val density = LocalDensity.current

    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    // Read progress here instead of in composition, so an
                    // animating blur never re-composes the whole launcher.
                    val radius = max(0f, blurRadius())
                    val blurPx = with(density) { radius.dp.toPx() }
                    renderEffect = if (blurPx >= 1f) {
                        BlurEffect(radiusX = blurPx, radiusY = blurPx, edgeTreatment = TileMode.Clamp)
                    } else {
                        null
                    }
                },
        ) {
            WallpaperSourceLayer(source = preset.source, fit = fit, modifier = Modifier.fillMaxSize())
        }

        if (grainIntensity > 0f) {
            NoiseGrainOverlay(intensity = grainIntensity, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun WallpaperSourceLayer(
    source: WallpaperSource,
    fit: WallpaperFit = WallpaperFit.FILL,
    modifier: Modifier = Modifier,
) {
    when (source) {
        is WallpaperSource.Resource -> Image(
            painter = painterResource(source.resId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )

        is WallpaperSource.ImageUri -> StillImageWallpaper(uri = source.uri, fit = fit, modifier = modifier)

        // The cutout is not part of the wallpaper layer; WidgetLayer places it
        // between the clock and the rest of the home UI.
        is WallpaperSource.DepthImage -> StillImageWallpaper(uri = source.backgroundUri, modifier = modifier)

        is WallpaperSource.VideoUri -> VideoWallpaper(uri = source.uri, fit = fit, modifier = modifier)

        is WallpaperSource.Solid -> Box(modifier.background(Color(source.argb)))

        is WallpaperSource.Gradient -> Box(
            modifier.background(
                Brush.linearGradient(colors = source.argbColors.map { Color(it) }),
            ),
        )
    }
}

@Composable
private fun StillImageWallpaper(
    uri: Uri,
    fit: WallpaperFit = WallpaperFit.FILL,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // Decoded off the main thread and kept in memory (see WallpaperBitmapCache). A picture decoded
    // here, inside composition, would hold the whole frame back, and after a rotation that frame
    // is what the screen is waiting for.
    val shown = remember(uri) { mutableStateOf(WallpaperBitmapCache.peek(uri)) }
    LaunchedEffect(uri) {
        if (shown.value == null) shown.value = WallpaperBitmapCache.load(context, uri)
    }
    val bitmap = shown.value

    if (bitmap != null && fit == WallpaperFit.FIT) {
        // Whole image, centered, over a dimmed + blurred copy that fills the gaps.
        Box(modifier) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(36.dp),
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier.background(Color(0xFF0B1020)))
    }
}

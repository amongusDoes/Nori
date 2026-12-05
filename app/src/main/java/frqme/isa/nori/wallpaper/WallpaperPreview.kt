package frqme.isa.nori.wallpaper

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource

/**
 * Lightweight preview used on belt cards. Deliberately avoids spinning up an
 * ExoPlayer instance for each video card — video presets fall back to a
 * gradient swatch until a cheaper thumbnail pipeline is added.
 */
@Composable
fun WallpaperPreview(
    source: WallpaperSource,
    modifier: Modifier = Modifier,
) {
    when (source) {
        is WallpaperSource.Resource -> Image(
            painter = painterResource(source.resId),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )

        is WallpaperSource.ImageUri -> UriPreview(source.uri, modifier)

        is WallpaperSource.DepthImage -> Box(modifier) {
            UriPreview(source.backgroundUri, Modifier.fillMaxSize())
            DepthSubjectImage(source.cutoutUri, Modifier.fillMaxSize())
        }

        is WallpaperSource.Solid -> Box(modifier.background(Color(source.argb)))

        is WallpaperSource.Gradient -> Box(
            modifier.background(Brush.linearGradient(source.argbColors.map { Color(it) })),
        )

        is WallpaperSource.VideoUri -> VideoPreview(source.uri, modifier)
    }
}

@Composable
private fun UriPreview(uri: android.net.Uri, modifier: Modifier) {
    val context = LocalContext.current
    val bitmap = remember(uri, context) {
        runCatching {
            val stream = if (uri.scheme == "file") {
                uri.path?.let { java.io.FileInputStream(it) }
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { input -> BitmapFactory.decodeStream(input) }
        }.getOrNull()?.asImageBitmap()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Fallback(modifier)
    }
}

@Composable
private fun Fallback(modifier: Modifier) {
    Box(
        modifier.background(
            Brush.linearGradient(listOf(Color(0xFF0F172A), Color(0xFF334155))),
        ),
    )
}

/** First frame of a video wallpaper, so cards do not need a player each. */
@Composable
private fun VideoPreview(uri: android.net.Uri, modifier: Modifier) {
    val context = LocalContext.current
    val frame by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever
                    .getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 360, 640)
                    ?.asImageBitmap()
            } catch (e: Exception) {
                null
            } finally {
                retriever.release()
            }
        }
    }
    val bitmap = frame
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Fallback(modifier)
    }
}

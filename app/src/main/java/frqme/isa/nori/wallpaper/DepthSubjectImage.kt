package frqme.isa.nori.wallpaper

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import java.io.FileInputStream

/** The cutouts of the last two pictures stay decoded, so a turn or a swap shows them at once. */
private object CutoutMemory {
    val cache = LruCache<String, ImageBitmap>(2)
}

/**
 * Draws a transparent subject cutout over the full wallpaper. Both the base
 * image and this PNG are cropped identically, so the subject lands exactly
 * where the segmentation found it.
 */
@Composable
fun DepthSubjectImage(
    uri: Uri,
    modifier: Modifier = Modifier,
    alpha: () -> Float = { 1f },
) {
    val context = LocalContext.current
    val bitmap = remember(uri, context) {
        val key = uri.toString()
        CutoutMemory.cache.get(key) ?: runCatching {
            val stream = if (uri.scheme == "file") {
                uri.path?.let(::FileInputStream)
            } else {
                context.contentResolver.openInputStream(uri)
            }
            stream?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()?.asImageBitmap()?.also { CutoutMemory.cache.put(key, it) }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.graphicsLayer { this.alpha = alpha().coerceIn(0f, 1f) },
        )
    }
}

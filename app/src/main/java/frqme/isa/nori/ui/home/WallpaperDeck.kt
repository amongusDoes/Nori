package frqme.isa.nori.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutQuart
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import frqme.isa.nori.R
import frqme.isa.nori.wallpaper.WallpaperPreset
import frqme.isa.nori.wallpaper.WallpaperPreview

/**
 * A row of wallpaper cards over the home screen. Picking one closes the deck and then changes the
 * wallpaper, so the whole transition plays on a clear home screen instead of behind a sheet.
 */
@Composable
fun WallpaperDeck(
    open: Boolean,
    presets: List<WallpaperPreset>,
    activeId: String,
    accent: Color,
    onPick: (String) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = open) { onDismiss() }
    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = open,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }
        AnimatedVisibility(
            visible = open,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(200)) + slideInVertically(tween(300, easing = EaseOutQuart)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(180, easing = EaseInCubic)) { it / 3 },
        ) {
            val listState = rememberLazyListState()
            LaunchedEffect(open, activeId) {
                val index = presets.indexOfFirst { it.id == activeId }
                if (index > 0) listState.scrollToItem(index)
            }
            LazyRow(
                state = listState,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(presets, key = { it.id }) { preset ->
                    val active = preset.id == activeId
                    val shape = RoundedCornerShape(22.dp)
                    Box(
                        Modifier
                            .size(width = 96.dp, height = 168.dp)
                            .clip(shape)
                            .border(
                                width = if (active) 2.dp else 0.75.dp,
                                color = if (active) accent else Color.White.copy(alpha = 0.22f),
                                shape = shape,
                            )
                            .clickable { onPick(preset.id) },
                    ) {
                        WallpaperPreview(preset.source, Modifier.fillMaxSize())
                    }
                }
                item {
                    val shape = RoundedCornerShape(22.dp)
                    Column(
                        Modifier
                            .size(width = 96.dp, height = 168.dp)
                            .clip(shape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.22f), shape)
                            .clickable(onClick = onManage),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                        Text(
                            text = stringResource(R.string.wallpaper_deck_manage),
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import frqme.isa.nori.R
import frqme.isa.nori.ui.motion.hinaSpring

/**
 * Home-screen quick menu: a dimmed layer with Settings, Wallpaper, Edit and
 * Search. Opened by a long press or by the corner button, depending on the
 * setting. The letter search is not in here; it lives on the home screen.
 */
@Composable
fun QuickMenuOverlay(
    open: Boolean,
    showButton: Boolean,
    accent: Color,
    onOpenChange: (Boolean) -> Unit,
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

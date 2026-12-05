package frqme.isa.nori.ui.motion

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * Hina's default panel spring: quicker than the old medium-low stiffness and
 * with almost no overshoot, so open/close feels immediate but still soft.
 */
fun <T> hinaSpring(): SpringSpec<T> = spring(dampingRatio = 0.92f, stiffness = 650f)

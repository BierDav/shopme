package at.quickme.shopme.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

// The two segments of Android's emphasized path meet at (1/6, 0.4).
private val start = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
private val finish = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val emphasized = Easing { t ->
    if (t < 1f / 6f) start.transform(6f * t) * 0.4f
    else 0.4f + 0.6f * finish.transform((6f * t - 1f) / 5f)
}

/** The Android 17 activity motion used by the Element X fork, in both layout directions. */
internal fun pageTransition(distance: Int, forward: Boolean, reduced: Boolean = false): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val offset = if (forward) distance else -distance
    val motion = tween<IntOffset>(450, easing = emphasized)
    val arriving = slideInHorizontally(motion) { offset }
    val leaving = slideOutHorizontally(motion) { -offset }
    if (forward) return (arriving + fadeIn(tween(83, 50, LinearEasing))) togetherWith leaving

    // Release the outgoing page's touch area as soon as the fade completes.
    val dismiss = fadeOut(tween(83, 35, LinearEasing)) + shrinkOut(snap(delayMillis = 118))
    return arriving togetherWith (leaving + dismiss)
}

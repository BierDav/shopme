package at.quickme.shopme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Once per process: going back to the app shows it right away. */
private var launched by mutableStateOf(false)

/** The launch screens of Android and iOS show the same S, as high as this. */
private val MarkHeight = 112.dp
/** Without its margins, in units of the ribbon. */
private const val RibbonHeight = 59.76f

/** Time for the launch screen of the system to go away. */
private const val HandoverMillis = 60L
private const val SlowMillis = 1500L
private val Emphasized = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/** Check off the first entry, then zoom through the transparent fold of the S. */
@Composable
internal fun LaunchScreen() {
    if (launched) return
    val tick = remember { Animatable(0f) }
    val opening = remember { Animatable(0f) }
    var slow by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        val waiting = launch { delay(SlowMillis); slow = true }
        if (!reduceMotion()) {
            delay(HandoverMillis)
            tick.animateTo(1f, tween(300, easing = Emphasized))
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
        snapshotFlow { AppSession.installation }.first { it != null }
        waiting.cancel()
        slow = false
        if (!reduceMotion()) {
            // The first screen takes a moment to draw, which must not eat the start of the animation.
            repeat(3) { withFrameNanos {} }
            opening.animateTo(1f, tween(520, easing = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)))
        }
        launched = true
    }

    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val background = if (dark) scheme.onPrimary else scheme.primary
    val colors = WordmarkColors(
        ink = if (dark) scheme.primary else scheme.onPrimary,
        fold = scheme.inversePrimary,
        shade = if (dark) scheme.onPrimaryContainer else scheme.primaryContainer,
    )

    Box(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            // Nobody should tap what they can't see yet.
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (opening.value < 0.2f) down.consume()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = ((1f - opening.value) / 0.35f).coerceIn(0f, 1f)
            },
        ) {
            drawRect(background)
            val progress = opening.value
            val start = MarkHeight.toPx() / RibbonHeight
            // The central fold is 12 units thick. Grow it past both corners, even in landscape.
            val end = hypot(size.width, size.height) / 10f
            val nod = 1f + 0.07f * sin(PI.toFloat() * tick.value)
            val unit = start * (end / start).pow(progress) * nod
            withTransform({
                translate(size.center.x, size.center.y)
                scale(unit, unit, Offset.Zero)
                translate(-RibbonSize / 2, -RibbonSize / 2)
            }) {
                drawRibbon(colors, tick.value, cutout = (progress * 2.5f).coerceAtMost(1f), checkColor = background)
            }
        }
        if (slow) {
            CircularProgressIndicator(Modifier.padding(top = MarkHeight * 2.4f).size(28.dp), color = colors.ink)
        }
    }
}

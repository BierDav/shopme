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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Once per process: going back to the app shows it right away. */
internal object Launch {
    var done by mutableStateOf(false)

    /** Where the title has its [Wordmark]. */
    var target by mutableStateOf<Rect?>(null)

    /** How far [LaunchScreen] has opened up. */
    val opening = Animatable(0f)

    /** The app shows once the S is out of its way. */
    val contentAlpha get() = if (done) 1f else ((opening.value - 0.8f) / 0.2f).coerceIn(0f, 1f)
}

/** The launch screens of Android and iOS show the same S, as high as this. */
private val MarkHeight = 112.dp
/** Without its margins, in units of the ribbon. */
private const val RibbonHeight = 59.76f

/** Time for the launch screen of the system to go away. */
private const val HandoverMillis = 60L
private const val SlowMillis = 1500L
private val Emphasized = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/**
 * Continues the launch screen of the system, over the app: checks off the first entry on the S. Once the list is
 * there, the app opens up from there while the S flies into the title and brings the other letters along.
 */
@Composable
internal fun LaunchScreen() {
    if (Launch.done) return
    val tick = remember { Animatable(0f) }
    val opening = Launch.opening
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
        // Not every screen has the wordmark.
        withTimeoutOrNull(200) { snapshotFlow { Launch.target }.first { it != null } }
        if (!reduceMotion()) {
            // The first screen takes a moment to draw, which must not eat the start of the animation.
            repeat(3) { withFrameNanos {} }
            opening.animateTo(1f, tween(650, easing = Emphasized))
        }
        Launch.done = true
    }

    val scheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val background = if (dark) scheme.onPrimary else scheme.primary
    val outside = WordmarkColors(
        ink = if (dark) scheme.primary else scheme.onPrimary,
        fold = scheme.inversePrimary,
        shade = if (dark) scheme.onPrimaryContainer else scheme.primaryContainer,
    )
    val inside = scheme.wordmark()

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
        Canvas(Modifier.fillMaxSize()) {
            clipPath(hole(opening.value), ClipOp.Difference) { drawRect(background) }
        }
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val hole = hole(opening.value)
            clipPath(hole, ClipOp.Difference) { drawMark(outside, tick.value, opening.value) }
            clipPath(hole) { drawMark(inside, tick.value, opening.value) }
        }
        if (slow) {
            CircularProgressIndicator(Modifier.padding(top = MarkHeight * 2.4f).size(28.dp), color = outside.ink)
        }
    }
}

/** The middle of the S on its way from the middle of the screen to the title. */
private fun DrawScope.markCenter(opening: Float): Offset {
    val target = Launch.target ?: return size.center
    val unit = target.height / WordmarkHeight
    val end = target.topLeft + (RibbonOffset + Offset(RibbonSize / 2, RibbonSize / 2) * RibbonScale) * unit
    // Up first, then to the side.
    return Offset(lerp(size.center.x, end.x, opening * opening), lerp(size.center.y, end.y, opening))
}

/** The part of the app that is to be seen. */
private fun DrawScope.hole(opening: Float) = Path().apply {
    if (opening > 0f) addOval(Rect(markCenter(opening), hypot(size.width, size.height) * opening.pow(1.7f)))
}

private fun DrawScope.drawMark(colors: WordmarkColors, tick: Float, opening: Float) {
    val target = Launch.target
    val start = MarkHeight.toPx() / RibbonHeight / RibbonScale
    // Without a title to go to, it grows out of the way.
    val end = if (target != null) target.height / WordmarkHeight else start * 1.5f
    // A small nod when the entry is checked off.
    val nod = 1f + 0.07f * sin(PI.toFloat() * tick)
    val unit = start * (end / start).pow(opening) * nod
    val center = markCenter(opening)
    withTransform({
        translate(center.x, center.y)
        scale(unit, unit, Offset.Zero)
        translate(-RibbonOffset.x - RibbonSize / 2 * RibbonScale, -RibbonOffset.y - RibbonSize / 2 * RibbonScale)
    }) {
        val letters = if (target != null) ((opening - 0.45f) / 0.55f).coerceAtLeast(0f) else 0f
        if (target != null || opening < 0.5f) drawWordmark(colors, tick, letters)
    }
}

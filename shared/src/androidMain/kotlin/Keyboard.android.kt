package at.quickme.shopme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.CancellationSignal
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationControlListenerCompat
import androidx.core.view.WindowInsetsAnimationControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

actual fun Modifier.keyboardNestedScroll(): Modifier = if (!scrollDragsKeyboard) this else composed {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val connection = remember(view) { KeyboardDragConnection(view, scope) }
    DisposableEffect(connection) { onDispose { connection.release() } }
    this
        // Watch the finger itself (without consuming anything): scroll deltas don't tell the whole
        // story — while an overscroll stretch relaxes, it eats the deltas before nested scrolling.
        .pointerInput(connection) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                connection.onPointer(down.position.y)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    connection.onPointer(change.position.y)
                    if (!change.pressed) break
                }
            }
        }
        .nestedScroll(connection)
}

// Before Android 11, apps can't move the keyboard.
actual val scrollDragsKeyboard = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
actual fun hasPhysicalKeyboard(): Boolean {
    // A keyboard that floats over the app takes no space.
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val takesNoSpace by remember(ime, density) { derivedStateOf { ime.getBottom(density) == 0 } }
    return LocalConfiguration.current.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO ||
        WindowInsets.isImeVisible && takesNoSpace
}

/**
 * Lets a finger that pulls the list down drag the soft keyboard down by the same distance, *without*
 * consuming any of the scroll, so the list moves exactly as it would without a keyboard. (Compose's
 * `imeNestedScroll` eats the scroll while it moves the keyboard.) Moving back up brings the keyboard
 * back, and scrolling further down the list leaves it open. Travel is measured
 * from the pointer, so the keyboard keeps following while an overscroll stretch relaxes (which
 * eats the scroll deltas); only after that does the list start scrolling again.
 *
 * On release the keyboard settles: hidden once less than [HideFraction] of it is showing, shown
 * otherwise. A clear flick down hides it; one up keeps it.
 */
private class KeyboardDragConnection(
    private val view: View,
    private val scope: CoroutineScope,
) : NestedScrollConnection {
    private var controller: WindowInsetsAnimationControllerCompat? = null
    private var cancellation: CancellationSignal? = null
    private var requested = false
    private var releasedEarly = false
    private var settleJob: Job? = null

    private var gestureActive = false
    /** Latest pointer y, and the highest one of the current gesture: from there the keyboard is dragged. */
    private var pointerY = 0f
    private var anchorY = 0f

    fun onPointer(y: Float) {
        pointerY = y
        if (gestureActive) controller?.let(::update)
    }
    /** Keyboard inset when the gesture started (null: not known yet, take it from the controller). */
    private var startInset: Float? = null
    private var current = 0f

    private fun imeVisible() =
        ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
        if (!gestureActive) {
            if (controller == null && !requested && !imeVisible()) return Offset.Zero
            gestureActive = true
            settleJob?.cancel()
            // The scroll begins after the touch slop: measure from there, not from the touch down.
            anchorY = pointerY - available.y
            startInset = controller?.let { current }
        }
        val c = controller
        if (c != null) update(c) else if (pointerY > anchorY) { if (!requested) start() } else anchorY = pointerY
        return Offset.Zero // never consume: the list scrolls 1:1 with the finger
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!gestureActive) return Velocity.Zero
        gestureActive = false
        val c = controller
        if (c != null) settle(c, available.y) else if (requested) releasedEarly = true
        return Velocity.Zero // the list flings as usual, too
    }

    private fun start() {
        val window = view.context.findActivity()?.window ?: return
        requested = true
        releasedEarly = false
        val signal = CancellationSignal()
        cancellation = signal
        WindowInsetsControllerCompat(window, view).controlWindowInsetsAnimation(
            WindowInsetsCompat.Type.ime(),
            -1,
            LinearInterpolator(),
            signal,
            object : WindowInsetsAnimationControlListenerCompat {
                override fun onReady(c: WindowInsetsAnimationControllerCompat, types: Int) {
                    controller = c
                    current = c.currentInsets.bottom.toFloat()
                    if (startInset == null) startInset = current
                    update(c)
                    if (releasedEarly) settle(c, 0f)
                }

                override fun onFinished(c: WindowInsetsAnimationControllerCompat) = reset()
                override fun onCancelled(c: WindowInsetsAnimationControllerCompat?) = reset()
            },
        )
    }

    private fun update(c: WindowInsetsAnimationControllerCompat) {
        if (!c.isReady) return
        val hidden = c.hiddenStateInsets.bottom.toFloat()
        val shown = c.shownStateInsets.bottom.toFloat()
        var from = startInset ?: current
        if (pointerY < anchorY) {
            from = (from + anchorY - pointerY).coerceAtMost(shown)
            startInset = from
            anchorY = pointerY
        }
        current = (from - (pointerY - anchorY)).coerceIn(hidden, shown)
        apply(c, hidden, shown)
    }

    private fun apply(c: WindowInsetsAnimationControllerCompat, hidden: Float, shown: Float) {
        val fraction = if (shown > hidden) (current - hidden) / (shown - hidden) else 1f
        c.setInsetsAndAlpha(Insets.of(0, 0, 0, current.roundToInt()), 1f, fraction)
    }

    private fun settle(c: WindowInsetsAnimationControllerCompat, velocity: Float) {
        if (!c.isReady) return
        val hidden = c.hiddenStateInsets.bottom.toFloat()
        val shown = c.shownStateInsets.bottom.toFloat()
        val show = when {
            velocity > FlickVelocity -> false
            velocity < -FlickVelocity -> true
            else -> current >= hidden + (shown - hidden) * HideFraction
        }
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(
                initialValue = current,
                targetValue = if (show) shown else hidden,
                initialVelocity = -velocity, // the inset shrinks as the finger moves down
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            ) { value, _ ->
                current = value
                if (c.isReady) apply(c, hidden, shown)
            }
            if (c.isReady) c.finish(show)
        }
    }

    private fun reset() {
        settleJob?.cancel()
        controller = null
        cancellation = null
        requested = false
        startInset = null
    }

    fun release() {
        val c = controller
        if (c != null && c.isReady) c.finish(current > c.hiddenStateInsets.bottom)
        cancellation?.cancel()
        reset()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

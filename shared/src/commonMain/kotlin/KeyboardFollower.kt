package at.quickme.shopme

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/**
 * Keeps the row that is being edited between the title and the keyboard.
 *
 * The keyboard moves after the composition of a frame, but before its layout. So [follow] scrolls during the layout,
 * by exactly what the keyboard would cover: both move as one, and no frame shows the row behind the keyboard. All
 * other ways, such as to the next row, are animated by [run].
 *
 * [top] and [bottom] are what covers the list, in pixels.
 */
internal class KeyboardFollower(
    private val list: LazyListState,
    private val top: () -> Float,
    private val bottom: () -> Float,
) {
    /** The row to keep in view, or null to leave the list where it is. */
    var key by mutableStateOf<Any?>(null)

    /** [bottom] in the last layout. The keyboard may have moved since. */
    private var lastBottom by mutableFloatStateOf(0f)

    /** How far to scroll until the row is in view. Negative if it is behind the title. */
    private fun hidden(bottom: Float = lastBottom): Float {
        val layout = list.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: return 0f
        val start = (row.offset - layout.viewportStartOffset).toFloat()
        val below = start + row.size - (layout.viewportSize.height - bottom)
        val above = start - top()
        return when {
            below > 0 -> minOf(below, above).coerceAtLeast(0f)
            above < 0 -> maxOf(above, below)
            else -> 0f
        }
    }

    /** For a parent of the list. */
    fun Modifier.follow(): Modifier = layout { measurable, constraints ->
        val bottom = bottom() // measures again whenever the keyboard moves
        Snapshot.withoutReadObservation {
            if (bottom > lastBottom && key != null) {
                val covered = (hidden(bottom) - hidden().coerceAtLeast(0f)).roundToInt()
                if (covered > 0) {
                    list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset + covered)
                }
            }
            if (bottom != lastBottom) lastBottom = bottom
        }
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    /** Runs as long as the list is shown. */
    suspend fun run() {
        // Kept from row to row, so that pressing enter quickly scrolls evenly.
        var velocity = 0f
        while (true) {
            snapshotFlow { hidden() }.first { abs(it) > 0.5f }
            val target = key
            val start = hidden()
            val left = AnimationState(start, velocity)
            left.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.5f)) {
                if (key != target) {
                    cancelAnimation()
                    return@animateTo
                }
                val passed = value * start <= 0
                val distance = hidden() - if (passed) 0f else value
                // Only ahead: the keyboard may already have pushed the row further.
                if (distance * start > 0 && abs(distance) > 0.5f) list.dispatchRawDelta(distance)
                if (passed) cancelAnimation()
            }
            velocity = if (key != null && key != target) left.velocity else 0f
        }
    }
}

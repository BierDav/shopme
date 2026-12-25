package at.quickme.shopme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Minimal drag-to-reorder for a LazyColumn, tracked by item key.
 *
 * While dragging, whenever the center of the dragged row enters another movable row,
 * [onMove] is called with both keys; the dragged row is then drawn translated so it
 * stays under the finger even though its layout slot changed.
 */
class DragDropState(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
    private val canDropOn: (key: Any) -> Boolean,
    private val onMove: (fromKey: Any, toKey: Any) -> Unit,
) {
    var draggingKey by mutableStateOf<Any?>(null)
        private set

    private var initialOffset by mutableIntStateOf(0)
    private var dragDelta by mutableFloatStateOf(0f)

    private val draggingInfo: LazyListItemInfo?
        get() = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == draggingKey }

    /** Translation to apply to the dragged row. */
    val draggingOffset: Float
        get() = draggingInfo?.let { initialOffset + dragDelta - it.offset } ?: 0f

    fun onDragStart(key: Any) {
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        draggingKey = key
        initialOffset = info.offset
        dragDelta = 0f
    }

    fun onDrag(deltaY: Float) {
        dragDelta += deltaY
        checkForTarget()
    }

    /** The row that was just released and is gliding back into its slot. */
    var settlingKey by mutableStateOf<Any?>(null)
        private set

    /** Translation of the [settlingKey] row; animates to 0. */
    val settlingOffset = Animatable(0f)

    fun onDragEnd() {
        val key = draggingKey ?: return
        if (draggingInfo != null) {
            val from = draggingOffset
            settlingKey = key
            // Undispatched: the start value must be in place before the next frame draws.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                settlingOffset.snapTo(from)
                settlingOffset.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
                settlingKey = null
            }
        }
        draggingKey = null
        dragDelta = 0f
    }

    fun checkForTarget() {
        val key = draggingKey ?: return
        val current = draggingInfo ?: return
        val center = current.offset + draggingOffset + current.size / 2f
        val target = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.key != key && canDropOn(it.key) && center >= it.offset && center < it.offset + it.size
        } ?: return

        // LazyColumn keeps the first visible *key* anchored; if that key is moving we'd
        // scroll along with it. Pin the current scroll position instead.
        val first = listState.firstVisibleItemIndex
        if (current.index == first || target.index == first) {
            listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        }
        onMove(key, target.key)
    }

    /** Pixels per frame to scroll when the dragged row is pushed against an edge. */
    fun autoScrollAmount(edgePx: Float): Float {
        val info = draggingInfo ?: return 0f
        val layout = listState.layoutInfo
        val top = info.offset + draggingOffset
        val bottom = top + info.size
        val start = layout.viewportStartOffset + edgePx
        val end = layout.viewportEndOffset - edgePx
        val max = 24f
        return when {
            bottom > end -> ((bottom - end) / edgePx).coerceAtMost(1f) * max
            top < start -> ((top - start) / edgePx).coerceAtLeast(-1f) * max
            else -> 0f
        }
    }
}

@Composable
fun rememberDragDropState(
    listState: LazyListState,
    canDropOn: (key: Any) -> Boolean,
    onMove: (fromKey: Any, toKey: Any) -> Unit,
    edgePx: Float,
): DragDropState {
    val currentCanDrop by rememberUpdatedState(canDropOn)
    val currentOnMove by rememberUpdatedState(onMove)
    val scope = rememberCoroutineScope()
    val state = remember(listState) {
        DragDropState(listState, scope, { currentCanDrop(it) }, { a, b -> currentOnMove(a, b) })
    }
    LaunchedEffect(state.draggingKey) {
        if (state.draggingKey == null) return@LaunchedEffect
        while (true) {
            val amount = state.autoScrollAmount(edgePx)
            if (amount != 0f) {
                listState.scrollBy(amount)
                state.checkForTarget()
            }
            withFrameNanos { }
        }
    }
    return state
}

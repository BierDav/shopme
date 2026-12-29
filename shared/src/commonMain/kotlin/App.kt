package at.quickme.shopme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.flow.drop
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import at.quickme.shopme.navigation.ShopmeNavigation
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.add_group
import at.quickme.shopme.resources.add_item
import at.quickme.shopme.resources.cancel
import at.quickme.shopme.resources.delete
import at.quickme.shopme.resources.delete_count
import at.quickme.shopme.resources.delete_group_title
import at.quickme.shopme.resources.delete_groups_text
import at.quickme.shopme.resources.delete_groups_title
import at.quickme.shopme.resources.group_name
import at.quickme.shopme.resources.item
import at.quickme.shopme.resources.quoted_group
import at.quickme.shopme.resources.unnamed_group
import io.github.bierdav.schmaeh.compose.schmaehString

@Composable
@Preview
fun App() {
    ShopmeTheme {
        Surface(Modifier.fillMaxSize()) {
            val platform = rememberPlatform()
            Box(Modifier.graphicsLayer { alpha = Launch.contentAlpha }) {
                Translated(platform.translations) { ShopmeNavigation(platform) }
            }
            LaunchScreen()
        }
    }
}

/** Between a row and the edges of the screen. */
private val RowMargin = 8.dp
private val SlotSize = 48.dp

/** How tests find a row. */
internal fun rowTag(id: Long) = "row $id"

/** The keyboard hides on release once less than this fraction of it is still showing. */
internal const val HideFraction = 0.5f
/** Releases faster than this (px/s) are flicks and decide the direction themselves. */
internal const val FlickVelocity = 1500f
private val RowShape = RoundedCornerShape(12.dp)

/** A keyboard that is gone for as long as this was closed. */
private const val HiddenMillis = 300L

/** Even a slow phone has opened the keyboard by then. */
private const val KeyboardMillis = 2500L

/** Like Android's tap timeout: how long a touch must stay put before it shows a ripple. */
private const val RippleDelayMillis = 100L

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShoppingList(
    state: ShoppingListState,
    modifier: Modifier = Modifier,
    topBarHeight: Dp = 0.dp,
    ime: WindowInsets = WindowInsets.ime,
    hardwareKeyboard: Boolean = hasPhysicalKeyboard(),
) {
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val physicalKeyboard by rememberUpdatedState(hardwareKeyboard)
    // Android changes the insets, iOS makes new ones: nothing may start over because of that.
    val currentIme by rememberUpdatedState(ime)
    fun keyboardBottom() = currentIme.getBottom(density)
    val dragDrop = rememberDragDropState(
        listState = listState,
        canDropOn = { !state.isDraft(it as Long) },
        onMove = { from, to -> state.move(from as Long, to as Long) },
        edgePx = with(density) { 64.dp.toPx() },
    )
    // Storage holds off writing while a row is dragged; it writes the drop.
    LaunchedEffect(dragDrop.draggingKey) { state.dragging = dragDrop.draggingKey != null }
    var confirmDelete by remember { mutableStateOf(false) }

    var scrollingWithKeyboard by remember { mutableStateOf(false) }
    // Height of the fully open keyboard, captured outside of scroll gestures.
    var keyboardHeight by remember { mutableIntStateOf(0) }


    // Space the keyboard takes at the bottom of the list. While a finger is on the list it never
    // shrinks: if the list is scrolled to its end, that would pull the content down under the
    // finger. Once released, it eases out.
    val heldPad = remember { Animatable(0f) }
    fun keyboardPad() = maxOf(keyboardBottom().toFloat(), heldPad.value)

    val insets = WindowInsets.safeDrawing.exclude(WindowInsets.ime).asPaddingValues()
    // Only for the layout: every composition may write new ones, so reading them there would never end.
    val currentInsets by rememberUpdatedState(insets)
    // Room so the delete button never covers the last row; eased like everything else.
    val fabRoom by animateDpAsState(if (state.hasSelection) 88.dp else 8.dp, label = "fabRoom")
    val navigationBars by rememberUpdatedState(WindowInsets.navigationBars)
    val topPad by rememberUpdatedState(insets.calculateTopPadding() + topBarHeight + 8.dp)
    fun bottomPad(keyboard: Float) =
        maxOf(navigationBars.getBottom(density).toFloat(), keyboard) + with(density) { fabRoom.toPx() }

    val follower = remember(listState, density) {
        KeyboardFollower(listState, top = { with(density) { topPad.toPx() } }, bottom = { bottomPad(keyboardBottom().toFloat()) })
    }
    LaunchedEffect(follower) { follower.run() }

    // The list keeps a focused row that is out of view right above the others. From there it must not slide over
    // them to its place.
    var showingRow by remember { mutableStateOf(false) }

    /** Scrolls to a row that is out of view, and might not even be composed. */
    suspend fun showRow(id: Long) {
        val index = state.rows.indexOfFirst { it.key == id }
        if (index < 0 || listState.layoutInfo.visibleItemsInfo.any { it.index == index }) return
        follower.key = null
        // Rows below come in at the bottom, right above the keyboard.
        val room = listState.layoutInfo.viewportSize.height - bottomPad(keyboardBottom().toFloat()) - with(density) { topPad.toPx() + 72.dp.toPx() }
        val below = index > listState.firstVisibleItemIndex
        showingRow = true
        try {
            listState.animateScrollToItem(index, if (below) -room.roundToInt().coerceAtLeast(0) else 0)
        } finally {
            showingRow = false
        }
    }

    /** The row whose text field has focus. */
    var focusedKey by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(focusedKey, follower) {
        val entry = state.rows.firstOrNull { it.key == focusedKey }?.entry ?: return@LaunchedEffect
        // Scrolled away and typing again: back to the row, unless a finger takes over.
        snapshotFlow { entry.text.text.toString() }.drop(1).collect {
            // Editing is about to move on to another row.
            if (state.pendingFocusId != null) return@collect
            val shown = launch {
                listState.stopScroll()
                showRow(entry.id)
            }
            shown.join()
            if (!shown.isCancelled) follower.key = focusedKey
        }
    }

    // Back ends editing, also in the moment before the keyboard is there to handle it.
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = focusedKey != null,
        onBackCompleted = { focusManager.clearFocus() },
    )

    // Caret follows the soft keyboard: however it gets hidden (back gesture, its own button,
    // dragged away), editing ends — unless typing happens on a hardware keyboard.
    LaunchedEffect(Unit) {
        var last = 0
        // The row that the keyboard belonged to when it started to go.
        var left: Long? = null
        snapshotFlow { keyboardBottom() }.collectLatest { bottom ->
            if (bottom > last) left = null else if (bottom < last && left == null) left = focusedKey
            last = bottom
            if (bottom == 0 && left != null) {
                // Android reports no keyboard for a moment when one that was dragged is back in place.
                // And if the user goes to another row, that one is waiting for the keyboard.
                val moved = withTimeoutOrNull(HiddenMillis) { snapshotFlow { focusedKey }.first { it != left } }
                if (moved == null && focusedKey == left && !physicalKeyboard) focusManager.clearFocus()
            }
        }
    }

    // Back can hide the keyboard before any of it was to be seen.
    LaunchedEffect(focusedKey) {
        if (focusedKey == null) return@LaunchedEffect
        delay(KeyboardMillis)
        if (keyboardBottom() == 0 && !physicalKeyboard) focusManager.clearFocus()
    }

    // Pulling the list down ends editing, scrolling further down does not. With the soft keyboard
    // open the finger drives the keyboard (see keyboardNestedScroll); pulled down by half it will
    // hide on release, which is signalled with a haptic tick. Released before that, it springs
    // back — keyboard and caret stay. Once it does hide, the watcher above ends editing.
    LaunchedEffect(listState) {
        var dragging = false
        var willHide = false
        launch {
            snapshotFlow { keyboardBottom() }.collect { bottom ->
                if (!dragging) {
                    keyboardHeight = bottom
                    return@collect
                }
                if (!scrollingWithKeyboard || keyboardHeight == 0) return@collect
                val hide = bottom < keyboardHeight * HideFraction
                if (hide != willHide) {
                    haptics.performHapticFeedback(
                        if (hide) HapticFeedbackType.GestureThresholdActivate else HapticFeedbackType.SegmentTick,
                    )
                    willHide = hide
                }
            }
        }
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    dragging = true
                    launch { heldPad.snapTo(keyboardBottom().toFloat()) }
                    willHide = false
                    scrollingWithKeyboard = keyboardHeight > 0 && scrollDragsKeyboard
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    dragging = false
                    scrollingWithKeyboard = false
                    launch { heldPad.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                }
            }
        }
    }

    // A row that should receive focus might be scrolled out (e.g. hidden by the keyboard and
    // therefore not composed). Bring it in first; the row requests focus once it's composed.
    LaunchedEffect(state.pendingFocusId) {
        showRow(state.pendingFocusId ?: return@LaunchedEffect)
    }

    // The list always fills the screen; the keyboard is a bottom content margin (keyboardPad),
    // so rows stay visible behind a retracting keyboard and the viewport never resizes.
    Box(modifier.fillMaxSize()) {
        // Read during the layout, so that the end of the list moves in the same frame as the keyboard.
        val contentPadding = remember(density) {
            object : PaddingValues {
                override fun calculateLeftPadding(layoutDirection: LayoutDirection) = currentInsets.calculateLeftPadding(layoutDirection)
                override fun calculateRightPadding(layoutDirection: LayoutDirection) = currentInsets.calculateRightPadding(layoutDirection)
                override fun calculateTopPadding() = topPad
                override fun calculateBottomPadding() = with(density) { bottomPad(keyboardPad()).toDp() }
            }
        }
        // Where the finger can't drag the keyboard: none is open yet, or the platform has no way.
        val endEditing = remember(density, follower) {
            object : NestedScrollConnection {
                private var pulled = 0f

                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    // Whoever scrolls, by finger or by wheel, may leave the row behind.
                    follower.key = null
                    pulled = (pulled + available.y).coerceAtLeast(0f)
                    val dragged = scrollDragsKeyboard && keyboardBottom() > 0
                    if (!dragged && pulled > with(density) { 16.dp.toPx() }) focusManager.clearFocus()
                    return Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    pulled = 0f
                    return Velocity.Zero
                }
            }
        }
        // The follower alone decides where to scroll: two of them would pull against each other.
        val bringSpec = remember {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringSpec) {
            LazyColumn(
                state = listState,
                contentPadding = contentPadding,
                modifier = with(follower) { Modifier.follow() }
                    .fillMaxSize()
                    .keyboardNestedScroll()
                    .nestedScroll(endEditing)
                    // Tapping empty space below the list ends editing. Not `clickable`: for that, a
                    // drag which the list has no use for is a click as well.
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                            if ((up.position - down.position).getDistance() < viewConfiguration.touchSlop) focusManager.clearFocus()
                        }
                    },
            ) {
                items(state.rows, key = { it.key }) { row ->
                    val dragging = row.key == dragDrop.draggingKey
                    val settling = row.key == dragDrop.settlingKey
                    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "lift")
                    val background by animateColorAsState(
                        if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        label = "liftColor",
                    )
                    Box(
                        Modifier
                            .testTag(rowTag(row.key))
                            .zIndex(if (dragging || settling || elevation > 0.dp) 1f else 0f)
                            .then(
                                when {
                                    dragging -> Modifier.offset { IntOffset(0, dragDrop.draggingOffset.roundToInt()) }
                                    settling -> Modifier.offset { IntOffset(0, dragDrop.settlingOffset.value.roundToInt()) }
                                    showingRow -> Modifier.animateItem(placementSpec = null)
                                    else -> Modifier.animateItem()
                                },
                            )
                            // Spacing between groups lives below each group's "new item" row.
                            .padding(bottom = if (row.draft && row.entry is Item) 16.dp else 0.dp),
                    ) {
                        // The card that a dragged row becomes.
                        Box(
                            Modifier
                                .matchParentSize()
                                .padding(horizontal = RowMargin)
                                .shadow(elevation, RowShape)
                                .clip(RowShape)
                                .background(background),
                        )
                        EntryRow(row.entry, row.draft, state, dragDrop, focusManager) { focused ->
                            if (focused) focusedKey = row.key else if (focusedKey == row.key) focusedKey = null
                            follower.key = focusedKey
                        }
                    }
                }
            }

        }

        AnimatedVisibility(
            visible = state.hasSelection,
            // Rises from (and sinks back to) the bottom edge — or the top of the keyboard.
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp),
        ) {
            val count = state.deletionCount
            ExtendedFloatingActionButton(
                onClick = {
                    focusManager.clearFocus()
                    if (state.checkedGroups.isNotEmpty()) confirmDelete = true else state.deleteChecked()
                },
                icon = { TrashIcon(MaterialTheme.colorScheme.onErrorContainer) },
                text = { Text(if (count > 0) schmaehString(Res.string.delete_count, count) else schmaehString(Res.string.delete)) },
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }

    if (confirmDelete) {
        val groups = state.checkedGroups
        val unnamed = schmaehString(Res.string.unnamed_group)
        val names = groups.map { schmaehString(Res.string.quoted_group, it.text.text.toString().ifBlank { unnamed }) }
            .joinToString()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(
                    if (groups.size == 1) schmaehString(Res.string.delete_group_title)
                    else schmaehString(Res.string.delete_groups_title, groups.size),
                ) },
            text = { Text(schmaehString(Res.string.delete_groups_text, names), Modifier.hiddenInReplays()) },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteChecked()
                    confirmDelete = false
                }) { Text(schmaehString(Res.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(schmaehString(Res.string.cancel)) }
            },
        )
    }
}

@Composable
private fun itemStyle() = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface)

@Composable
private fun groupStyle() = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.primary)

/**
 * One row for every kind of entry, including drafts. Keeping a single structure matters: when a
 * draft is promoted to a real entry, the text field stays the same node, so focus and the IME
 * session survive and the keyboard does not flicker.
 *
 * Layout: [checkbox] [text … rest] [drag handle]
 *  - checkbox: toggle, everywhere from the edge of the screen to the text
 *  - text (+8dp): edit inline
 *  - everything else: tap = toggle (item) / jump to "new item" (group), long-press = reorder
 *  - handle: drag immediately
 */
@Composable
private fun EntryRow(
    entry: Entry,
    draft: Boolean,
    state: ShoppingListState,
    dragDrop: DragDropState,
    focusManager: FocusManager,
    onFocusChange: (Boolean) -> Unit,
) {
    val isGroup = entry is Group
    val focusRequester = remember { FocusRequester() }
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    var hadFocus by remember { mutableStateOf(false) }

    LaunchedEffect(state.pendingFocusId) {
        if (state.pendingFocusId == entry.id) {
            runCatching { focusRequester.requestFocus() }
            state.pendingFocusId = null
        }
    }
    if (draft) {
        LaunchedEffect(entry) {
            snapshotFlow { entry.text.text.isNotBlank() }.first { it }
            state.promote(entry)
        }
    }

    val checkState = when {
        entry.checked -> ToggleableState.On
        // Every item ticked still isn't "the group": that stays indeterminate.
        entry is Group && state.itemsOf(entry).any { it.checked } -> ToggleableState.Indeterminate
        else -> ToggleableState.Off
    }
    val toggle: () -> Unit = {
        focusManager.clearFocus()
        when (entry) {
            is Item -> state.toggleItem(entry)
            is Group -> state.toggleGroup(entry)
        }
    }

    val baseStyle = if (isGroup) groupStyle() else itemStyle()
    val style = if (!draft && entry.checked) {
        baseStyle.copy(
            color = baseStyle.color.copy(alpha = 0.5f),
            textDecoration = if (isGroup) null else TextDecoration.LineThrough,
        )
    } else {
        baseStyle
    }

    val startDrag = {
        focusManager.clearFocus()
        dragDrop.onDragStart(entry.id)
    }

    Box(Modifier.fillMaxWidth()) {
        if (!draft) {
            // Background touch layer. Siblings in front (checkbox, text, handle) get first pick;
            // every touch they don't claim lands here, with a ripple across the whole row.
            var press by remember { mutableStateOf<PressInteraction.Press?>(null) }
            Spacer(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = RowMargin)
                    .clip(RowShape)
                    .indication(interaction, ripple())
                    .pointerInput(entry.id) {
                        detectTapGestures(
                            // The ripple waits a moment: a touch that turns into a scroll right
                            // away never shows one. A tap released earlier still gets it.
                            onPress = { offset ->
                                val p = PressInteraction.Press(offset)
                                coroutineScope {
                                    var shown = false
                                    val delayed = launch {
                                        delay(RippleDelayMillis)
                                        shown = true
                                        press = p
                                        interaction.emit(p)
                                    }
                                    val released = tryAwaitRelease()
                                    delayed.cancel()
                                    when {
                                        press === p -> {
                                            interaction.emit(if (released) PressInteraction.Release(p) else PressInteraction.Cancel(p))
                                            press = null
                                        }
                                        released && !shown -> {
                                            interaction.emit(p)
                                            interaction.emit(PressInteraction.Release(p))
                                        }
                                    }
                                }
                            },
                            onLongPress = { /* reordering, handled below */ },
                            onTap = {
                                if (entry is Group) state.focusNewItem(entry) else toggle()
                            },
                        )
                    }
                    .pointerInput(entry.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                press?.let { interaction.tryEmit(PressInteraction.Cancel(it)) }
                                press = null
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                startDrag()
                            },
                            onDragEnd = dragDrop::onDragEnd,
                            onDragCancel = dragDrop::onDragEnd,
                            onDrag = { change, amount ->
                                change.consume()
                                dragDrop.onDrag(amount.y)
                            },
                        )
                    },
            )
        }

        // As high as the row and up to the edge of the screen, so that no tap misses the checkbox.
        Box(Modifier.matchParentSize()) {
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .width(RowMargin + SlotSize)
                    .fillMaxHeight()
                    .then(
                        if (draft) {
                            // A click must not take the focus away from the text for a moment.
                            Modifier.focusProperties { canFocus = false }.clickable(press, indication = null) { runCatching { focusRequester.requestFocus() } }
                        } else {
                            Modifier.triStateToggleable(checkState, press, indication = null, role = Role.Checkbox, onClick = toggle)
                        },
                    )
                    .padding(start = RowMargin)
                    .wrapContentHeight()
                    .size(SlotSize)
                    .indication(press, ripple(bounded = false, radius = 20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (draft) PlusIcon(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                else TriStateCheckbox(checkState, onClick = null)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = RowMargin)) {
            Spacer(Modifier.size(SlotSize))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                InlineTextField(
                    state = entry.text,
                    style = style,
                    hint = when {
                        draft && isGroup -> schmaehString(Res.string.add_group)
                        draft -> schmaehString(Res.string.add_item)
                        isGroup -> schmaehString(Res.string.group_name)
                        else -> schmaehString(Res.string.item)
                    },
                    onEnter = { if (!state.focusNext(entry)) focusManager.clearFocus() },
                    modifier = Modifier
                        .hiddenInReplays()
                        // Drafts have nothing to toggle, so the whole row edits.
                        .then(if (draft) Modifier.fillMaxWidth() else Modifier)
                        .focusRequester(focusRequester)
                        .onFocusChanged {
                            if (it.isFocused != hadFocus) onFocusChange(it.isFocused)
                            if (it.isFocused) {
                                hadFocus = true
                            } else if (hadFocus) {
                                hadFocus = false
                                // Clearing the text and leaving the field deletes the entry.
                                if (!state.isDraft(entry.id) && entry.text.text.isBlank()) state.remove(entry)
                            }
                        },
                )
            }

            Box(
                Modifier
                    .size(SlotSize)
                    .then(
                        if (draft) Modifier else Modifier.pointerInput(entry.id) {
                            detectDragGestures(
                                onDragStart = { startDrag() },
                                onDragEnd = dragDrop::onDragEnd,
                                onDragCancel = dragDrop::onDragEnd,
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragDrop.onDrag(amount.y)
                                },
                            )
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (!draft) DragHandle(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            }
        }
    }
}

/**
 * Undecorated single-line text field, sized to its text (+8dp of extra touch area at the end)
 * so that taps after the text can be used for something else. Shows a faded hint when empty.
 */
@Composable
private fun InlineTextField(
    state: TextFieldState,
    style: TextStyle,
    hint: String,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        state = state,
        textStyle = style,
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        // Always "Next" — changing the IME action on a focused field restarts the input session.
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Next,
        ),
        onKeyboardAction = { onEnter() },
        decorator = TextFieldDecorator { inner ->
            Box(Modifier.padding(top = 12.dp, bottom = 12.dp, end = 8.dp)) {
                if (state.text.isEmpty()) {
                    Text(hint, style = style.copy(color = style.color.copy(alpha = 0.4f)))
                }
                inner()
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun DragHandle(color: Color) {
    Canvas(Modifier.size(16.dp, 12.dp)) {
        val stroke = 2.dp.toPx()
        for (i in 0..2) {
            val y = stroke / 2 + i * (size.height - stroke) / 2
            drawLine(color, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun PlusIcon(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val stroke = 2.dp.toPx()
        val c = size.width / 2
        drawLine(color, Offset(c, 0f), Offset(c, size.height), stroke, StrokeCap.Round)
        drawLine(color, Offset(0f, c), Offset(size.width, c), stroke, StrokeCap.Round)
    }
}

@Composable
private fun TrashIcon(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val s = 2.dp.toPx()
        val w = size.width
        val h = size.height
        // lid + handle
        drawLine(color, Offset(w * 0.1f, h * 0.2f), Offset(w * 0.9f, h * 0.2f), s, StrokeCap.Round)
        drawLine(color, Offset(w * 0.38f, h * 0.06f), Offset(w * 0.62f, h * 0.06f), s, StrokeCap.Round)
        // bin
        drawRoundRect(
            color,
            topLeft = Offset(w * 0.2f, h * 0.3f),
            size = Size(w * 0.6f, h * 0.64f),
            cornerRadius = CornerRadius(s, s),
            style = Stroke(s),
        )
    }
}

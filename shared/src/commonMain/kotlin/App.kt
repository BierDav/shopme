package at.quickme.shopme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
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
            Translated(platform.translations) { ShopmeNavigation(platform) }
        }
    }
}

private val SlotSize = 48.dp

/** The keyboard hides on release once less than this fraction of it is still showing. */
internal const val HideFraction = 0.5f
/** Releases faster than this (px/s) are flicks and decide the direction themselves. */
internal const val FlickVelocity = 1500f
private val RowShape = RoundedCornerShape(12.dp)

/** Like Android's tap timeout: how long a touch must stay put before it shows a ripple. */
private const val RippleDelayMillis = 100L

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShoppingList(state: ShoppingListState, modifier: Modifier = Modifier, topBarHeight: Dp = 0.dp) {
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val physicalKeyboard by rememberUpdatedState(hasPhysicalKeyboard())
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


    // Space the keyboard takes at the bottom of the list. It grows in sync with the keyboard,
    // but never shrinks while a finger is on the list: if the list is scrolled to its end, a
    // shrinking margin would pull the content down under the finger. Once released, it eases out.
    var fingerOnList by remember { mutableStateOf(false) }
    val keyboardPad = remember { Animatable(0f) }
    LaunchedEffect(ime, density) {
        var held = false
        snapshotFlow { ime.getBottom(density).toFloat() to fingerOnList }.collectLatest { (bottom, hold) ->
            when {
                bottom >= keyboardPad.value -> { held = false; keyboardPad.snapTo(bottom) }
                hold -> held = true
                held -> { keyboardPad.animateTo(bottom, spring(stiffness = Spring.StiffnessMediumLow)); held = false }
                else -> keyboardPad.snapTo(bottom)
            }
        }
    }

    // The row whose text field has focus, and whether the user has scrolled since it got it.
    var focusedKey by remember { mutableStateOf<Long?>(null) }
    var scrolledSinceFocus by remember { mutableStateOf(false) }
    val rowRequesters = remember { mutableMapOf<Long, BringIntoViewRequester>() }

    // Caret follows the soft keyboard: however it gets hidden (back gesture, its own button,
    // dragged away), editing ends — unless typing happens on a hardware keyboard.
    LaunchedEffect(ime, density) {
        var wasVisible = false
        snapshotFlow { ime.getBottom(density) > 0 }.collect { visible ->
            if (wasVisible && !visible && !physicalKeyboard) focusManager.clearFocus()
            wasVisible = visible
        }
    }

    // Scrolling ends editing. With the soft keyboard open the scroll drives the keyboard
    // (see keyboardNestedScroll); pulled down by half it will hide on release, which is
    // signalled with a haptic tick. Released before that, it springs back — keyboard and caret
    // stay. Once it does hide, the watcher above ends editing.
    LaunchedEffect(listState, ime, density) {
        var dragging = false
        var willHide = false
        launch {
            snapshotFlow { ime.getBottom(density) }.collect { bottom ->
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
                    fingerOnList = true
                    scrolledSinceFocus = true
                    willHide = false
                    scrollingWithKeyboard = keyboardHeight > 0
                    if (!scrollingWithKeyboard) focusManager.clearFocus()
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    dragging = false
                    fingerOnList = false
                    scrollingWithKeyboard = false
                }
            }
        }
    }

    // A row that should receive focus might be scrolled out (e.g. hidden by the keyboard and
    // therefore not composed). Bring it in first; the row requests focus once it's composed.
    LaunchedEffect(state.pendingFocusId) {
        val id = state.pendingFocusId ?: return@LaunchedEffect
        val index = state.rows.indexOfFirst { it.key == id }
        if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.animateScrollToItem(index)
        }
    }

    // A text field only scrolls its caret line into view. Show the whole row card (including the
    // gap below it) instead — on focus and while the keyboard opens and shrinks the viewport.
    // Once the user scrolls on their own, leave the scroll position alone.
    LaunchedEffect(focusedKey, ime, density) {
        val key = focusedKey ?: return@LaunchedEffect
        scrolledSinceFocus = false
        snapshotFlow { keyboardPad.value }.collect {
            if (!scrolledSinceFocus) launch { rowRequesters[key]?.bringIntoView() }
        }
    }

    // The list always fills the screen; the keyboard is a bottom content margin (keyboardPad),
    // so rows stay visible behind a retracting keyboard and the viewport never resizes.
    Box(modifier.fillMaxSize()) {
        val insets = WindowInsets.safeDrawing.exclude(WindowInsets.ime).asPaddingValues()
        val layoutDirection = LocalLayoutDirection.current
        // Room so the delete button never covers the last row; eased like everything else.
        val fabRoom by animateDpAsState(if (state.hasSelection) 88.dp else 8.dp, label = "fabRoom")
        val navBottom = WindowInsets.navigationBars.getBottom(density).toFloat()
        val topPad = insets.calculateTopPadding() + topBarHeight + 8.dp
        val bottomPad = with(density) { maxOf(navBottom, keyboardPad.value).toDp() } + fabRoom
        val topPx by rememberUpdatedState(with(density) { topPad.toPx() })
        val navAndFabPx by rememberUpdatedState(navBottom to with(density) { fabRoom.toPx() })
        // Content padding counts as "visible" for bring-into-view; it shouldn't, since the
        // keyboard (or the status bar) covers it. The keyboard part is read live: requests are
        // made (and their animation re-targeted) every frame while the keyboard moves, before
        // the list has recomposed with the new padding.
        val bringSpec = remember {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val leading = offset - topPx
                    val (nav, fab) = navAndFabPx
                    val bottomPx = maxOf(nav, keyboardPad.value) + fab
                    val trailing = offset + size - (containerSize - bottomPx)
                    return when {
                        leading >= 0 && trailing <= 0 -> 0f
                        leading < 0 && trailing > 0 -> 0f
                        abs(leading) < abs(trailing) -> leading
                        else -> trailing
                    }
                }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides bringSpec) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(
                    start = insets.calculateStartPadding(layoutDirection),
                    end = insets.calculateEndPadding(layoutDirection),
                    top = topPad,
                    bottom = bottomPad,
                ),
                modifier = Modifier
                    .fillMaxSize()
                        .keyboardNestedScroll()
                    // Mouse wheel / trackpad scrolling ends editing, too.
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Scroll) focusManager.clearFocus()
                            }
                        }
                    }
                    // Tapping empty space below the list ends editing.
                    .clickable(remember { MutableInteractionSource() }, indication = null) {
                        focusManager.clearFocus()
                    },
            ) {
                items(state.rows, key = { it.key }) { row ->
                    val dragging = row.key == dragDrop.draggingKey
                    val settling = row.key == dragDrop.settlingKey
                    val elevation by animateDpAsState(if (dragging) 8.dp else 0.dp, label = "lift")
                    val requester = remember { BringIntoViewRequester() }
                    DisposableEffect(row.key) {
                        rowRequesters[row.key] = requester
                        onDispose { if (rowRequesters[row.key] === requester) rowRequesters.remove(row.key) }
                    }
                    val background by animateColorAsState(
                        if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        label = "liftColor",
                    )
                    Box(
                        Modifier
                            .zIndex(if (dragging || settling || elevation > 0.dp) 1f else 0f)
                            .then(
                                when {
                                    dragging -> Modifier.offset { IntOffset(0, dragDrop.draggingOffset.roundToInt()) }
                                    settling -> Modifier.offset { IntOffset(0, dragDrop.settlingOffset.value.roundToInt()) }
                                    else -> Modifier.animateItem()
                                },
                            )
                            .bringIntoViewRequester(requester)
                            // Spacing between groups lives below each group's "new item" row.
                            .padding(
                                start = 8.dp,
                                end = 8.dp,
                                bottom = if (row.draft && row.entry is Item) 16.dp else 0.dp,
                            )
                            .shadow(elevation, RowShape)
                            .clip(RowShape)
                            .background(background),
                    ) {
                        EntryRow(row.entry, row.draft, state, dragDrop, focusManager) { focused ->
                            if (focused) focusedKey = row.key else if (focusedKey == row.key) focusedKey = null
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
private fun groupStyle() = MaterialTheme.typography.titleLarge.copy(
    fontWeight = FontWeight.SemiBold,
    color = MaterialTheme.colorScheme.primary,
)

/**
 * One row for every kind of entry, including drafts. Keeping a single structure matters: when a
 * draft is promoted to a real entry, the text field stays the same node, so focus and the IME
 * session survive and the keyboard does not flicker.
 *
 * Layout: [checkbox] [text … rest] [drag handle]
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

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(Modifier.size(SlotSize), contentAlignment = Alignment.Center) {
                when {
                    draft -> Box(
                        Modifier
                            .size(SlotSize)
                            .clickable(remember { MutableInteractionSource() }, indication = null) {
                                runCatching { focusRequester.requestFocus() }
                            },
                        contentAlignment = Alignment.Center,
                    ) { PlusIcon(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)) }
                    isGroup -> TriStateCheckbox(checkState, onClick = toggle)
                    else -> Checkbox(entry.checked, onCheckedChange = { toggle() })
                }
            }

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

package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Lets a finger that pulls the list down drag the soft keyboard along, where supported. Scrolling further down the
 * list leaves the keyboard open.
 */
expect fun Modifier.keyboardNestedScroll(): Modifier

/** True if one can type without a soft keyboard that takes up space: then the caret stays without it. */
@Composable
expect fun hasPhysicalKeyboard(): Boolean

/** Whether [keyboardNestedScroll] works here. Otherwise pulling the list down closes the keyboard right away. */
expect val scrollDragsKeyboard: Boolean

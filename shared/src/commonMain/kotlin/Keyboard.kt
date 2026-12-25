package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Lets a scroll gesture drag the soft keyboard along with the finger, where supported. */
expect fun Modifier.keyboardNestedScroll(): Modifier

/** True if text input comes from a hardware keyboard (then the caret stays without a soft keyboard). */
@Composable
expect fun hasPhysicalKeyboard(): Boolean

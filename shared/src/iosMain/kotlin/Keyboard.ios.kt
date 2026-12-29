package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import platform.GameController.GCKeyboard

actual fun Modifier.keyboardNestedScroll(): Modifier = this

actual val scrollDragsKeyboard = false

@Composable
actual fun hasPhysicalKeyboard(): Boolean = GCKeyboard.coalescedKeyboard != null

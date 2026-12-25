package at.quickme.shopme

import androidx.compose.runtime.Composable

/** Only debug builds take code from the computer. */
@Composable
internal fun HotReload(content: @Composable () -> Unit) = content()

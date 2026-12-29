package at.quickme.shopme

import androidx.compose.ui.Modifier

/**
 * Hides this in the recordings of the screen that the phones send to Sentry. For everything that belongs to the user,
 * such as the entries of the list.
 */
expect fun Modifier.hiddenInReplays(): Modifier

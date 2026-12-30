package at.quickme.shopme

import androidx.compose.ui.Modifier
import io.sentry.android.replay.sentryReplayMask

/** Mask QR pixels as well as text. */
actual fun Modifier.hiddenInReplays(): Modifier = sentryReplayMask()

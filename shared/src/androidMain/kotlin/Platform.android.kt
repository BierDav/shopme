package at.quickme.shopme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import at.quickme.shopme.passkey.AndroidPasskeys
import java.io.File
import io.github.bierdav.schmaeh.defaultStorage

@Composable
actual fun rememberPlatform(): Platform {
    val context = LocalContext.current
    return remember(context) {
        val activity = context.findActivity()
        Platform(
            dataDirectory = File(context.filesDir, "rocky").absolutePath,
            // Credential Manager shows its sheets over an activity.
            passkeys = AndroidPasskeys(activity),
            translations = defaultStorage(context),
        )
    }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("shopme must run inside an activity")
}

// Compose already ends all animations at once then.
actual fun reduceMotion() = false

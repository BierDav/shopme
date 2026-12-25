package at.quickme.shopme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import at.quickme.shopme.passkey.AndroidPasskeys
import java.io.File

@Composable
actual fun rememberPlatform(): Platform {
    val context = LocalContext.current
    return remember(context) {
        val activity = context.findActivity()
        Platform(
            dataDirectory = File(context.filesDir, "rocky").absolutePath,
            // Credential Manager shows its sheets over an activity.
            passkeys = AndroidPasskeys(activity),
        )
    }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("shopme must run inside an activity")
}

package at.quickme.shopme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.bierdav.schmaeh.defaultStorage
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

val Context.shopmeDirectory: String get() = File(filesDir, "rocky").absolutePath

@Composable
actual fun rememberPlatform(): Platform {
    val context = LocalContext.current
    return remember(context) {
        val activity = context.findActivity()
        Platform(
            dataDirectory = context.shopmeDirectory,
            scanQr = { activity.scanCode() },
            translations = defaultStorage(context),
        )
    }
}

/** Google Play services owns the camera and returns just the scanned QR payload. */
private suspend fun Activity.scanCode(): String? = suspendCancellableCoroutine { result ->
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .enableAutoZoom()
        .build()
    GmsBarcodeScanning.getClient(this, options).startScan()
        .addOnSuccessListener { result.resume(it.rawValue.orEmpty()) }
        .addOnCanceledListener { result.resume(null) }
        .addOnFailureListener { result.resumeWithException(it) }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("shopme must run inside an activity")
}

// Compose already ends all animations at once then.
actual fun reduceMotion() = false

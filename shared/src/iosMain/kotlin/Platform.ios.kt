package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.bierdav.schmaeh.defaultStorage
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

val LocalQrScanner = staticCompositionLocalOf<((String?) -> Unit) -> Unit> { error("Missing QR scanner") }

@Composable
actual fun rememberPlatform(): Platform {
    val scan = LocalQrScanner.current
    return remember(scan) {
        val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
            .first() as String
        Platform(
            "$support/rocky",
            scanQr = { suspendCancellableCoroutine { result -> scan { result.resume(it) } } },
            translations = defaultStorage("shopme"),
        )
    }
}

actual fun reduceMotion() = UIAccessibilityIsReduceMotionEnabled()

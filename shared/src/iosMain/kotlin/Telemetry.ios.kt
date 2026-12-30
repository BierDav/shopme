package at.quickme.shopme

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.uikit.LocalUIViewController
import cocoapods.Sentry.SentrySDK
import cocoapods.Sentry.replay
import io.sentry.kotlin.multiplatform.Sentry
import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.UIKit.UIView
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSEC_PER_SEC
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** Sends crashes and recordings of the screen to Sentry. */
fun startSentry() = sentry

private val dsn = (NSBundle.mainBundle.objectForInfoDictionaryKey("ShopmeSentryDSN") as? String).orEmpty().trim()

@OptIn(ExperimentalNativeApi::class)
private val sentry by lazy {
    if (dsn.isEmpty()) return@lazy Unit
    Sentry.init {
        it.dsn = dsn
        it.environment = if (kotlin.native.Platform.isDebugBinary) "development" else "production"
        // Sentry records nothing without a release, and this SDK doesn't name one.
        val app = NSBundle.mainBundle
        it.release = app.bundleIdentifier + "@" + app.objectForInfoDictionaryKey("CFBundleShortVersionString")
        it.sessionReplay.sessionSampleRate = 1.0
        it.sessionReplay.onErrorSampleRate = 1.0
        // An error of a server is not a crash.
        it.enableCaptureFailedRequests = false
        // Otherwise a crash in Kotlin arrives as a C++ exception without its message.
        it.enableUnhandledCppExceptionMonitoring = false
    }
}

/**
 * Sentry only knows the texts of UIKit, and Compose draws its own. So this puts an invisible view in front of the
 * text, which Sentry covers in its recordings.
 */
@OptIn(ExperimentalForeignApi::class)
actual fun Modifier.hiddenInReplays(): Modifier = if (dsn.isEmpty()) this else composed {
    val root = LocalUIViewController.current.view
    val density = LocalDensity.current.density
    val cover = remember { UIView().apply { userInteractionEnabled = false } }
    DisposableEffect(root, cover) {
        root.addSubview(cover)
        SentrySDK.replay().maskView(cover)
        onDispose {
            // A dialog or a screen fades out after it left the composition, and its texts would show without the cover.
            dispatch_after(dispatch_time(DISPATCH_TIME_NOW, NSEC_PER_SEC.toLong()), dispatch_get_main_queue()) {
                cover.removeFromSuperview()
            }
        }
    }
    onGloballyPositioned {
        val bounds = it.boundsInWindow()
        cover.setFrame(
            CGRectMake(
                (bounds.left / density).toDouble(),
                (bounds.top / density).toDouble(),
                (bounds.width / density).toDouble(),
                (bounds.height / density).toDouble(),
            ),
        )
    }
}

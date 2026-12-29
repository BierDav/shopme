package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import at.quickme.shopme.passkey.IosPasskeys
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import io.github.bierdav.schmaeh.defaultStorage

@Composable
actual fun rememberPlatform(): Platform = remember {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .first() as String
    Platform("$support/rocky", IosPasskeys(), defaultStorage("shopme"))
}

actual fun reduceMotion() = UIAccessibilityIsReduceMotionEnabled()

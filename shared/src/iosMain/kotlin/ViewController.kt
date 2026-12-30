package at.quickme.shopme

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.uikit.ComposeUIViewControllerConfiguration
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController

fun ViewController(scanQr: ((String?) -> Unit) -> Unit) =
    ComposeUIViewController(configure = { configureShopme() }) {
        CompositionLocalProvider(LocalQrScanner provides scanQr) { App() }
    }.also { startSentry() }

/** The list makes room for the keyboard by itself. By default, Compose would also move the whole screen up. */
fun ComposeUIViewControllerConfiguration.configureShopme() {
    onFocusBehavior = OnFocusBehavior.DoNothing
}

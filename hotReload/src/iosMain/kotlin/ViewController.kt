package at.quickme.shopme.hotreload

import androidx.compose.runtime.CompositionLocalProvider
import at.quickme.shopme.LocalQrScanner
import androidx.compose.ui.window.ComposeUIViewController
import at.quickme.shopme.App
import at.quickme.shopme.configureShopme
import at.quickme.shopme.startSentry

/** Swift calls it like the one in `shared`, which release builds use. */
fun ViewController(scanQr: ((String?) -> Unit) -> Unit) =
    ComposeUIViewController(configure = { configureShopme() }) {
        CompositionLocalProvider(LocalQrScanner provides scanQr) { HotReload { App() } }
    }.also { startSentry() }

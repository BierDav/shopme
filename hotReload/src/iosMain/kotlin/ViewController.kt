package at.quickme.shopme.hotreload

import androidx.compose.ui.window.ComposeUIViewController
import at.quickme.shopme.App
import at.quickme.shopme.configureShopme
import at.quickme.shopme.startSentry

/** Swift calls it like the one in `shared`, which release builds use. */
fun ViewController() = 
    ComposeUIViewController(configure = { configureShopme() }) { HotReload { App() } }.also { startSentry() }

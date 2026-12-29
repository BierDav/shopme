package at.quickme.shopme

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.sentry.Sentry

private const val SENTRY_DSN = "https://68829b161ff0fae5c10f31df3189dd61@sentry.quickme.at/79"

fun main() {
    Sentry.init {
        it.dsn = SENTRY_DSN
        // Only a packaged app knows its version.
        it.environment = if (System.getProperty("jpackage.app-version") == null) "development" else "production"
    }
    application {
        val icon = remember { Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")!!.use(::loadImageBitmap) }
        Window(onCloseRequest = ::exitApplication, title = "Shopme", icon = BitmapPainter(icon)) {
            App()
        }
    }
}

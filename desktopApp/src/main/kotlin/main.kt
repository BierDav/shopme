package at.quickme.shopme

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import io.sentry.Sentry

fun main() {
    val dsn = System.getenv("SHOPME_DESKTOP_DSN").orEmpty().trim()
    if (dsn.isNotEmpty()) Sentry.init {
        it.dsn = dsn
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

package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.github.bierdav.schmaeh.defaultStorage
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * The data directory is `-Dshopme.data=…` or `SHOPME_DATA_DIR` if set, so several instances can
 * run side by side, e.g. to try linking.
 */
@Composable
actual fun rememberPlatform(): Platform = remember {
    val configured = System.getProperty("shopme.data") ?: System.getenv("SHOPME_DATA_DIR")
    val directory = configured?.let(::File) ?: File(defaultDataRoot(), "rocky")
    Platform(directory.absolutePath, ::scanImage, defaultStorage("shopme"), scanImage = true)
}

private fun defaultDataRoot(): File {
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    return when {
        os.contains("mac") -> File(home, "Library/Application Support/shopme")
        os.contains("windows") -> File(System.getenv("APPDATA") ?: home, "shopme")
        else -> File(System.getenv("XDG_DATA_HOME") ?: "$home/.local/share", "shopme")
    }
}

actual fun reduceMotion() = false

/** A screenshot or photo of the invitation works on a computer without a camera. */
private suspend fun scanImage(): String? {
    // FileDialog runs a nested AWT event loop. Let Compose finish dispatching
    // the click before starting it, or release events re-enter the coroutine.
    val file = suspendCancellableCoroutine<File?> { result ->
        EventQueue.invokeLater {
            if (!result.isActive) return@invokeLater
            result.resumeWith(runCatching {
                val dialog = FileDialog(null as Frame?, "Shopme", FileDialog.LOAD)
                result.invokeOnCancellation { EventQueue.invokeLater { dialog.dispose() } }
                try {
                    dialog.isVisible = true
                    dialog.files.firstOrNull()
                } finally {
                    dialog.dispose()
                }
            })
        }
    } ?: return null
    return withContext(Dispatchers.IO) { decodeQr(ImageIO.read(file) ?: error("No image")) }
}

internal fun decodeQr(image: BufferedImage): String {
    val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
    val source = RGBLuminanceSource(image.width, image.height, pixels)
    return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
}

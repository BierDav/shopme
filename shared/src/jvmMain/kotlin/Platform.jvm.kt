package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File
import io.github.bierdav.schmaeh.defaultStorage

/**
 * Desktop has no passkey API the JVM can reach, so the recovery phrase (the same 32-byte
 * secret a passkey yields) stands in for it.
 *
 * The data directory is `-Dshopme.data=…` or `SHOPME_DATA_DIR` if set, so several instances can
 * run side by side, e.g. to try linking.
 */
@Composable
actual fun rememberPlatform(): Platform = remember {
    val configured = System.getProperty("shopme.data") ?: System.getenv("SHOPME_DATA_DIR")
    val directory = configured?.let(::File) ?: File(defaultDataRoot(), "rocky")
    Platform(directory.absolutePath, passkeys = null, defaultStorage("shopme"))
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

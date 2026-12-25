package at.quickme.shopme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/** Material You (wallpaper-based) colors where the platform has them, null otherwise. */
@Composable
expect fun dynamicColorScheme(dark: Boolean): ColorScheme?

@Composable
fun ShopmeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = dynamicColorScheme(dark) ?: if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors, content = content)
}

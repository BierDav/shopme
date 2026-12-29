package at.quickme.shopme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.google_sans_flex
import org.jetbrains.compose.resources.Font

/** Material You (wallpaper-based) colors where the platform has them, null otherwise. */
@Composable
expect fun dynamicColorScheme(dark: Boolean): ColorScheme?

@Composable
fun ShopmeTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = dynamicColorScheme(dark) ?: if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colors, typography = shopmeTypography(), content = content)
}

/** Google Sans Flex. Headlines are as large as the text and stand out by their weight alone. */
@Composable
private fun shopmeTypography(): Typography {
    val family = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
            .map { Font(Res.font.google_sans_flex, it) },
    )
    return remember(family) {
        fun TextStyle.sans() = copy(fontFamily = family, letterSpacing = 0.sp)
        with(Typography()) {
            val text = bodyLarge.sans()
            val title = text.copy(fontWeight = FontWeight.SemiBold)
            val headline = text.copy(fontWeight = FontWeight.Bold)
            Typography(
                displayLarge = headline, displayMedium = headline, displaySmall = headline,
                headlineLarge = headline, headlineMedium = headline, headlineSmall = headline,
                titleLarge = title, titleMedium = title, titleSmall = titleSmall.sans(),
                bodyLarge = text, bodyMedium = bodyMedium.sans(), bodySmall = bodySmall.sans(),
                labelLarge = labelLarge.sans(), labelMedium = labelMedium.sans(), labelSmall = labelSmall.sans(),
            )
        }
    }
}

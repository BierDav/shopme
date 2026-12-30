package at.quickme.shopme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import at.quickme.shopme.list.ShoppingListScreen
import at.quickme.shopme.onboarding.WelcomeScreen
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShoppingListScreenTest {
    @Test
    fun welcomeHandlesCancelledAndUnrelatedScans() = runSkikoComposeUiTest(Size(390f, 780f), Density(1f)) {
        var scans = 0
        setContent {
            val platform = Platform("", { if (scans++ == 0) null else "unrelated" }, rememberPlatform().translations)
            ShopmeTheme {
                Surface(Modifier.fillMaxSize()) { WelcomeScreen(platform) { error("Unexpected enrollment") } }
            }
        }
        onNodeWithText("Get started").assertExists()
        onNodeWithText("Scan QR code").performClick()
        onNodeWithText("Scan a Shopme QR code", substring = true).assertDoesNotExist()
        onNodeWithText("Scan QR code").performClick()
        onNodeWithText("Scan a Shopme QR code", substring = true).assertExists()
    }

    @Test
    fun devicesIsBehindTheOverflowMenu() = runSkikoComposeUiTest(Size(390f, 780f), Density(1f)) {
        var opened = false
        setContent {
            ShopmeTheme {
                Surface(Modifier.fillMaxSize()) { ShoppingListScreen { opened = true } }
            }
        }
        onNodeWithText("Devices").assertDoesNotExist()
        onNodeWithContentDescription("More options").performClick()
        assertFalse(opened)
        onNodeWithText("Devices").performClick()
        assertTrue(opened)
        onNodeWithText("Devices").assertDoesNotExist()
    }
}

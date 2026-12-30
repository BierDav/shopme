package at.quickme.shopme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import at.quickme.shopme.storage.EntryRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalTestApi::class)
class CheckboxAreaTest {
    @Test
    fun onlyCompletedDeletesGiveConfirmationFeedback() = runSkikoComposeUiTest(Size(400f, 800f), Density(1f)) {
        val list = ShoppingListState()
        ListEdits(list).createGroup("Bakery", listOf("Bread", "Rye"))
        val events = mutableListOf<HapticFeedbackType>()
        val feedback = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                events += hapticFeedbackType
            }
        }
        setContent {
            CompositionLocalProvider(LocalHapticFeedback provides feedback) {
                ShopmeTheme { Surface(Modifier.fillMaxSize()) { ShoppingList(list) } }
            }
        }
        onRoot().performTouchInput { click(Offset(32f, 80f)) }
        onNodeWithText("Delete 1", useUnmergedTree = true).performClick()
        waitForIdle()
        assertEquals(listOf(HapticFeedbackType.ToggleOn, HapticFeedbackType.Confirm), events)
        onRoot().performTouchInput { click(Offset(32f, 32f)) }
        onNodeWithText("Delete 1", useUnmergedTree = true).performClick()
        onNodeWithText("Cancel").performClick()
        waitForIdle()
        assertEquals(HapticFeedbackType.ToggleOn, events.last())
        onNodeWithText("Delete 1", useUnmergedTree = true).performClick()
        onNodeWithText("Delete").performClick()
        waitForIdle()
        assertEquals(2, events.count { it == HapticFeedbackType.Confirm })
        assertEquals(0, list.entries.size)
    }

    /**
     * From the edge of the screen to the text, and from row to row: no gap where the tap does something else. It also
     * fails if the list never comes to rest.
     */
    @Test
    fun everythingLeftOfTheTextIsTheCheckbox() = runSkikoComposeUiTest(Size(400f, 800f), Density(1f), testTimeout = 20.seconds) {
        val list = ShoppingListState()
        list.merge(
            listOf(
                EntryRecord(1, EntryRecord.GROUP, "Group", "a0"),
                EntryRecord(2, EntryRecord.ITEM, "Milk", "a1"),
                EntryRecord(3, EntryRecord.ITEM, "Bread", "a2"),
            ),
            emptyMap(),
        )
        setContent { ShopmeTheme { Surface(Modifier.fillMaxSize()) { ShoppingList(list) } } }
        val group = list.entries.first()
        // Below the padding of 8 dp, every row is 48 dp high.
        for (y in listOf(1f, 24f, 47f)) for (x in listOf(1f, 9f, 32f, 54f)) {
            for ((row, entry) in list.entries.withIndex()) {
                val before = entry.checked
                onRoot().performTouchInput { click(Offset(x, 8 + row * 48 + y)) }
                waitForIdle()
                assertEquals(!before, entry.checked, "Tap at $x, $y in row $row")
                if (entry === group) assertEquals(null, list.pendingFocusId)
            }
        }
    }
}

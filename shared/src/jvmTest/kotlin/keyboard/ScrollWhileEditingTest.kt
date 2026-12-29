package at.quickme.shopme.keyboard

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.storage.EntryRecord
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What scrolling does to the row that is being edited. */
@OptIn(ExperimentalTestApi::class)
class ScrollWhileEditingTest {
    private val frames = ArrayList<Frame>()
    private val now get() = frames.last()

    @Test
    fun scrollingFurtherDownKeepsTheKeyboard() = editing { row ->
        perform(Action.Scroll(distance = -0.8f, millis = 400, holdMillis = 0, andBack = 0f))
        pause(1500)
        assertEquals(row, now.focused)
        assertTrue(now.keyboardOpen)
        assertTrue(!inView(row), "The list should have moved on")

        perform(Action.Type(3))
        pause(1500)
        assertTrue(inView(row), "Typing should bring the row back")
    }

    @Test
    fun typingStopsAListThatStillRolls() = editing(row = 7) { row ->
        flick(-250f)
        assertTrue(inView(row), "The row should not be gone yet")
        perform(Action.Type(1))
        pause(1500)
        assertTrue(inView(row), "The list should not roll on")
    }

    @Test
    fun pullingTheListDownHidesTheKeyboard() = editing {
        perform(Action.Scroll(distance = 0.5f, millis = 400, holdMillis = 0, andBack = 0f))
        pause(1500)
        assertNull(now.focused)
        assertTrue(!now.keyboardOpen)
    }

    @Test
    fun theWheelLeavesTheRowBehind() = editing { row ->
        repeat(5) { turnWheel(3f) }
        assertEquals(row, now.focused)
        assertTrue(!inView(row), "The list should not go back to the row")
    }

    private fun inView(row: Long) = now.rows[row]?.let { it.top >= 47 && it.bottom <= now.keyboardTop + 1 } == true

    /** With an item of a long list open. */
    private fun editing(row: Int = 1, block: Person.(row: Long) -> Unit) = runSkikoComposeUiTest(Size(400f, 800f), Density(1f)) {
        val list = ShoppingListState().apply {
            merge(
                List(40) { EntryRecord(it + 1L, if (it == 0) EntryRecord.GROUP else EntryRecord.ITEM, "Entry $it", "a${it + 1000}n") },
                emptyMap(),
            )
        }
        val person = Person(this, list, emptyList(), SimulatedKeyboard(Random(1)), frames, newInsets = false)
        person.open()
        person.perform(Action.TapText(row))
        person.pause(1000)
        assertTrue(now.keyboardOpen)
        person.block(assertNotNull(now.focused))
    }
}

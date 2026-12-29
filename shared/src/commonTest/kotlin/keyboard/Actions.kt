package at.quickme.shopme.keyboard

import at.quickme.shopme.Group
import at.quickme.shopme.Item
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.storage.EntryRecord
import kotlin.math.abs
import kotlin.random.Random

/** What a person does with the list. [row] picks one of the rows that are free of the keyboard. */
sealed interface Action {
    data class TapText(val row: Int) : Action
    data class TapCheckbox(val row: Int) : Action
    /** Next to the text: ticks an item, and jumps from a group to its "add item" row. */
    data class TapRow(val row: Int) : Action
    data object TapBelowList : Action
    /** Taps some keys with letters. */
    data class Type(val letters: Int) : Action
    data object Enter : Action
    /** The back gesture, or the button of the keyboard that hides it. */
    data object Back : Action
    /** Moves a finger by [distance] list heights, then by [andBack] of that in the other direction. */
    data class Scroll(val distance: Float, val millis: Int, val holdMillis: Int, val andBack: Float) : Action
    data class Reorder(val row: Int, val distance: Float) : Action
}

/** An action and how long to wait after it: often too short for the keyboard to come to rest. */
data class Step(val action: Action, val pauseMillis: Int)

fun randomSteps(random: Random, count: Int): List<Step> = List(count) {
    val action = when (random.nextInt(100)) {
        in 0..<28 -> Action.TapText(random.nextInt(1000))
        in 28..<34 -> Action.TapCheckbox(random.nextInt(1000))
        in 34..<42 -> Action.TapRow(random.nextInt(1000))
        in 42..<46 -> Action.TapBelowList
        in 46..<56 -> Action.Type(random.nextInt(1, 5))
        in 56..<70 -> Action.Enter
        in 70..<78 -> Action.Back
        in 78..<96 -> {
            val distance = random.nextInt(-60, 61) / 100f
            Action.Scroll(
                distance = distance,
                // A finger that hardly moves would be a long press, which picks up the row.
                millis = (if (abs(distance) < 0.3f) listOf(60, 150) else listOf(60, 150, 400, 900)).random(random),
                holdMillis = listOf(0, 0, 100, 400).random(random),
                andBack = listOf(0f, 0f, 0.5f, 1f).random(random),
            )
        }
        else -> Action.Reorder(random.nextInt(1000), random.nextInt(-30, 31) / 100f)
    }
    Step(action, listOf(0, 30, 80, 150, 250, 400, 1000).random(random))
}

/** Mostly longer than the screen, since only a list that scrolls has to make room for the keyboard. */
fun randomList(random: Random): ShoppingListState = ShoppingListState().apply {
    val records = buildList {
        repeat(random.nextInt(1, 6)) { group ->
            add(EntryRecord(size + 1L, EntryRecord.GROUP, "Group $group", position(size)))
            repeat(random.nextInt(0, 9)) { add(EntryRecord(size + 1L, EntryRecord.ITEM, "Item $size", position(size))) }
        }
    }
    merge(records, emptyMap())
}

private fun position(index: Int) = "a" + index.toString().padStart(4, '0') + "n"

fun ShoppingListState.describe() =
    entries.joinToString(" ") { if (it is Group) "[${it.text.text}]" else (it as Item).text.text.toString() }

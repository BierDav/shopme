package at.quickme.shopme

import at.quickme.shopme.storage.EntryRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListEditsTest {
    private val list = ShoppingListState()
    private val edits = ListEdits(list)
    private val fruit = edits.createGroup("Fruit", listOf("Apples", "Pears"))
    private val market = edits.createGroup("Market", listOf("Apples"))
    private val apples = list.itemsOf(fruit).first()
    private val pears = list.itemsOf(fruit).last()
    private val other = list.itemsOf(market).single()
    private val Entry.key get() = id.toString()

    @Test
    fun keepsOrderMembershipAndDrafts() {
        val drafts = list.rows.filter { it.draft }.map { it.key }.toSet()
        edits.rename(other.key, "3 apples")
        edits.addItems(fruit.key, listOf("Plums", "Lemons"))
        edits.moveItems(listOf(pears.key, apples.key), market.key, other.key)
        edits.moveGroup(market.key, fruit.key)
        assertEquals(listOf("Market", "Pears", "Apples", "3 apples", "Fruit", "Plums", "Lemons"), list.records().map { it.text })
        assertEquals(drafts, list.rows.filter { it.draft }.map { it.key }.toSet())
        edits.moveGroup(market.key, null)
        edits.moveItems(listOf(other.key, apples.key, pears.key), market.key, null)
        assertEquals(listOf(other, apples, pears), list.itemsOf(market))
        assertTrue(list.entries.zipWithNext().all { (a, b) -> a.position < b.position })
    }

    @Test
    fun selectionIsLocalAndDeleteIsExplicit() {
        val records = list.records()
        edits.setChecked(listOf(fruit.key, other.key), true)
        edits.setChecked(listOf(apples.key), false)
        assertFalse(fruit.checked)
        assertTrue(pears.checked && other.checked)
        assertEquals(records, list.records())
        edits.delete(listOf(fruit.key, apples.key, pears.key))
        assertEquals(listOf(market, other), list.entries.toList())
        assertTrue(other.checked)
        assertEquals(2, list.rows.count { it.draft })
        edits.delete(listOf(other.key, market.key))
        assertTrue(list.rows.single().draft)
    }

    @Test
    fun invalidBatchesHaveNoSideEffects() {
        val records = list.records()
        assertFailsWith<IllegalArgumentException> { edits.delete(listOf(fruit.key, apples.key)) }
        assertFailsWith<IllegalArgumentException> { edits.createGroup("Bakery", listOf("Bread", "  ")) }
        assertFailsWith<IllegalArgumentException> { edits.addItems(fruit.key, listOf("Plums", "x".repeat(EntryRecord.MAX_TEXT + 1))) }
        assertFailsWith<IllegalArgumentException> { edits.moveItems(listOf(apples.key), market.key, pears.key) }
        assertFailsWith<IllegalArgumentException> { edits.moveItems(listOf(apples.key, apples.key), market.key, null) }
        assertFailsWith<IllegalArgumentException> { edits.setChecked(listOf(fruit.key, "stale"), true) }
        assertFalse(list.hasSelection)
        assertEquals(records, list.records())
    }
}

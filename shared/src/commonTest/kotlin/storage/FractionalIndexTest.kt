package at.quickme.shopme.storage

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FractionalIndexTest {
    @Test
    fun keysSortBetweenTheirNeighbours() {
        val first = FractionalIndex.between(null, null, 1)
        val last = FractionalIndex.between(first, null, 2)
        val start = FractionalIndex.between(null, first, 3)
        val keys = mutableListOf(start, first, last)
        // Repeatedly split the narrowest gaps on both sides.
        var low = first
        var high = last
        for (tag in 4L until 200L) {
            val key = FractionalIndex.between(low, high, tag)
            assertTrue(low < key && key < high, "$low < $key < $high")
            keys += key
            if (tag % 2 == 0L) low = key else high = key
        }
        var below = start
        for (tag in 200L until 260L) {
            val key = FractionalIndex.between(null, below, tag)
            assertTrue(key < below)
            below = key
        }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun concurrentPlacementsIntoOneGapStayDistinctAndOrdered() {
        val low = FractionalIndex.between(null, null, 7)
        val high = FractionalIndex.between(low, null, 8)
        val left = FractionalIndex.between(low, high, 1_000_001)
        val right = FractionalIndex.between(low, high, 2_000_002)
        assertNotEquals(left, right)
        for (key in listOf(left, right)) assertTrue(low < key && key < high)
        val (a, b) = if (left < right) left to right else right to left
        val inner = FractionalIndex.between(a, b, 9)
        assertTrue(a < inner && inner < b)
    }

    @Test
    fun randomInsertionsKeepTheListOrdered() {
        val random = Random(42)
        val list = mutableListOf<String>()
        repeat(2_000) {
            val index = random.nextInt(list.size + 1)
            val key = FractionalIndex.between(
                list.getOrNull(index - 1),
                list.getOrNull(index),
                random.nextLong(1, Long.MAX_VALUE),
            )
            list.add(index, key)
        }
        assertEquals(list.sorted(), list)
        assertTrue(list.all(FractionalIndex::isValid))
    }

    @Test
    fun appendingKeepsKeysShort() {
        var last: String? = null
        repeat(500) { last = FractionalIndex.between(last, null, 1) }
        assertTrue(last!!.length < 100, "length ${last!!.length}")
    }

    @Test
    fun refusesInvalidInput() {
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between("b", "a", 1) }
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between("a", "a", 1) }
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between(null, "a0", 1) }
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between(null, "a-", 1) }
        assertFailsWith<IllegalArgumentException> { FractionalIndex.between(null, null, 0) }
    }
}

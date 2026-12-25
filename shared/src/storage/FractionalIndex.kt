package at.quickme.shopme.storage

/**
 * Lexicographic string fractional indexing.
 *
 * An entry's place is a base-62 string strictly between its neighbours' keys, so moving or
 * inserting rewrites one row. Keys compare as plain strings: the digits are in ascending ASCII
 * order, so Kotlin's `String.compareTo`, SQLite's BINARY collation and byte order all agree.
 *
 * Every key ends with a tag unique to its entry (its id). Two devices that place different
 * entries into the same gap concurrently therefore never produce the same key, and the list
 * keeps one total order on every replica.
 */
object FractionalIndex {
    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private const val BASE = 62

    /**
     * The key for the entry [tag] strictly between [before] and [after]; `null` stands for the
     * start or end of the list.
     */
    fun between(before: String?, after: String?, tag: Long): String {
        require(tag > 0) { "tags come from positive ids, got $tag" }
        val low = before?.let(::digits) ?: IntArray(0)
        val high = after?.let(::digits)
        if (before != null && after != null) {
            require(before < after) { "neighbouring keys are out of order: $before !< $after" }
        }
        val key = middle(low, high)
        // Least significant digit first, so the last digit is never zero.
        var rest = tag
        while (rest > 0) {
            key += (rest % BASE).toInt()
            rest /= BASE
        }
        return buildString(key.size) { key.forEach { append(DIGITS[it]) } }
    }

    /** Whether [key] is a well-formed key: only digits, never ending in the zero digit. */
    fun isValid(key: String): Boolean =
        key.isNotEmpty() && key.all { DIGITS.indexOf(it) >= 0 } && key.last() != DIGITS[0]

    private fun digits(key: String): IntArray {
        require(isValid(key)) { "invalid key \"$key\"" }
        return IntArray(key.length) { DIGITS.indexOf(key[it]) }
    }

    /**
     * Digits strictly between [low] and [high] that are not a prefix of [high], so any suffix
     * keeps them below it. Needs `low < high`.
     */
    private fun middle(low: IntArray, high: IntArray?): MutableList<Int> {
        val key = mutableListOf<Int>()
        var upper = high
        // Ends within low's length plus one: past it the low digit is zero.
        while (true) {
            val index = key.size
            val lowDigit = low.getOrElse(index) { 0 }
            // Past a digit below the upper bound's, anything above low fits.
            val highDigit = upper?.getOrElse(index) { 0 } ?: BASE
            // Unbounded above (appending): step by one, so a long run of appends grows the key
            // by a digit only every ~60 entries instead of every ~6 with a midpoint.
            if (upper == null && index < low.size && lowDigit + 1 < BASE) {
                key += lowDigit + 1
                return key
            }
            if (highDigit > lowDigit + 1) {
                key += (lowDigit + highDigit) / 2
                return key
            }
            key += lowDigit
            if (highDigit == lowDigit + 1) upper = null
        }
    }
}

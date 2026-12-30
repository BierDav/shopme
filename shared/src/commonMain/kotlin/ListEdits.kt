package at.quickme.shopme

import at.quickme.shopme.storage.EntryRecord

/** Bulk edits for callers outside the UI. Resolve the entire request before mutating any row. */
class ListEdits(private val list: ShoppingListState) {
    private fun text(value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotBlank() && trimmed.length <= EntryRecord.MAX_TEXT && '\n' !in trimmed && '\r' !in trimmed) {
            "Use a single non-empty line of at most ${EntryRecord.MAX_TEXT} characters."
        }
        return trimmed
    }

    private fun entry(id: String): Entry = list.entries.firstOrNull { it.id.toString() == id }
        ?: throw IllegalArgumentException("Unknown row. Read the list again for current IDs.")

    private fun group(id: String) = entry(id) as? Group ?: throw IllegalArgumentException("Expected a group ID.")

    private fun rows(ids: List<String>): List<Entry> {
        require(ids.isNotEmpty() && ids.distinct().size == ids.size) { "Provide one or more distinct row IDs." }
        return ids.map(::entry)
    }

    private fun after(group: Group) = list.entries.drop(list.entries.indexOf(group) + 1).firstOrNull { it is Group }

    fun createGroup(name: String, items: List<String>): Group {
        val group = Group(newId(), text(name))
        list.placeBefore(listOf(group) + items.map { Item(newId(), text(it)) }, null)
        return group
    }

    fun addItems(groupId: String, items: List<String>) {
        val group = group(groupId)
        require(items.isNotEmpty()) { "Provide at least one item." }
        list.placeBefore(items.map { Item(newId(), text(it)) }, after(group))
        group.checked = false
    }

    fun rename(id: String, name: String) = entry(id).setText(text(name))

    fun setChecked(ids: List<String>, checked: Boolean) {
        for (row in rows(ids)) {
            when (row) {
                is Group -> {
                    row.checked = checked
                    list.itemsOf(row).forEach { it.checked = checked }
                }
                is Item -> if (row.checked != checked) list.toggleItem(row)
            }
        }
    }

    fun moveItems(ids: List<String>, groupId: String, beforeItemId: String?) {
        val items = rows(ids)
        require(items.all { it is Item }) { "Only items can move into a group." }
        val target = group(groupId)
        val before = beforeItemId?.let { entry(it) }
        require(before == null || before in list.itemsOf(target) && before !in items) {
            "Choose a stationary item in the destination group as the anchor."
        }
        list.placeBefore(items, before ?: after(target))
        if (items.any { !it.checked }) target.checked = false
    }

    fun moveGroup(id: String, beforeGroupId: String?) {
        val group = group(id)
        val before = beforeGroupId?.let(::group)
        require(before != group) { "Choose another group as the anchor." }
        list.placeBefore(listOf(group) + list.itemsOf(group), before)
    }

    fun delete(ids: List<String>) {
        val doomed = rows(ids).toSet()
        for (group in doomed.filterIsInstance<Group>()) {
            require(doomed.containsAll(list.itemsOf(group))) {
                "To delete a group include every item ID in it. Read the list again if it changed."
            }
        }
        list.removeEntries(doomed)
    }
}

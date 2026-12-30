package at.quickme.shopme

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.quickme.shopme.storage.EntryRecord
import at.quickme.shopme.storage.FractionalIndex
import kotlin.random.Random

/**
 * A single entry of the shopping list. The list is stored *flat*: an [Item] belongs to the
 * closest [Group] before it. That is what makes moving a group "adopt" or "release" items —
 * nothing has to be re-parented, the group's position alone decides its members.
 *
 * Invariant: if the list is not empty, its first entry is a [Group].
 */
sealed class Entry(val id: Long, text: String, position: String = "") {
    val text = TextFieldState(text)

    /** Lexicographic fractional index: entries are ordered by this key (see [FractionalIndex]). */
    var position by mutableStateOf(position)

    /**
     * Selection, local to this device and never synced. A checked [Group] means "the group
     * itself" (it gets deleted together with all its items); ticking every item of a group does
     * *not* check the group.
     */
    var checked by mutableStateOf(false)
}

class Group(id: Long, text: String, position: String = "") : Entry(id, text, position)

class Item(id: Long, text: String, position: String = "") : Entry(id, text, position)

/**
 * A fresh local entry id: random, so it is stable from the moment a row appears and doubles as
 * its Compose key and its position tag. It is not the database row id: rocky assigns those at
 * insert time, and [at.quickme.shopme.storage.ShoppingListSync] translates between the two.
 * Entries that came from the database keep their row id as their local id.
 */
internal fun newId(): Long =
    (Random.nextLong(1, 0x8000_0000L) shl 32) or Random.nextLong(1, 0x1_0000_0000L)

/**
 * A rendered row. The empty "add" rows are [draft] entries: real [Entry] objects that are not
 * part of the list yet. Once text is typed into one, the very same object is inserted into the
 * list, so its row keeps its key, its text field and its focus — the soft keyboard and any
 * in-progress IME composition are never interrupted.
 */
data class ListRow(val entry: Entry, val draft: Boolean) {
    val key: Long get() = entry.id
}

class ShoppingListState {
    /** Ordered by [Entry.position]. */
    val entries = mutableStateListOf<Entry>()

    /** Whether a row is being dragged; storage holds off until it is dropped. */
    var dragging by mutableStateOf(false)

    /** The empty item at the end of each group, by group id. */
    private val itemDrafts = mutableStateMapOf<Long, Item>()

    /** The empty group at the end of the list. */
    private var groupDraft by mutableStateOf(Group(newId(), ""))

    /** Entry that should grab focus as soon as it is composed. */
    var pendingFocusId by mutableStateOf<Long?>(null)

    val rows: List<ListRow> by derivedStateOf {
        buildList {
            var currentGroup: Long? = null
            for (entry in entries) {
                if (entry is Group) {
                    currentGroup?.let { add(ListRow(itemDrafts.getValue(it), draft = true)) }
                    currentGroup = entry.id
                }
                add(ListRow(entry, draft = false))
            }
            currentGroup?.let { add(ListRow(itemDrafts.getValue(it), draft = true)) }
            add(ListRow(groupDraft, draft = true))
        }
    }

    private val draftIds by derivedStateOf {
        itemDrafts.values.mapTo(mutableSetOf()) { it.id } + groupDraft.id
    }

    fun isDraft(id: Long) = id in draftIds

    private fun indexOf(id: Long) = entries.indexOfFirst { it.id == id }

    /** Index right after the last item of the group [groupId]. */
    private fun endOfSection(groupId: Long): Int {
        val start = indexOf(groupId) + 1
        return (start until entries.size).firstOrNull { entries[it] is Group } ?: entries.size
    }

    /** Turns a draft into a real entry (in place) and puts a fresh draft behind it. */
    fun promote(draft: Entry) {
        val group = groupDraft
        if (draft === group) {
            group.position = keyAt(entries.size, group)
            entries.add(group)
            itemDrafts[group.id] = Item(newId(), "")
            groupDraft = Group(newId(), "")
            return
        }
        val groupId = itemDrafts.entries.firstOrNull { it.value === draft }?.key ?: return
        val index = endOfSection(groupId)
        draft.position = keyAt(index, draft)
        entries.add(index, draft)
        itemDrafts[groupId] = Item(newId(), "")
    }

    /** A key for [entry] inserted at [index] of [entries] (without [entry] in it). */
    private fun keyAt(index: Int, entry: Entry): String {
        val before = entries.getOrNull(index - 1)?.position
        val after = entries.getOrNull(index)?.position
        return runCatching { FractionalIndex.between(before, after, entry.id) }
            // Only if neighbours were somehow unordered: place it after its predecessor.
            .getOrElse { FractionalIndex.between(before, null, entry.id) }
    }

    /**
     * Enter pressed in [entry]: move focus to the next row so the keyboard stays open and you can
     * keep typing items. Returns false if there is nowhere sensible to go (empty draft).
     */
    fun focusNext(entry: Entry): Boolean {
        if (isDraft(entry.id)) {
            if (entry.text.text.isBlank()) return false
            promote(entry) // typed and hit enter before the promotion effect ran
        }
        val rows = rows
        val index = rows.indexOfFirst { it.key == entry.id }
        val next = rows.getOrNull(index + 1) ?: return false
        pendingFocusId = next.key
        return true
    }

    /** Items that currently belong to [group]. */
    fun itemsOf(group: Group): List<Item> {
        val start = indexOf(group.id) + 1
        if (start == 0) return emptyList()
        return entries.subList(start, endOfSection(group.id)).filterIsInstance<Item>()
    }

    private fun groupOf(item: Item): Group? {
        val index = indexOf(item.id)
        return (index downTo 0).firstNotNullOfOrNull { entries[it] as? Group }
    }

    /** Checking a group selects it with all its items; unchecking deselects them again. */
    fun toggleGroup(group: Group) {
        val check = !group.checked
        group.checked = check
        itemsOf(group).forEach { it.checked = check }
    }

    fun toggleItem(item: Item) {
        item.checked = !item.checked
        // A group is only "selected as a whole" while all of it is selected.
        if (!item.checked) groupOf(item)?.checked = false
    }

    /** Tapping a group header jumps to its "new item" row. */
    fun focusNewItem(group: Group) {
        pendingFocusId = itemDrafts[group.id]?.id
    }

    val checkedGroups: List<Group> by derivedStateOf {
        entries.filterIsInstance<Group>().filter { it.checked }
    }

    /** Number of items that [deleteChecked] would remove (including those of checked groups). */
    val deletionCount: Int by derivedStateOf {
        var inCheckedGroup = false
        entries.count { entry ->
            when (entry) {
                is Group -> { inCheckedGroup = entry.checked; false }
                is Item -> inCheckedGroup || entry.checked
            }
        }
    }

    val hasSelection: Boolean by derivedStateOf { entries.any { it.checked } }

    /**
     * Removes checked items, and checked groups together with everything in them. The invariant
     * holds afterwards: if the first group goes, all of its items go with it.
     */
    fun deleteChecked() {
        var inCheckedGroup = false
        val doomed = entries.filterTo(mutableSetOf()) { entry ->
            when (entry) {
                is Group -> { inCheckedGroup = entry.checked; entry.checked }
                is Item -> inCheckedGroup || entry.checked
            }
        }
        removeEntries(doomed)
    }

    internal fun removeEntries(doomed: Set<Entry>) {
        entries.removeAll { it in doomed }
        doomed.filterIsInstance<Group>().forEach { itemDrafts.remove(it.id) }
    }

    /** Insert new entries or move an existing block, keeping drafts and focused fields alive. */
    internal fun placeBefore(block: List<Entry>, before: Entry?) {
        val moved = block.toSet()
        entries.removeAll { it in moved }
        val start = before?.let { entries.indexOf(it) } ?: entries.size
        block.forEachIndexed { offset, entry ->
            entry.position = keyAt(start + offset, entry)
            entries.add(start + offset, entry)
            if (entry is Group && entry.id !in itemDrafts) itemDrafts[entry.id] = Item(newId(), "")
        }
    }

    /** Removing the first group would leave its items without a header, so that is refused. */
    fun remove(entry: Entry) {
        val index = indexOf(entry.id)
        if (index < 0) return
        if (entry is Group && index == 0 && entries.getOrNull(1) is Item) return
        entries.removeAt(index)
        if (entry is Group) itemDrafts.remove(entry.id)
    }

    /**
     * Moves [fromId] into the slot of [toId]. Refused if the list would then start with an item,
     * i.e. the first group can't be dragged below its items and no item can go above it.
     */
    fun move(fromId: Long, toId: Long): Boolean {
        val from = indexOf(fromId)
        val to = indexOf(toId)
        if (from < 0 || to < 0 || from == to) return false
        val newFirst = when {
            to == 0 -> entries[from]
            from == 0 -> entries[1]
            else -> entries[0]
        }
        if (newFirst !is Group) return false
        val moved = entries.removeAt(from)
        moved.position = keyAt(to, moved)
        entries.add(to, moved)
        return true
    }

    /** The list as storage sees it. Reading it in a snapshot flow tracks every persisted field. */
    fun records(): List<EntryRecord> = entries.map {
        EntryRecord(
            id = it.id,
            kind = if (it is Group) EntryRecord.GROUP else EntryRecord.ITEM,
            text = it.text.text.toString().take(EntryRecord.MAX_TEXT),
            position = it.position,
        )
    }

    /**
     * Merges [remote] (the database, in key order) into the list. [base] is what the list last
     * agreed with the database on: a field the user changed since then keeps the local value
     * (it is about to be written), every other field takes the remote one. Entry objects, and
     * with them text fields, focus and keyboard sessions, are kept.
     */
    fun merge(remote: List<EntryRecord>, base: Map<Long, EntryRecord>) {
        val local = entries.associateBy { it.id }
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val merged = ArrayList<Entry>(remote.size)
        for (record in remote) {
            val entry = local[record.id]
            val known = base[record.id]
            when {
                entry != null -> {
                    if (known == null || entry.text.text.toString() == known.text) entry.setText(record.text)
                    if (known == null || entry.position == known.position) entry.position = record.position
                    merged += entry
                }
                // Deleted here, not yet written: stays deleted.
                known != null -> Unit
                else -> merged += record.toEntry()
            }
        }
        // Created here and not yet written.
        merged += entries.filter { it.id !in remoteIds && it.id !in base }
        merged.sortBy { it.position }
        if (merged.map { it.id } != entries.map { it.id }) {
            entries.clear()
            entries.addAll(merged)
        }
        val groups = merged.filterIsInstance<Group>().mapTo(HashSet()) { it.id }
        for (group in groups) if (group !in itemDrafts) itemDrafts[group] = Item(newId(), "")
        itemDrafts.keys.retainAll(groups)
    }
}

internal fun Entry.setText(value: String) {
    if (text.text.toString() != value) text.edit { replace(0, length, value) }
}

private fun EntryRecord.toEntry(): Entry =
    if (kind == EntryRecord.GROUP) Group(id, text, position) else Item(id, text, position)

package at.quickme.shopme.storage

import androidx.compose.runtime.snapshotFlow
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonPrimitive

/**
 * One row of the replicated `entries` table (rust/shopme-store/src/schema.rs). The checked state
 * is not part of it: it is this device's selection and is never synced.
 */
data class EntryRecord(
    val id: Long,
    val kind: String,
    val text: String,
    val position: String,
) {
    companion object {
        const val GROUP = "group"
        const val ITEM = "item"
        /** The schema allows 1024 characters. */
        const val MAX_TEXT = 1000
    }
}

/**
 * Local entry ids and the ids rocky gave their rows: on insert, or on another device, whose
 * entries get a local id when they are first seen. Outlives one [ShoppingListSync], so a
 * restarted sync still recognises its rows.
 */
class RowIds {
    private val rowOf = HashMap<Long, RowId>()
    private val localOf = HashMap<RowId, Long>()

    fun row(local: Long): RowId = rowOf.getValue(local)
    fun local(row: RowId): Long = localOf[row] ?: newId().also { assign(it, row) }

    fun assign(local: Long, row: RowId) {
        rowOf[local] = row
        localOf[row] = local
    }
}

/**
 * Keeps a [ShoppingListState] and the database in step.
 *
 * Local edits are diffed against what was last written, and the difference goes out as one
 * transaction: inserts, deletes, and updates of only the columns that changed, so two devices
 * editing different fields of one entry both keep their change. Remote changes are merged
 * three-way (see [ShoppingListState.merge]). Writes and merges take turns, and a merge
 * writes pending edits first, so the database it reads already holds them.
 *
 * Everything here works in local ids (see [RowIds]); only the SQL uses row ids.
 *
 * Runs on the UI dispatcher; only the store calls leave it.
 */
class ShoppingListSync(
    private val store: RockyStore,
    private val state: ShoppingListState,
    private val ids: RowIds,
) {
    private val turn = Mutex()
    private var loaded = false

    /** What the list and the database last agreed on, by id. */
    private var persisted: Map<Long, EntryRecord> = emptyMap()

    @OptIn(FlowPreview::class)
    suspend fun run(): Unit = coroutineScope {
        turn.withLock {
            if (loaded) push()
            pull()
        }
        launch {
            store.changes().collect {
                turn.withLock {
                    push()
                    pull()
                }
            }
        }
        try {
            state.recordsToSave()
                // Typing writes once it pauses, not per keystroke.
                .debounce(300)
                .collect { turn.withLock { push() } }
        } finally {
            // Leaving (app closing, device reset): don't lose the last keystrokes.
            withContext(NonCancellable) { turn.withLock { runCatching { push() } } }
        }
    }

    /** Callers may not live through the typing debounce. Load before editing and commit before replying. */
    internal suspend fun <T> edit(block: ShoppingListState.() -> T): T = turn.withLock {
        if (!loaded) pull()
        check(!state.dragging) { "Finish dragging the row first." }
        val result = state.block()
        withContext(NonCancellable) { push(reportFailure = true) }
        result
    }

    private suspend fun push(reportFailure: Boolean = false) {
        if (state.dragging) return
        val current = state.records()
        val (statements, inserted) = diff(persisted, current, ids)
        if (statements.isEmpty()) return
        try {
            val rows = store.write(statements)
            inserted.zip(rows).forEach { (local, row) -> ids.assign(local, row) }
            persisted = current.associateBy { it.id }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Refused (e.g. a constraint): the database stays authoritative.
            println("shopme: write failed, reloading: ${error.message}")
            persisted = emptyMap()
            pull(resetLocal = true)
            if (reportFailure) throw error
        }
    }

    private suspend fun pull(resetLocal: Boolean = false) {
        val rows = store.query("SELECT id, kind, text, position FROM entries ORDER BY position").rows
        val remote = rows.map { row ->
            EntryRecord(
                id = ids.local(RowId(row[0].jsonPrimitive.content)),
                kind = row[1].jsonPrimitive.content,
                text = row[2].jsonPrimitive.content,
                position = row[3].jsonPrimitive.content,
            )
        }
        val base = if (resetLocal) remote.associateBy { it.id } else persisted
        if (resetLocal) {
            // Drop local edits the database refused.
            state.entries.clear()
        }
        state.merge(remote, base)
        persisted = remote.associateBy { it.id }
        loaded = true
    }

    companion object {
        /**
         * The statements that turn [before] into [after], and the local ids of the entries
         * they insert, in the order of their row ids in [RockyStore.write]'s answer.
         */
        fun diff(
            before: Map<Long, EntryRecord>,
            after: List<EntryRecord>,
            ids: RowIds,
        ): Pair<List<Statement>, List<Long>> {
            val statements = mutableListOf<Statement>()
            val inserted = mutableListOf<Long>()
            val remaining = after.mapTo(HashSet()) { it.id }
            for (id in before.keys) {
                if (id !in remaining) statements += Statement("DELETE FROM entries WHERE id = ?", listOf(ids.row(id)))
            }
            for (record in after) {
                val old = before[record.id]
                if (old == null) {
                    statements += Statement(
                        "INSERT INTO entries (id, kind, text, position) VALUES (?, ?, ?, ?)",
                        listOf(record.kind, record.text, record.position),
                        allocate = "entries",
                    )
                    inserted += record.id
                    continue
                }
                val columns = buildList {
                    if (old.text != record.text) add("text" to record.text)
                    if (old.position != record.position) add("position" to record.position)
                }
                if (columns.isEmpty()) continue
                statements += Statement(
                    "UPDATE entries SET ${columns.joinToString { "${it.first} = ?" }} WHERE id = ?",
                    columns.map { it.second } + ids.row(record.id),
                )
            }
            return statements to inserted
        }
    }
}

// snapshotFlow already skips duplicates. Keep the first emission after a drag, even if
// the same order was emitted just before the drag and its delayed write was skipped.
internal fun ShoppingListState.recordsToSave() =
    snapshotFlow { if (dragging) null else records() }
        .filterNotNull()

package at.quickme.shopme.storage

import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonPrimitive

/** Against a real database, through the Rust library. */
class ShoppingListSyncTest {
    @OptIn(ExperimentalPathApi::class)
    @Test
    fun editsReachTheRowsTheyMean() = runBlocking {
        val directory = Files.createTempDirectory("shopme-test")
        val store = RockyStore(directory.resolve("rocky").toString())
        try {
            assertEquals(Installation.Empty, store.init())
            store.create(store.generateSecret())
            val ids = RowIds()
            suspend fun save(before: List<EntryRecord>, after: List<EntryRecord>) {
                val (statements, inserted) = ShoppingListSync.diff(before.associateBy { it.id }, after, ids)
                inserted.zip(store.write(statements)).forEach { (local, row) -> ids.assign(local, row) }
            }
            suspend fun load(ids: RowIds) =
                store.query("SELECT id, kind, text, position FROM entries ORDER BY position").rows.map { row ->
                    val (id, kind, text, position) = row.map { it.jsonPrimitive.content }
                    EntryRecord(ids.local(RowId(id)), kind, text, position)
                }

            val milk = EntryRecord(1, EntryRecord.ITEM, "Milk", "V1")
            val bread = EntryRecord(2, EntryRecord.ITEM, "Bread", "V2")
            save(emptyList(), listOf(milk, bread))
            assertEquals(listOf(milk, bread), load(ids))

            val moved = bread.copy(text = "Rye bread", position = "V0")
            save(listOf(milk, bread), listOf(moved, milk))
            assertEquals(listOf(moved, milk), load(ids))

            save(listOf(moved, milk), listOf(moved))
            assertEquals(listOf(moved), load(ids))

            // An entry of another device gets a local id and keeps it.
            val others = RowIds()
            assertEquals(load(others), load(others))
        } finally {
            store.close()
            directory.deleteRecursively()
        }
    }
}

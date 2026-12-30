package at.quickme.shopme.storage

import androidx.compose.runtime.snapshots.Snapshot
import at.quickme.shopme.ListEdits
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.decodeQr
import java.awt.image.BufferedImage
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.jsonPrimitive

/** Against a real database, through the Rust library. */
class ShoppingListSyncTest {
    @Test
    fun droppingStillRequestsASaveWhenTheMovePrecedesTheDragFlag() = runBlocking {
        val list = ShoppingListState()
        ListEdits(list).createGroup("Fruit", listOf("Pears", "Grapes"))
        val saves = mutableListOf<List<String>>()
        val observer = launch(start = CoroutineStart.UNDISPATCHED) {
            list.recordsToSave().collect { rows -> saves += rows.map { it.text } }
        }
        suspend fun publish() {
            Snapshot.sendApplyNotifications()
            yield()
        }
        // The row moves under the finger before Compose reports that the drag started.
        list.move(list.entries.last().id, list.entries[1].id)
        publish()
        list.dragging = true
        publish()
        // The delayed write was skipped during the drag. Releasing must request another.
        saves.clear()
        list.dragging = false
        publish()
        observer.cancelAndJoin()
        assertEquals(listOf(listOf("Fruit", "Grapes", "Pears")), saves)
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun qrInvitationIsReadableAndRevocable() = runBlocking {
        val directory = Files.createTempDirectory("shopme-invite")
        val store = RockyStore(directory.resolve("rocky").toString())
        try {
            assertEquals(Installation.Empty, store.init())
            assertFailsWith<StoreException> { store.link("not a Shopme code") }
            store.create()
            assertTrue(store.canInvite())
            val invitation = store.invite()
            assertEquals("waiting", store.invitationStatus(invitation.id))
            val side = (invitation.size + 8) * 4
            val image = BufferedImage(side, side, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until side) for (x in 0 until side) {
                val row = y / 4 - 4
                val col = x / 4 - 4
                val dark = row in 0 until invitation.size && col in 0 until invitation.size &&
                    invitation.modules[row * invitation.size + col] == '1'
                image.setRGB(x, y, if (dark) 0 else 0xffffff)
            }
            assertTrue(decodeQr(image).startsWith("shopme:1:rocky://invite/"))
            store.cancelInvitation(invitation.id)
            assertEquals("expired", store.invitationStatus(invitation.id))
        } finally {
            store.close()
            directory.deleteRecursively()
        }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun coldStartEditsLoadThenCommitBeforeReturning() = runBlocking {
        val directory = Files.createTempDirectory("shopme-edits")
        val store = RockyStore(directory.resolve("rocky").toString())
        try {
            assertEquals(Installation.Empty, store.init())
            store.create()
            fun session() = ShoppingListSync(store, ShoppingListState(), RowIds())
            session().edit { ListEdits(this).createGroup("Bakery", listOf("Bread")) }
            session().edit {
                val edits = ListEdits(this)
                val group = entries.first().id.toString()
                edits.addItems(group, listOf("Rye", "Buns"))
                edits.setChecked(listOf(group), true)
            }
            session().edit {
                assertEquals(listOf("Bakery", "Bread", "Rye", "Buns"), records().map { it.text })
                assertEquals(false, hasSelection)
            }
        } finally {
            store.close()
            directory.deleteRecursively()
        }
    }

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun editsReachTheRowsTheyMean() = runBlocking {
        val directory = Files.createTempDirectory("shopme-test")
        val store = RockyStore(directory.resolve("rocky").toString())
        try {
            assertEquals(Installation.Empty, store.init())
            store.create()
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

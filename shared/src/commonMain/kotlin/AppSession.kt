package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.quickme.shopme.storage.Installation
import at.quickme.shopme.storage.RockyStore
import at.quickme.shopme.storage.RowIds
import at.quickme.shopme.storage.ShoppingListSync
import io.github.bierdav.schmaeh.SchmaehStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the platform provides: storage and a way to scan a QR code. */
class Platform(
    /** A directory only the rocky database uses. */
    val dataDirectory: String,
    /** Returns the scanned payload, null on cancellation. */
    val scanQr: suspend () -> String?,
    /** Keeps the downloaded translations. */
    val translations: SchmaehStorage,
    val scanImage: Boolean = false,
)

@Composable
expect fun rememberPlatform(): Platform

/** Whether the user asked the system for less motion. */
expect fun reduceMotion(): Boolean

/**
 * Process-wide state: the one database, the list it backs and the sync between them. It
 * outlives screens and Android activity recreation; the native database lives as long as the
 * process does.
 */
object AppSession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val lifecycle = Mutex()
    private var sync: Job? = null
    private var synchronizer: ShoppingListSync? = null
    private var store: RockyStore? = null

    /** `null` until [start] answered. */
    var installation by mutableStateOf<Installation?>(null)
        private set

    var list by mutableStateOf(ShoppingListState())
        private set

    var linking by mutableStateOf(false)
        private set

    fun store(): RockyStore = checkNotNull(store) { "AppSession.start was not called" }

    /** Opens the database in [directory] if there is one. Idempotent. */
    suspend fun start(directory: String): Installation = lifecycle.withLock { open(directory) }

    /** The activity and an Android AppFunction can both cold-start the process. */
    private suspend fun open(directory: String): Installation {
        installation?.let { return it }
        val store = RockyStore(directory).also { store = it }
        val result = try {
            store.init()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Installation.Broken(error.message ?: error.toString())
        }
        installation = result
        if (result == Installation.Ready) startSync()
        return result
    }

    /** Continue enrollment even if Android recreates the activity during the first download. */
    suspend fun link(code: String) {
        check(!linking && installation == Installation.Empty)
        linking = true
        scope.async {
            try {
                if (store().link(code)) ready()
            } finally {
                linking = false
            }
        }.await()
    }

    suspend fun cancelLink() = store().cancelLink()

    suspend fun create() = lifecycle.withLock {
        check(installation == Installation.Empty && !linking)
        withContext(NonCancellable) {
            store().create()
            ready()
        }
    }

    /** The database was created or linked on this device. */
    private fun ready() {
        installation = Installation.Ready
        startSync()
    }

    /** Deletes this device's copy; the other devices keep theirs. */
    suspend fun reset() = lifecycle.withLock {
        sync?.cancelAndJoin()
        sync = null
        synchronizer = null
        store().reset()
        list = ShoppingListState()
        installation = Installation.Empty
    }

    /** Run on Main against the same list as the UI, even if the activity has never opened. */
    suspend fun <T> withShoppingList(directory: String, edit: ShoppingListState.() -> T): T = lifecycle.withLock {
        check(open(directory) == Installation.Ready) { "Open Shopme to set up your list first." }
        checkNotNull(synchronizer).edit(edit)
    }

    private fun startSync() {
        if (sync?.isActive == true) return
        val list = ShoppingListState().also { list = it }
        val session = ShoppingListSync(store(), list, RowIds()).also { synchronizer = it }
        sync = scope.launch {
            while (true) {
                try {
                    session.run()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    println("shopme: sync stopped, restarting: ${error.message}")
                    delay(2_000)
                }
            }
        }
    }
}

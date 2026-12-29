package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.quickme.shopme.passkey.Passkeys
import at.quickme.shopme.storage.Installation
import at.quickme.shopme.storage.LinkResult
import at.quickme.shopme.storage.RockyStore
import at.quickme.shopme.storage.RowIds
import at.quickme.shopme.storage.ShoppingListSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import io.github.bierdav.schmaeh.SchmaehStorage

/** What the platform provides: where the database lives, and passkeys where there are any. */
class Platform(
    /** A directory only the rocky database uses. */
    val dataDirectory: String,
    /** `null` where the platform has no passkey API (desktop): the recovery phrase stands in. */
    val passkeys: Passkeys?,
    /** Keeps the downloaded translations. */
    val translations: SchmaehStorage,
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
    private var sync: Job? = null
    private var store: RockyStore? = null

    /** `null` until [start] answered. */
    var installation by mutableStateOf<Installation?>(null)
        private set

    var list by mutableStateOf(ShoppingListState())
        private set

    /** Whether [link] is looking for the other devices. */
    var linking by mutableStateOf(false)
        private set
    private var cancelled = false

    /** Why [link] can't look for them right now, such as without internet. */
    var linkProblem by mutableStateOf<String?>(null)
        private set

    /** A recovery phrase to show once (desktop creation, or revealed with the passkey). */
    var revealedPhrase by mutableStateOf<String?>(null)

    fun store(): RockyStore = checkNotNull(store) { "AppSession.start was not called" }

    /** Opens the database in [directory] if there is one. Idempotent. */
    suspend fun start(directory: String): Installation {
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

    /**
     * Fetches the list of [secret]'s passkey from another device, as soon as one is open. False if
     * [cancelLink] stopped it. It goes on while Android recreates the activity.
     */
    suspend fun link(secret: ByteArray): Boolean {
        linking = true
        cancelled = false
        return scope.async {
            try {
                while (!cancelled) {
                    when (val result = store().link(secret)) {
                        LinkResult.Linked -> {
                            ready()
                            return@async true
                        }
                        is LinkResult.NobodyThere -> linkProblem = result.problem
                    }
                    if (!cancelled) delay(1_000)
                }
                false
            } finally {
                linking = false
                linkProblem = null
            }
        }.await()
    }

    /** [linking] stays true until the search has ended, so that nothing else uses the directory before. */
    suspend fun cancelLink() {
        cancelled = true
        store().cancelLink()
    }

    /** The database was created or linked on this device. */
    fun ready() {
        installation = Installation.Ready
        startSync()
    }

    /** Deletes this device's copy; the other devices keep theirs. */
    suspend fun reset() {
        sync?.cancelAndJoin()
        sync = null
        store().reset()
        list = ShoppingListState()
        installation = Installation.Empty
    }

    private fun startSync() {
        if (sync?.isActive == true) return
        val list = ShoppingListState().also { list = it }
        val ids = RowIds()
        sync = scope.launch {
            while (true) {
                try {
                    ShoppingListSync(store(), list, ids).run()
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

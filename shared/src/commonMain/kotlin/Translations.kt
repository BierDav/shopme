package at.quickme.shopme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import at.quickme.shopme.i18n.SchmaehCatalog
import io.github.bierdav.schmaeh.Catalog
import io.github.bierdav.schmaeh.SchmaehClient
import io.github.bierdav.schmaeh.SchmaehConfig
import io.github.bierdav.schmaeh.SchmaehStorage
import io.github.bierdav.schmaeh.compose.SchmaehProvider
import io.ktor.client.HttpClient

/** One for the whole process: Android can start [Translated] several times. */
private val http by lazy { HttpClient() }

/**
 * Asks Schmäh for the newest translations of the app's texts once per start. Until they are here, and
 * without internet, [content] shows those that the app was built with.
 */
@Composable
fun Translated(storage: SchmaehStorage, content: @Composable () -> Unit) {
    if (SchmaehCatalog.BASE_URL.isBlank()) return content()
    val client = remember(storage) {
        val catalog = Catalog.parse(SchmaehCatalog.JSON)
        val config = SchmaehConfig(SchmaehCatalog.BASE_URL, SchmaehCatalog.PROJECT, SchmaehCatalog.CHANNEL, catalog)
        SchmaehClient(config, http, storage)
    }
    SchmaehProvider(client, content = content)
}

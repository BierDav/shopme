package at.quickme.shopme.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.jvm.JvmInline

class StoreException(message: String) : Exception(message)

/** What the data directory holds when the app starts. */
sealed interface Installation {
    data object Ready : Installation
    data object Empty : Installation
    /** Unopenable, such as a link the app was closed during. Only a reset helps. */
    data class Broken(val error: String) : Installation
}

sealed interface LinkProgress {
    data object Linked : LinkProgress
    /** Both devices must show [code]; the other one confirms it. */
    data class AwaitingConfirmation(val code: String) : LinkProgress
}

/** A same-identity device asking an installed node to link it. */
data class LinkRequest(val node: String, val code: String, val confirmed: Boolean)

/** The id rocky gave a row, in hex. SQL parameters and results carry it as a blob. */
@JvmInline
value class RowId(val hex: String)

/**
 * One SQL statement of a write. With [allocate] (a table name) it inserts a new row: the store
 * picks the row id, which goes in front of [params].
 */
data class Statement(val sql: String, val params: List<Any?> = emptyList(), val allocate: String? = null)

data class QueryResult(val columns: List<String>, val rows: List<List<JsonElement>>)

/**
 * The device's rocky database, in the narrow model shopme uses: one passkey is one identity is
 * one database, and every device is a trusted, full node of that identity.
 *
 * The passkey's PRF output (32 bytes) is the database's root secret; rocky derives the owner
 * identity from it and never stores either. A first device creates the database with it; every
 * other device links into the same identity with it, after both devices confirm a code.
 */
class RockyStore(private val directory: String) {
    suspend fun init(): Installation {
        val state = call("init") { put("directory", directory) }.jsonObject
        return when (state.text("state")) {
            "ready" -> Installation.Ready
            "empty" -> Installation.Empty
            else -> Installation.Broken(state.text("error"))
        }
    }

    /** A new database whose root is [secret]; this device becomes its first node. */
    suspend fun create(secret: ByteArray) {
        call("create") { put("secret", secret.toHex()) }
    }

    /** Asks the device behind [contact] to link this one into [secret]'s identity. */
    suspend fun linkStart(secret: ByteArray, contact: String): LinkProgress {
        val result = call("linkStart") {
            put("secret", secret.toHex())
            put("contact", contact.trim())
        }.jsonObject
        return when (result.text("state")) {
            "ready" -> LinkProgress.Linked
            else -> LinkProgress.AwaitingConfirmation(result.text("code"))
        }
    }

    /** Completes the link; fails until the other device confirmed [code]. */
    suspend fun linkConfirm(code: String) {
        call("linkConfirm") { put("code", code) }
    }

    /** Abandons a link and clears what it left in the data directory. */
    suspend fun linkCancel() {
        call("linkCancel")
    }

    /** Deletes this device's copy of the database. */
    suspend fun reset() {
        call("reset")
    }

    /** This node's signed contact URI, which a new device needs to link. */
    suspend fun contact(): String = call("contact").jsonPrimitive.content

    suspend fun linkRequests(): List<LinkRequest> = call("linkRequests").jsonArray.map {
        val request = it.jsonObject
        LinkRequest(request.text("node"), request.text("code"), request["confirmed"]!!.jsonPrimitive.boolean)
    }

    /** Confirms the code the new device shows, which releases the identity's data to it. */
    suspend fun approveLink(node: String, code: String) {
        call("approveLink") {
            put("node", node)
            put("code", code)
        }
    }

    /** The 24-word recovery phrase of a root secret. */
    suspend fun phrase(secret: ByteArray): String =
        call("phrase") { put("secret", secret.toHex()) }.jsonPrimitive.content

    suspend fun secretFromPhrase(phrase: String): ByteArray =
        call("secretFromPhrase") { put("phrase", phrase.trim()) }.jsonPrimitive.content.hexToByteArray()

    /** A fresh random root secret, for platforms without passkeys. */
    suspend fun generateSecret(): ByteArray = call("generateSecret").jsonPrimitive.content.hexToByteArray()

    suspend fun query(sql: String, params: List<Any?> = emptyList()): QueryResult {
        val result = call("query") {
            put("sql", sql)
            put("params", params.toJson())
        }.jsonObject
        return QueryResult(
            columns = result["columns"]!!.jsonArray.map { it.jsonPrimitive.content },
            rows = result["rows"]!!.jsonArray.map { it.jsonArray },
        )
    }

    /**
     * Runs [statements] in one transaction; their intent replicates to the other devices.
     * Answers the row ids of the [Statement.allocate] statements, in order.
     */
    suspend fun write(statements: List<Statement>): List<RowId> {
        if (statements.isEmpty()) return emptyList()
        val result = call("write") {
            putJsonArray("statements") {
                for (statement in statements) addJsonObject {
                    put("sql", statement.sql)
                    put("params", statement.params.toJson())
                    statement.allocate?.let { put("allocate", it) }
                }
            }
        }.jsonObject
        return result["ids"]!!.jsonArray.map { RowId(it.jsonPrimitive.content) }
    }

    /** Emits whenever the shopping list changed, locally or from another device. */
    fun changes(): Flow<Unit> = flow {
        var version = 0L
        while (true) {
            val current = call("waitChange") {
                put("since", version)
                put("timeoutMs", 30_000)
            }.jsonObject["version"]!!.jsonPrimitive.long
            if (current != version) {
                version = current
                emit(Unit)
            }
        }
    }

    suspend fun close() {
        call("close")
    }

    private suspend fun call(op: String, build: JsonObjectBuilder.() -> Unit = {}): JsonElement =
        withContext(Dispatchers.IO) {
            val request = buildJsonObject {
                put("op", op)
                build()
            }
            val response = Json.parseToJsonElement(rockyCall(request.toString())).jsonObject
            response["error"]?.let { throw StoreException(it.jsonPrimitive.content) }
            response["ok"] ?: JsonNull
        }
}

private fun kotlinx.serialization.json.JsonObject.text(field: String): String =
    this[field]?.jsonPrimitive?.content ?: ""

private fun List<Any?>.toJson() = JsonArray(
    map {
        when (it) {
            null -> JsonNull
            is Boolean -> JsonPrimitive(it)
            is Number -> JsonPrimitive(it)
            is String -> JsonPrimitive(it)
            is RowId -> buildJsonObject { put("blob", it.hex) }
            else -> throw IllegalArgumentException("unsupported SQL parameter $it")
        }
    },
)

private fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

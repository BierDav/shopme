package at.quickme.shopme.storage

import at.quickme.shopme.storage.rust.shopme_call
import at.quickme.shopme.storage.rust.shopme_free
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString

/** Bound through the cinterop definition the rust-ios plugin generates. */
@OptIn(ExperimentalForeignApi::class)
internal actual fun rockyCall(request: String): String {
    val response = shopme_call(request) ?: return """{"error":"the storage library returned nothing"}"""
    try {
        return response.toKString()
    } finally {
        shopme_free(response)
    }
}

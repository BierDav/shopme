package at.quickme.shopme.storage

/**
 * Calls the Rust storage library (rust/shopme-store): one JSON request in, one JSON response
 * out. Blocks the calling thread; [RockyStore] calls it on the IO dispatcher.
 */
internal expect fun rockyCall(request: String): String

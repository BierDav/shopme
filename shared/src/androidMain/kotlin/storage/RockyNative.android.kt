package at.quickme.shopme.storage

internal actual fun rockyCall(request: String): String = RockyNative.call(request)

/** The JNI binding: rust/shopme-store exports `Java_at_quickme_shopme_storage_RockyNative_call`. */
internal object RockyNative {
    init {
        // Packaged by the cargoAndroid task of androidApp.
        System.loadLibrary("shopme_store")
    }

    @JvmStatic
    external fun call(request: String): String
}

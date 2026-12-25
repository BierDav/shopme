package at.quickme.shopme.passkey

import kotlin.io.encoding.Base64
import kotlin.random.Random

/**
 * The platform passkey provider, used for one thing: the WebAuthn PRF extension. Evaluated with
 * [PasskeyConfig.PRF_SALT], a passkey yields the same 32 secret bytes on every device it syncs
 * to; that is the database's root secret. Nothing else about the passkey (its signature,
 * credential id, server-side verification) matters to shopme.
 */
interface Passkeys {
    /** Creates a new passkey and returns its PRF output. */
    suspend fun register(): ByteArray

    /** Lets the user pick an existing shopme passkey and returns its PRF output. */
    suspend fun authenticate(): ByteArray
}

class PasskeyException(message: String, val cancelled: Boolean = false) : Exception(message)

object PasskeyConfig {
    /**
     * The WebAuthn relying party. Its domain must publish
     * `/.well-known/assetlinks.json` (Android) and `/.well-known/apple-app-site-association`
     * (iOS) naming this app; see README.md.
     */
    const val RP_ID = "shopme.quickme.at"
    const val RP_NAME = "shopme"
    const val USER_NAME = "shopme"

    /** Changing it changes every user's root secret: never change it. */
    val PRF_SALT: ByteArray = "shopme/rocky-root/prf-salt/v1".encodeToByteArray()

    const val SECRET_BYTES = 32
}

/** Base64url without padding, as WebAuthn JSON uses. */
internal val Base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

internal fun randomChallenge(): ByteArray = Random.nextBytes(32)

internal fun checkSecret(bytes: ByteArray?): ByteArray {
    if (bytes == null) {
        throw PasskeyException(
            "This passkey provider doesn't support the PRF extension, which shopme needs to " +
                "derive your database key. Use iCloud Keychain, Google Password Manager or another " +
                "provider with PRF support.",
        )
    }
    if (bytes.size != PasskeyConfig.SECRET_BYTES) throw PasskeyException("Unexpected PRF output (${bytes.size} bytes)")
    return bytes
}

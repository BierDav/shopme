package at.quickme.shopme.passkey

import kotlin.io.encoding.Base64
import kotlin.random.Random
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.passkey_unsupported
import org.jetbrains.compose.resources.StringResource

/**
 * The platform passkey provider, used for one thing: the WebAuthn PRF extension. Evaluated with
 * [PasskeyConfig.PRF_SALT], a passkey yields the same 32 secret bytes on every device it syncs
 * to; that is the database's root secret. Nothing else about the passkey (its signature,
 * credential id, server-side verification) matters to Shopme.
 */
interface Passkeys {
    /** Creates a new passkey and returns its PRF output. */
    suspend fun register(): ByteArray

    /** Lets the user pick an existing shopme passkey and returns its PRF output. */
    suspend fun authenticate(): ByteArray
}

/** [text] is what the user reads, [message] what the platform says if there is nothing better. */
class PasskeyException(message: String, val text: StringResource? = null, val cancelled: Boolean = false) :
    Exception(message)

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
        throw PasskeyException("The passkey provider has no PRF extension", Res.string.passkey_unsupported)
    }
    if (bytes.size != PasskeyConfig.SECRET_BYTES) throw PasskeyException("Unexpected PRF output (${bytes.size} bytes)")
    return bytes
}

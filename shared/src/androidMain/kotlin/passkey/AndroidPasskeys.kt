package at.quickme.shopme.passkey

import android.app.Activity
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.passkey_missing
import at.quickme.shopme.resources.passkey_not_created
import at.quickme.shopme.resources.passkey_not_used
import org.jetbrains.compose.resources.StringResource

/** Passkeys through Credential Manager (Google Password Manager or another provider). */
class AndroidPasskeys(private val activity: Activity) : Passkeys {
    private val manager = CredentialManager.create(activity)

    override suspend fun register(): ByteArray {
        val request = buildJsonObject {
            put("challenge", Base64Url.encode(randomChallenge()))
            putJsonObject("rp") {
                put("id", PasskeyConfig.RP_ID)
                put("name", PasskeyConfig.RP_NAME)
            }
            putJsonObject("user") {
                put("id", Base64Url.encode(Random.nextBytes(16)))
                put("name", PasskeyConfig.USER_NAME)
                put("displayName", PasskeyConfig.USER_NAME)
            }
            putJsonArray("pubKeyCredParams") {
                addJsonObject { put("type", "public-key"); put("alg", -7) }
                addJsonObject { put("type", "public-key"); put("alg", -257) }
            }
            put("timeout", 120_000)
            put("attestation", "none")
            putJsonObject("authenticatorSelection") {
                put("residentKey", "required")
                put("requireResidentKey", true)
                put("userVerification", "required")
            }
            putJsonObject("extensions") { prf() }
        }
        val response = try {
            manager.createCredential(activity, CreatePublicKeyCredentialRequest(request.toString()))
        } catch (error: CreateCredentialCancellationException) {
            throw PasskeyException("Cancelled", cancelled = true)
        } catch (error: CreateCredentialException) {
            throw error.failure(Res.string.passkey_not_created)
        }
        val registration = Json.parseToJsonElement(
            (response as CreatePublicKeyCredentialResponse).registrationResponseJson,
        ).jsonObject
        prfFirst(registration)?.let { return checkSecret(it) }
        // Many providers only evaluate PRF on assertions: ask the new passkey right away.
        val credentialId = registration["rawId"]?.jsonPrimitive?.content
            ?: registration["id"]?.jsonPrimitive?.content
        return assertion(credentialId)
    }

    override suspend fun authenticate(): ByteArray = assertion(credentialId = null)

    private suspend fun assertion(credentialId: String?): ByteArray {
        val request = buildJsonObject {
            put("challenge", Base64Url.encode(randomChallenge()))
            put("rpId", PasskeyConfig.RP_ID)
            put("timeout", 120_000)
            put("userVerification", "required")
            if (credentialId != null) putJsonArray("allowCredentials") {
                addJsonObject { put("type", "public-key"); put("id", credentialId) }
            }
            putJsonObject("extensions") { prf() }
        }
        val response = try {
            manager.getCredential(activity, GetCredentialRequest(listOf(GetPublicKeyCredentialOption(request.toString()))))
        } catch (error: GetCredentialCancellationException) {
            throw PasskeyException("Cancelled", cancelled = true)
        } catch (error: NoCredentialException) {
            throw PasskeyException("No passkey found", Res.string.passkey_missing)
        } catch (error: GetCredentialException) {
            throw error.failure(Res.string.passkey_not_used)
        }
        val credential = response.credential as? PublicKeyCredential
            ?: throw PasskeyException("The password manager returned no passkey", Res.string.passkey_not_used)
        return checkSecret(prfFirst(Json.parseToJsonElement(credential.authenticationResponseJson).jsonObject))
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.prf() = putJsonObject("prf") {
        putJsonObject("eval") { put("first", Base64Url.encode(PasskeyConfig.PRF_SALT)) }
    }

    private fun prfFirst(response: JsonObject): ByteArray? {
        val first = response["clientExtensionResults"]?.jsonObject
            ?.get("prf")?.jsonObject
            ?.get("results")?.jsonObject
            ?.get("first")?.jsonPrimitive?.content
            ?: return null
        return Base64Url.decode(first)
    }
}

/** The system's own message says more than [text], and is in the user's language. */
private fun Exception.failure(text: StringResource) =
    PasskeyException(message ?: toString(), text.takeIf { message == null })

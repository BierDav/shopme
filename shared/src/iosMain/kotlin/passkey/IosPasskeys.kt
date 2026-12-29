package at.quickme.shopme.passkey

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.random.Random
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AuthenticationServices.ASAuthorization
import platform.AuthenticationServices.ASAuthorizationController
import platform.AuthenticationServices.ASAuthorizationControllerDelegateProtocol
import platform.AuthenticationServices.ASAuthorizationControllerPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASAuthorizationErrorCanceled
import platform.AuthenticationServices.ASAuthorizationPlatformPublicKeyCredentialAssertion
import platform.AuthenticationServices.ASAuthorizationPlatformPublicKeyCredentialDescriptor
import platform.AuthenticationServices.ASAuthorizationPlatformPublicKeyCredentialProvider
import platform.AuthenticationServices.ASAuthorizationPlatformPublicKeyCredentialRegistration
import platform.AuthenticationServices.ASAuthorizationPublicKeyCredentialPRFAssertionInput
import platform.AuthenticationServices.ASAuthorizationPublicKeyCredentialPRFAssertionInputValues
import platform.AuthenticationServices.ASAuthorizationPublicKeyCredentialPRFRegistrationInput
import platform.AuthenticationServices.ASAuthorizationPublicKeyCredentialUserVerificationPreferenceRequired
import platform.AuthenticationServices.ASAuthorizationRequest
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSSelectorFromString
import platform.Foundation.create
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.posix.memcpy
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.passkey_ios_version
import at.quickme.shopme.resources.passkey_not_created
import at.quickme.shopme.resources.passkey_not_used

/**
 * Passkeys through AuthenticationServices (iCloud Keychain or another provider). PRF needs
 * iOS 18. The app needs the `webcredentials:` associated domain of [PasskeyConfig.RP_ID].
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class IosPasskeys : Passkeys {
    /** The running request; AuthenticationServices holds its delegate weakly. */
    private var active: Pair<ASAuthorizationController, Delegate>? = null

    private val provider get() = ASAuthorizationPlatformPublicKeyCredentialProvider(PasskeyConfig.RP_ID)

    private val saltValues
        get() = ASAuthorizationPublicKeyCredentialPRFAssertionInputValues(
            saltInput1 = PasskeyConfig.PRF_SALT.toNSData(),
            saltInput2 = null,
        )

    override suspend fun register(): ByteArray {
        val request = provider.createCredentialRegistrationRequestWithChallenge(
            challenge = randomChallenge().toNSData(),
            name = PasskeyConfig.USER_NAME,
            userID = Random.nextBytes(16).toNSData(),
        )
        requirePrf(request)
        request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceRequired
        request.prf = ASAuthorizationPublicKeyCredentialPRFRegistrationInput(inputValues = saltValues)
        val registration = perform(request) as? ASAuthorizationPlatformPublicKeyCredentialRegistration
            ?: throw PasskeyException("No passkey was created", Res.string.passkey_not_created)
        registration.prf?.first?.let { return checkSecret(it.toByteArray()) }
        if (registration.prf?.isSupported == false) checkSecret(null)
        // Not evaluated at registration: ask the new passkey right away.
        return assertion(registration.credentialID)
    }

    override suspend fun authenticate(): ByteArray = assertion(credentialId = null)

    private suspend fun assertion(credentialId: NSData?): ByteArray {
        val request = provider.createCredentialAssertionRequestWithChallenge(randomChallenge().toNSData())
        requirePrf(request)
        request.userVerificationPreference = ASAuthorizationPublicKeyCredentialUserVerificationPreferenceRequired
        if (credentialId != null) {
            request.allowedCredentials = listOf(ASAuthorizationPlatformPublicKeyCredentialDescriptor(credentialID = credentialId))
        }
        request.prf = ASAuthorizationPublicKeyCredentialPRFAssertionInput(
            inputValues = saltValues,
            perCredentialInputValues = null,
        )
        val assertion = perform(request) as? ASAuthorizationPlatformPublicKeyCredentialAssertion
            ?: throw PasskeyException("No passkey was used", Res.string.passkey_not_used)
        return checkSecret(assertion.prf?.first?.toByteArray())
    }

    private fun requirePrf(request: NSObject) {
        if (!request.respondsToSelector(NSSelectorFromString("setPrf:"))) {
            throw PasskeyException("PRF needs iOS 18", Res.string.passkey_ios_version)
        }
    }

    private suspend fun perform(request: ASAuthorizationRequest): Any? =
        suspendCancellableCoroutine { continuation ->
            val controller = ASAuthorizationController(authorizationRequests = listOf(request))
            val delegate = Delegate(continuation) { active = null }
            controller.delegate = delegate
            controller.presentationContextProvider = delegate
            active = controller to delegate
            continuation.invokeOnCancellation { controller.cancel() }
            controller.performRequests()
        }

    private class Delegate(
        private val continuation: CancellableContinuation<Any?>,
        private val done: () -> Unit,
    ) : NSObject(), ASAuthorizationControllerDelegateProtocol,
        ASAuthorizationControllerPresentationContextProvidingProtocol {

        @ObjCSignatureOverride
        override fun authorizationController(
            controller: ASAuthorizationController,
            didCompleteWithAuthorization: ASAuthorization,
        ) {
            done()
            if (continuation.isActive) continuation.resume(didCompleteWithAuthorization.credential)
        }

        @ObjCSignatureOverride
        override fun authorizationController(controller: ASAuthorizationController, didCompleteWithError: NSError) {
            done()
            if (!continuation.isActive) return
            val cancelled = didCompleteWithError.code == ASAuthorizationErrorCanceled
            continuation.resumeWithException(
                PasskeyException(
                    if (cancelled) "Cancelled" else didCompleteWithError.localizedDescription,
                    cancelled = cancelled,
                ),
            )
        }

        override fun presentationAnchorForAuthorizationController(controller: ASAuthorizationController): UIWindow {
            val scene = UIApplication.sharedApplication.connectedScenes
                .firstOrNull { it is UIWindowScene } as? UIWindowScene
            return scene?.keyWindow ?: scene?.windows?.firstOrNull() as? UIWindow ?: UIWindow()
        }
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData = usePinned {
    NSData.create(bytes = it.addressOf(0), length = size.toULong())
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val result = ByteArray(length.toInt())
    if (result.isNotEmpty()) result.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return result
}

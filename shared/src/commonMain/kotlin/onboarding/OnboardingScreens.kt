package at.quickme.shopme.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.quickme.shopme.AppSession
import at.quickme.shopme.Platform
import at.quickme.shopme.storage.Installation
import at.quickme.shopme.storage.LinkProgress
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun StartingScreen(platform: Platform, onStarted: (Installation) -> Unit) {
    LaunchedEffect(Unit) { onStarted(AppSession.start(platform.dataDirectory)) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** First launch: create a new list with a new passkey, or join the list of another device. */
@Composable
fun WelcomeScreen(platform: Platform, onCreated: (showPhrase: Boolean) -> Unit, onSignIn: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val passkeys = platform.passkeys

    OnboardingLayout(
        title = "Welcome to shopme",
        subtitle = if (passkeys != null) {
            "Your shopping list, synced between your devices. There is no account: a passkey " +
                "in your password manager unlocks your list on every device you use."
        } else {
            "Your shopping list, synced between your devices. There is no account: a " +
                "recovery phrase unlocks your list on every device you use."
        },
    ) {
        if (busy) {
            Busy(if (passkeys != null) "Creating your passkey and list…" else "Creating your list…")
        } else {
            Button(
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val store = AppSession.store()
                            val secret = passkeys?.register() ?: store.generateSecret()
                            if (passkeys == null) AppSession.revealedPhrase = store.phrase(secret)
                            store.create(secret)
                            AppSession.ready()
                            onCreated(passkeys == null)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            AppSession.revealedPhrase = null
                            error = failure.userMessage()
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (passkeys != null) "Create a new list with a passkey" else "Create a new list") }
            OutlinedButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                Text("I already use shopme on another device")
            }
        }
        ErrorText(error)
    }
}

/**
 * Joining an existing list, step 1: the passkey (or, on desktop, the recovery phrase) proves the
 * identity. Its secret stays in memory ([AppSession.signInSecret]) for step 2,
 * [ConnectDeviceScreen], so reaching the other device can be retried without asking again.
 */
@Composable
fun SignInScreen(
    platform: Platform,
    onAuthenticated: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val passkeys = platform.passkeys

    OnboardingLayout(
        title = "Use your existing list",
        subtitle = if (passkeys != null) {
            "Sign in with the passkey you created for shopme on your other device."
        } else {
            "Enter the recovery phrase of your list. Any device that has it shows it under Devices."
        },
        onBack = onBack.takeUnless { busy },
    ) {
        if (passkeys == null) {
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it },
                label = { Text("Recovery phrase (24 words)") },
                minLines = 3,
                enabled = !busy,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (busy) {
            Busy(if (passkeys != null) "Waiting for your passkey…" else "Checking the phrase…")
        } else {
            Button(
                enabled = passkeys != null || phrase.isNotBlank(),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            AppSession.signInSecret =
                                passkeys?.authenticate() ?: AppSession.store().secretFromPhrase(phrase)
                            onAuthenticated()
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            error = failure.userMessage()
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (passkeys != null) "Sign in with passkey" else "Continue") }
        }
        ErrorText(error)
    }
}

/**
 * Joining an existing list, step 2: the other device has to be online, with shopme in the
 * foreground (phones suspend apps in the background), and this device needs its link (signed
 * contact). Connecting can be retried as often as needed; the passkey is not asked again.
 */
@Composable
fun ConnectDeviceScreen(
    onLinked: () -> Unit,
    onAwaitingConfirmation: (code: String) -> Unit,
    onSignInAgain: () -> Unit,
    onBack: () -> Unit,
) {
    // Read once: the attempt below clears AppSession.signInSecret, and this screen still
    // recomposes while the code screen slides in; it must not take that for a lost secret.
    val secret = remember { AppSession.signInSecret }
    // The secret lives in memory only; after a process restart, sign in again.
    LaunchedEffect(Unit) { if (secret == null) onSignInAgain() }
    if (secret == null) return

    val scope = rememberCoroutineScope()
    var contact by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    OnboardingLayout(
        title = "Bring your other device online",
        subtitle = "Signed in. Now this device fetches your list from a device that already has it.",
        onBack = onBack.takeUnless { busy },
    ) {
        Step(1, "Unlock your other device and open shopme on it.")
        Step(2, "Tap the devices icon at the top right and copy the device link.")
        Step(3, "Paste it here and connect. Keep shopme open on the other device until this one is done.")
        OutlinedTextField(
            value = contact,
            onValueChange = { contact = it.trim() },
            label = { Text("Device link (rocky://peer/…)") },
            minLines = 3,
            maxLines = 5,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        if (busy) {
            Busy("Contacting your other device…")
        } else {
            Button(
                enabled = contact.isNotBlank(),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val store = AppSession.store()
                        try {
                            when (val progress = store.linkStart(secret, contact)) {
                                LinkProgress.Linked -> {
                                    AppSession.signInSecret = null
                                    AppSession.ready()
                                    onLinked()
                                }
                                is LinkProgress.AwaitingConfirmation -> {
                                    AppSession.signInSecret = null
                                    onAwaitingConfirmation(progress.code)
                                }
                            }
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            // Start the next attempt from a clean directory.
                            runCatching { store.linkCancel() }
                            error = failure.userMessage()
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (error == null) "Connect" else "Try again") }
        }
        ErrorText(error)
    }
}

@Composable
private fun Step(number: Int, text: String) {
    Text("$number.  $text", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
}

/** Both devices show the same code; once the other device confirms it, this one is linked. */
@Composable
fun ConfirmLinkScreen(code: String, onLinked: () -> Unit, onCancelled: () -> Unit) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var expired by remember { mutableStateOf(false) }

    LaunchedEffect(code) {
        val store = AppSession.store()
        val started = TimeSource.Monotonic.markNow()
        // The other device keeps the request for five minutes.
        while (started.elapsedNow() < 5.minutes) {
            delay(3.seconds)
            try {
                store.linkConfirm(code)
                AppSession.ready()
                onLinked()
                return@LaunchedEffect
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                // Expected until the other device confirms.
                status = failure.message
            }
        }
        expired = true
    }

    OnboardingLayout(
        title = "Confirm on your other device",
        subtitle = "On your other device, open Devices. A request to link this device appears " +
            "there: confirm it if it shows the same code.",
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                code,
                style = MaterialTheme.typography.displayMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 4.sp,
                ),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
            )
        }
        if (expired) {
            ErrorText("The request expired. Start again.")
        } else {
            Busy("Waiting for confirmation…")
            if (status != null) {
                Text(
                    status!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    runCatching { AppSession.store().linkCancel() }
                    onCancelled()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (expired) "Start again" else "Cancel") }
    }
}

/** The data directory can't be opened (such as an interrupted link). */
@Composable
fun BrokenScreen(error: String, onReset: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    OnboardingLayout(
        title = "shopme can't open its data",
        subtitle = "This device's copy of your list can't be opened. Your other devices still " +
            "have it: reset this device and link it again.",
    ) {
        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch {
                    try {
                        AppSession.reset()
                        onReset()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        failure = error.userMessage()
                    } finally {
                        busy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Reset this device") }
        ErrorText(failure)
    }
}

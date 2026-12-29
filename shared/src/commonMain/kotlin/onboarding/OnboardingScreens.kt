package at.quickme.shopme.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import at.quickme.shopme.AppSession
import at.quickme.shopme.Platform
import at.quickme.shopme.hiddenInReplays
import at.quickme.shopme.storage.Installation
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.broken_text
import at.quickme.shopme.resources.broken_title
import at.quickme.shopme.resources.cancel
import at.quickme.shopme.resources.checking_phrase
import at.quickme.shopme.resources.continue_sign_in
import at.quickme.shopme.resources.create_list
import at.quickme.shopme.resources.create_list_passkey
import at.quickme.shopme.resources.creating_list
import at.quickme.shopme.resources.creating_passkey
import at.quickme.shopme.resources.have_list
import at.quickme.shopme.resources.phrase_label
import at.quickme.shopme.resources.reset_device
import at.quickme.shopme.resources.search_late_passkey
import at.quickme.shopme.resources.search_late_phrase
import at.quickme.shopme.resources.search_offline
import at.quickme.shopme.resources.searching
import at.quickme.shopme.resources.sign_in_passkey
import at.quickme.shopme.resources.sign_in_phrase
import at.quickme.shopme.resources.sign_in_searching
import at.quickme.shopme.resources.sign_in_title
import at.quickme.shopme.resources.sign_in_with_passkey
import at.quickme.shopme.resources.waiting_passkey
import at.quickme.shopme.resources.welcome_passkey
import at.quickme.shopme.resources.welcome_phrase
import at.quickme.shopme.resources.welcome_title
import io.github.bierdav.schmaeh.compose.schmaehString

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
    var error by remember { mutableStateOf<Throwable?>(null) }
    val passkeys = platform.passkeys

    OnboardingLayout(
        title = schmaehString(Res.string.welcome_title),
        subtitle = if (passkeys != null) schmaehString(Res.string.welcome_passkey) else schmaehString(Res.string.welcome_phrase),
    ) {
        if (busy) {
            Busy(if (passkeys != null) schmaehString(Res.string.creating_passkey) else schmaehString(Res.string.creating_list))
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
                            error = failure
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (passkeys != null) schmaehString(Res.string.create_list_passkey) else schmaehString(Res.string.create_list)) }
            OutlinedButton(onClick = onSignIn, modifier = Modifier.fillMaxWidth()) {
                Text(schmaehString(Res.string.have_list))
            }
        }
        ErrorText(error)
    }
}

/**
 * Joins an existing list. The passkey (or, on desktop, the recovery phrase) is all it takes: this
 * device finds the others with it, and the first one that is open sends the list.
 */
@Composable
fun SignInScreen(
    platform: Platform,
    onLinked: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var phrase by remember { mutableStateOf("") }
    var authenticating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    val passkeys = platform.passkeys
    val searching = AppSession.linking

    // Not from the click: the search may end after Android made a new activity.
    val ready = AppSession.installation == Installation.Ready
    LaunchedEffect(ready) { if (ready) onLinked() }

    OnboardingLayout(
        title = schmaehString(Res.string.sign_in_title),
        subtitle = when {
            searching -> schmaehString(Res.string.sign_in_searching)
            passkeys != null -> schmaehString(Res.string.sign_in_passkey)
            else -> schmaehString(Res.string.sign_in_phrase)
        },
        onBack = onBack.takeUnless { authenticating || searching },
    ) {
        if (passkeys == null && !searching) {
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it },
                label = { Text(schmaehString(Res.string.phrase_label)) },
                minLines = 3,
                enabled = !authenticating,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().hiddenInReplays(),
            )
        }
        if (searching) {
            Busy(schmaehString(Res.string.searching))
            SearchHint(AppSession.linkProblem, passkeys != null)
            OutlinedButton(
                onClick = { scope.launch { AppSession.cancelLink() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(schmaehString(Res.string.cancel)) }
        } else if (authenticating) {
            Busy(if (passkeys != null) schmaehString(Res.string.waiting_passkey) else schmaehString(Res.string.checking_phrase))
        } else {
            Button(
                enabled = passkeys != null || phrase.isNotBlank(),
                onClick = {
                    authenticating = true
                    error = null
                    scope.launch {
                        try {
                            val secret =
                                passkeys?.authenticate() ?: AppSession.store().secretFromPhrase(phrase)
                            AppSession.link(secret)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            error = failure
                        } finally {
                            authenticating = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (passkeys != null) schmaehString(Res.string.sign_in_with_passkey) else schmaehString(Res.string.continue_sign_in)) }
        }
        ErrorText(error)
    }
}

/** What to check if the other device is not found within a moment. */
@Composable
private fun SearchHint(problem: String?, passkey: Boolean) {
    var late by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(20.seconds)
        late = true
    }
    if (problem != null) {
        ErrorText(schmaehString(Res.string.search_offline, problem))
    } else if (late) {
        Text(
            if (passkey) schmaehString(Res.string.search_late_passkey) else schmaehString(Res.string.search_late_phrase),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The data directory can't be opened, such as one of an older version. */
@Composable
fun BrokenScreen(error: String, onReset: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Throwable?>(null) }
    OnboardingLayout(
        title = schmaehString(Res.string.broken_title),
        subtitle = schmaehString(Res.string.broken_text),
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
                        failure = error
                    } finally {
                        busy = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(schmaehString(Res.string.reset_device)) }
        ErrorText(failure)
    }
}

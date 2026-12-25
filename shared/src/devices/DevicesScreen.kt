package at.quickme.shopme.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.quickme.shopme.AppSession
import at.quickme.shopme.Platform
import at.quickme.shopme.onboarding.ErrorText
import at.quickme.shopme.onboarding.OnboardingLayout
import at.quickme.shopme.onboarding.userMessage
import at.quickme.shopme.storage.LinkRequest
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * This device as a member of the list: its device link for linking a new device, the link
 * requests waiting for confirmation, the recovery phrase, and removing the list from here.
 */
@Composable
fun DevicesScreen(platform: Platform, onShowPhrase: () -> Unit, onRemoved: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val store = AppSession.store()
    var contact by remember { mutableStateOf<String?>(null) }
    var requests by remember { mutableStateOf(emptyList<LinkRequest>()) }
    var copied by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        contact = runCatching { store.contact() }.onFailure { error = it.userMessage() }.getOrNull()
    }
    // New devices ask while this screen is open: look for their requests.
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { store.linkRequests() }.onSuccess { requests = it }
            delay(2.seconds)
        }
    }

    OnboardingLayout(title = "Devices", onBack = onBack) {
        Text("Link a new device", style = MaterialTheme.typography.titleMedium)
        Text(
            "On the new device, choose “I already use shopme on another device”, paste this " +
                "device link and sign in with your " +
                (if (platform.passkeys != null) "passkey." else "recovery phrase.") +
                " Keep this screen open until it is linked.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                Text(
                    contact ?: "…",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Button(
            enabled = contact != null,
            onClick = {
                contact?.let { clipboard.setText(AnnotatedString(it)) }
                copied = true
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (copied) "Copied" else "Copy device link") }

        for (request in requests) {
            LinkRequestCard(request) {
                scope.launch {
                    try {
                        store.approveLink(request.node, request.code)
                        requests = store.linkRequests()
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Throwable) {
                        error = failure.userMessage()
                    }
                }
            }
        }
        ErrorText(error)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        if (platform.passkeys != null) {
            Text("Recovery phrase", style = MaterialTheme.typography.titleMedium)
            Text(
                "Your passkey unlocks your list. The recovery phrase is the same key in words: " +
                    "use it on devices without passkeys, such as the desktop app. Anyone who has " +
                    "it can read your list.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = {
                    scope.launch {
                        try {
                            AppSession.revealedPhrase = store.phrase(platform.passkeys.authenticate())
                            onShowPhrase()
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            error = failure.userMessage()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Show recovery phrase") }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }

        Text("This device", style = MaterialTheme.typography.titleMedium)
        Text(
            "Removing the list from this device keeps it on your other devices. You can link " +
                "this device again later.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
            onClick = { confirmRemove = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Remove list from this device") }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove list from this device?") },
            text = {
                Text(
                    "Changes this device hasn't synced yet are lost. If this is your only device, " +
                        "the list is gone for good.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch {
                        try {
                            AppSession.reset()
                            onRemoved()
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Throwable) {
                            error = failure.userMessage()
                        }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LinkRequestCard(request: LinkRequest, onConfirm: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "A device wants to join your list",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                request.code,
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp,
                ),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (request.confirmed) "Confirmed. The new device finishes on its own."
                    else "Only confirm if the new device shows this code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (!request.confirmed) Button(onClick = onConfirm) { Text("Confirm") }
            }
        }
    }
}

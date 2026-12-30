package at.quickme.shopme.devices

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import at.quickme.shopme.AppSession
import at.quickme.shopme.onboarding.ErrorText
import at.quickme.shopme.onboarding.OnboardingLayout
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.cancel
import at.quickme.shopme.resources.devices_title
import at.quickme.shopme.resources.remove
import at.quickme.shopme.resources.remove_list
import at.quickme.shopme.resources.remove_text
import at.quickme.shopme.resources.remove_title
import at.quickme.shopme.resources.remove_warning
import at.quickme.shopme.resources.this_device
import io.github.bierdav.schmaeh.compose.schmaehString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Add another device or remove this copy of the list. */
@Composable
fun DevicesScreen(onRemoved: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val store = AppSession.store()
    var error by remember { mutableStateOf<Throwable?>(null) }
    var confirmRemove by remember { mutableStateOf(false) }

    OnboardingLayout(title = schmaehString(Res.string.devices_title), onBack = onBack) {
        PairDevice(store)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        ErrorText(error)
        Text(schmaehString(Res.string.this_device), style = MaterialTheme.typography.titleMedium)
        Text(
            schmaehString(Res.string.remove_text),
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
            onClick = { confirmRemove = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(schmaehString(Res.string.remove_list)) }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(schmaehString(Res.string.remove_title)) },
            text = {
                Text(schmaehString(Res.string.remove_warning))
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
                            error = failure
                        }
                    }
                }) { Text(schmaehString(Res.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(schmaehString(Res.string.cancel)) } },
        )
    }
}

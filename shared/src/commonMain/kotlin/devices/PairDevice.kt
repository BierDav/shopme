package at.quickme.shopme.devices

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import at.quickme.shopme.hiddenInReplays
import at.quickme.shopme.onboarding.Busy
import at.quickme.shopme.onboarding.ScanIcon
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.add_device
import at.quickme.shopme.resources.cancel
import at.quickme.shopme.resources.code_expired
import at.quickme.shopme.resources.code_failed
import at.quickme.shopme.resources.code_help
import at.quickme.shopme.resources.device_linked
import at.quickme.shopme.resources.invite_admin
import at.quickme.shopme.resources.invite_intro
import at.quickme.shopme.resources.preparing_code
import at.quickme.shopme.resources.show_code
import at.quickme.shopme.storage.Invitation
import at.quickme.shopme.storage.RockyStore
import io.github.bierdav.schmaeh.compose.schmaehString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun ColumnScope.PairDevice(store: RockyStore) {
    var showing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf(Res.string.invite_intro) }
    var invitation by remember { mutableStateOf<Invitation?>(null) }
    var admin by remember { mutableStateOf<Boolean?>(null) }

    LaunchedEffect(store, showing) {
        try {
            admin = store.canInvite()
            if (!showing || admin != true) return@LaunchedEffect
            // A navigation or cancellation during issuance must still revoke the issued code.
            var ticket: Invitation? = null
            try {
                withContext(NonCancellable) { ticket = store.invite() }
                val current = checkNotNull(ticket)
                invitation = current
                while (true) {
                    delay(1_000)
                    message = when (store.invitationStatus(current.id)) {
                        "waiting" -> continue
                        "linked" -> Res.string.device_linked
                        else -> Res.string.code_expired
                    }
                    break
                }
            } finally {
                invitation = null
                withContext(NonCancellable) {
                    ticket?.let { runCatching { store.cancelInvitation(it.id) } }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = Res.string.code_failed
        }
        showing = false
    }

    Text(schmaehString(Res.string.add_device), style = MaterialTheme.typography.titleMedium)
    if (admin == false) {
        Text(schmaehString(Res.string.invite_admin))
    } else if (showing) {
        val ticket = invitation
        if (ticket == null) Busy(schmaehString(Res.string.preparing_code))
        else {
            Text(schmaehString(Res.string.code_help))
            InvitationQr(ticket, Modifier.align(Alignment.CenterHorizontally))
        }
        TextButton(onClick = { showing = false }, modifier = Modifier.fillMaxWidth()) {
            Text(schmaehString(Res.string.cancel))
        }
    } else {
        Text(schmaehString(message))
        Button(onClick = { showing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            ScanIcon()
            Spacer(Modifier.size(10.dp))
            Text(schmaehString(Res.string.show_code))
        }
    }
}

/** Whole pixels with a white quiet zone of at least four modules, also in dark mode. */
@Composable
internal fun InvitationQr(ticket: Invitation, modifier: Modifier = Modifier) {
    Canvas(modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f).hiddenInReplays()) {
        drawRect(Color.White)
        val n = ticket.size
        val unit = size.width.toInt() / (n + 8)
        val margin = (size.width.toInt() - n * unit) / 2
        val cell = Size(unit.toFloat(), unit.toFloat())
        ticket.modules.forEachIndexed { index, bit ->
            if (bit == '1') {
                val x = margin + (index % n) * unit
                val y = margin + (index / n) * unit
                drawRect(Color.Black, Offset(x.toFloat(), y.toFloat()), cell)
            }
        }
    }
}

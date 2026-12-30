package at.quickme.shopme.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import at.quickme.shopme.AppSession
import at.quickme.shopme.Platform
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.broken_text
import at.quickme.shopme.resources.broken_title
import at.quickme.shopme.resources.cancel
import at.quickme.shopme.resources.create_failed
import at.quickme.shopme.resources.get_started
import at.quickme.shopme.resources.invalid_code
import at.quickme.shopme.resources.link_failed
import at.quickme.shopme.resources.linking
import at.quickme.shopme.resources.reset_device
import at.quickme.shopme.resources.scan_failed
import at.quickme.shopme.resources.scan_image
import at.quickme.shopme.resources.scan_qr
import at.quickme.shopme.resources.welcome_text
import at.quickme.shopme.resources.welcome_title
import at.quickme.shopme.storage.Installation
import at.quickme.shopme.storage.StoreException
import io.github.bierdav.schmaeh.compose.schmaehString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

/** The launch screen covers database startup. */
@Composable
fun StartingScreen(platform: Platform, onStarted: (Installation) -> Unit) {
    LaunchedEffect(Unit) { onStarted(AppSession.start(platform.dataDirectory)) }
}

/** Making the first list never requires pairing. Only the new device scans. */
@Composable
fun WelcomeScreen(platform: Platform, onStarted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<StringResource?>(null) }
    val linking = AppSession.linking
    val ready = AppSession.installation == Installation.Ready
    LaunchedEffect(ready) { if (ready) onStarted() }

    OnboardingLayout(
        title = schmaehString(Res.string.welcome_title),
        subtitle = schmaehString(Res.string.welcome_text),
        welcome = true,
    ) {
        val button = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        if (linking) {
            Busy(schmaehString(Res.string.linking))
            OutlinedButton(onClick = { scope.launch { AppSession.cancelLink() } }, modifier = button) {
                Text(schmaehString(Res.string.cancel))
            }
        } else {
            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    failure = null
                    scope.launch {
                        try {
                            AppSession.create()
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failure = Res.string.create_failed
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = button,
            ) { Text(schmaehString(Res.string.get_started)) }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    failure = null
                    scope.launch {
                        try {
                            val code = platform.scanQr() ?: return@launch
                            if (code.isEmpty()) {
                                failure = Res.string.scan_failed
                            } else if (!code.startsWith("shopme:1:rocky://invite/") || code.length > 3000) {
                                failure = Res.string.invalid_code
                            } else {
                                AppSession.link(code)
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: StoreException) {
                            failure = Res.string.link_failed
                        } catch (_: Exception) {
                            failure = Res.string.scan_failed
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = button,
            ) {
                ScanIcon()
                Spacer(Modifier.size(10.dp))
                Text(schmaehString(if (platform.scanImage) Res.string.scan_image else Res.string.scan_qr))
            }
        }
        ErrorText(failure?.let { schmaehString(it) })
    }
}

/** A smiling face inside the viewfinder, like the grocery bag. */
@Composable
internal fun ScanIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(23.dp)) {
        scale(size.width / 24f, Offset.Zero) {
            repeat(4) { i ->
                rotate(i * 90f, Offset(12f, 12f)) {
                    drawLine(color, Offset(3f, 8f), Offset(3f, 5f), 2f, StrokeCap.Round)
                    drawArc(color, 180f, 90f, false, Offset(3f, 3f), Size(4f, 4f), style = Stroke(2f))
                    drawLine(color, Offset(5f, 3f), Offset(8f, 3f), 2f, StrokeCap.Round)
                }
            }
            drawCircle(color, 1.25f, Offset(9f, 10f))
            drawCircle(color, 1.25f, Offset(15f, 10f))
            drawArc(color, 20f, 140f, false, Offset(8f, 9f), Size(8f, 7f), style = Stroke(1.8f, cap = StrokeCap.Round))
        }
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

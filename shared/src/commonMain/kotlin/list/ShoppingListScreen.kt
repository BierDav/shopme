package at.quickme.shopme.list

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import at.quickme.shopme.AppSession
import at.quickme.shopme.ShoppingList
import at.quickme.shopme.Wordmark
import at.quickme.shopme.frosted
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.devices_title
import at.quickme.shopme.resources.more_options
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.bierdav.schmaeh.compose.schmaehString

private val TopBarHeight = 48.dp

/** The list, backed by the database, with a slim bar that leads to Devices. */
@Composable
fun ShoppingListScreen(onDevices: () -> Unit) {
    val haze = rememberHazeState()
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(scheme.surface)) {
        ShoppingList(AppSession.list, Modifier.hazeSource(haze), topBarHeight = TopBarHeight)
        Surface(
            modifier = Modifier.fillMaxWidth().frosted(haze, scheme.surface.copy(alpha = 0.68f)),
            color = Color.Transparent,
        ) {
            Row(
                Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .height(TopBarHeight)
                    .padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Wordmark(height = 32.dp)
                Spacer(Modifier.weight(1f))
                Box {
                    var expanded by remember { mutableStateOf(false) }
                    val options = schmaehString(Res.string.more_options)
                    IconButton(onClick = { expanded = true }, modifier = Modifier.semantics { contentDescription = options }) {
                        Canvas(Modifier.size(24.dp)) {
                            for (i in -1..1) drawCircle(scheme.onSurface, 2.dp.toPx(), center + Offset(0f, i * 7.dp.toPx()))
                        }
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(
                            text = { Text(schmaehString(Res.string.devices_title)) },
                            leadingIcon = { DevicesIcon(scheme.primary) },
                            onClick = {
                                expanded = false
                                onDevices()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** A phone in front of a laptop screen. */
@Composable
private fun DevicesIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val s = 1.8.dp.toPx()
        val w = size.width
        val h = size.height
        drawRoundRect(color, Offset(w * 0.05f, h * 0.15f), Size(w * 0.7f, h * 0.5f), CornerRadius(s, s), style = Stroke(s))
        drawLine(color, Offset(w * 0.0f, h * 0.78f), Offset(w * 0.55f, h * 0.78f), s)
        drawRoundRect(color.copy(alpha = 1f), Offset(w * 0.6f, h * 0.35f), Size(w * 0.36f, h * 0.6f), CornerRadius(s, s))
    }
}

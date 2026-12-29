package at.quickme.shopme.list

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import at.quickme.shopme.AppSession
import at.quickme.shopme.ShoppingList
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.app_name
import org.jetbrains.compose.resources.stringResource

private val TopBarHeight = 48.dp

/** The list, backed by the database, with a slim bar that leads to Devices. */
@Composable
fun ShoppingListScreen(onDevices: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        ShoppingList(AppSession.list, topBarHeight = TopBarHeight)
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
        ) {
            Row(
                Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .height(TopBarHeight)
                    .padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(Res.string.app_name),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDevices) { DevicesIcon(MaterialTheme.colorScheme.onSurfaceVariant) }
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
        drawRoundRect(Color.Transparent, Offset(w * 0.6f, h * 0.35f), Size(w * 0.36f, h * 0.6f), CornerRadius(s, s), style = Stroke(s))
    }
}

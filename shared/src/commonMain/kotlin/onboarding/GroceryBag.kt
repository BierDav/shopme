package at.quickme.shopme.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import at.quickme.shopme.frosted
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** The groceries show through the frosted bag. Its handle doubles as a smile. */
@Composable
internal fun GroceryBag() {
    val haze = rememberHazeState()
    val scheme = MaterialTheme.colorScheme
    val leaf = Color(0xFF268462)
    val crust = Color(0xFFE99B44)
    val apple = Color(0xFFF45555)
    Box(
        Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(280f / 212),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.fillMaxSize().hazeSource(haze)) {
            scale(size.width / 280f, Offset.Zero) {
                // A scored baguette, a bunch of greens and a shiny apple.
                rotate(-24f, Offset(104f, 104f)) {
                    drawRoundRect(crust, Offset(78f, 10f), Size(52f, 164f), CornerRadius(26f))
                    for (y in 36..96 step 24) {
                        drawLine(Color(0xFFFFDB93), Offset(94f, y + 6f), Offset(116f, y - 6f), 9f, StrokeCap.Round)
                    }
                }
                for (i in -1..1) {
                    rotate(i * 26f + 15f, Offset(178f, 120f)) {
                        drawOval(if (i == 0) leaf else Color(0xFF76BA62), Offset(158f, 28f), Size(40f, 114f))
                        drawLine(Color(0xFF145D46), Offset(178f, 56f), Offset(178f, 112f), 4f, StrokeCap.Round)
                    }
                }
                drawLine(Color(0xFF764432), Offset(138f, 80f), Offset(143f, 54f), 6f, StrokeCap.Round)
                rotate(32f, Offset(129f, 57f)) { drawOval(leaf, Offset(113f, 49f), Size(32f, 16f)) }
                drawCircle(apple, 32f, Offset(127f, 100f))
                drawCircle(apple, 32f, Offset(151f, 100f))
                drawArc(Color(0xFFFFBBA9), 204f, 40f, false, Offset(104f, 77f), Size(46f, 46f), style = Stroke(6f, cap = StrokeCap.Round))
                for (i in -1..1) {
                    rotate(i * 30f, Offset(228f, 36f)) {
                        drawLine(scheme.primary, Offset(228f, 15f), Offset(228f, 24f), 4f, StrokeCap.Round)
                    }
                }
            }
        }
        val shape = RoundedCornerShape(14.dp, 14.dp, 42.dp, 42.dp)
        Canvas(
            Modifier.fillMaxWidth(0.65f).fillMaxHeight(0.56f)
                .clip(shape)
                .frosted(haze, scheme.primaryContainer.copy(alpha = 0.72f))
                .border(1.5.dp, scheme.primary.copy(alpha = 0.23f), shape),
        ) {
            scale(size.width / 182f, Offset.Zero) {
                for (x in listOf(59f, 123f)) drawCircle(scheme.onPrimaryContainer, 6f, Offset(x, 38f))
                drawArc(scheme.onPrimaryContainer, 0f, 180f, false, Offset(59f, 27f), Size(64f, 56f), style = Stroke(7f, cap = StrokeCap.Round))
            }
        }
    }
}

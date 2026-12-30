package at.quickme.shopme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** The parent owns the touch target and checkbox semantics, including mixed groups. */
@Composable
internal fun ShoppingCheck(state: ToggleableState) {
    val colors = MaterialTheme.colorScheme
    val motion = if (reduceMotion()) snap<Float>() else tween(260)
    val fill by animateFloatAsState(if (state == ToggleableState.Off) 0f else 1f, motion)
    val tick by animateFloatAsState(if (state == ToggleableState.On) 1f else 0f, motion)
    Canvas(Modifier.size(36.dp)) {
        scale(size.width / 36f, Offset.Zero) {
            val bounce = sin(PI.toFloat() * tick)
            val ink = lerp(colors.outline, colors.primary, fill)
            val corner = CornerRadius(7f + 4f * fill)
            rotate(-10f * bounce, Offset(18f, 18f)) {
                scale(1f + 0.14f * bounce, Offset(18f, 18f)) {
                    drawRoundRect(ink, Offset(8f, 8f), Size(20f, 20f), corner, alpha = fill)
                    drawRoundRect(ink, Offset(8f, 8f), Size(20f, 20f), corner, style = Stroke(2f))
                    // A mixed group's dash bends into the same check as the logo.
                    val mark = colors.onPrimary.copy(alpha = fill)
                    val joint = Offset(17f - tick, 18f + 4f * tick)
                    drawLine(mark, Offset(13f, 18f + tick), joint, 2.8f, StrokeCap.Round)
                    drawLine(mark, joint, Offset(23f, 18f - 3f * tick), 2.8f, StrokeCap.Round)
                }
            }
            if (tick > 0f && tick < 1f) {
                repeat(6) { i ->
                    rotate(15f + i * 60f, Offset(18f, 18f)) {
                        drawCircle(if (i % 2 == 0) colors.primary else colors.tertiary, 1.6f * bounce, Offset(18f, 5f - 5f * tick))
                    }
                }
            }
        }
    }
}

@Composable
internal fun DragHandle(dragging: Boolean) {
    val lift by animateFloatAsState(if (dragging) 1f else 0f, if (reduceMotion()) snap() else tween(160))
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.size(24.dp)) {
        rotate(12f * lift) {
            val gap = (6 + 1.5f * lift).dp.toPx()
            val ink = lerp(colors.onSurfaceVariant.copy(alpha = 0.55f), colors.primary, lift)
            for (row in -1..1) for (side in -1..1 step 2) {
                drawCircle(ink, gap * 0.29f, center + Offset(side * gap / 2, row * gap))
            }
        }
    }
}

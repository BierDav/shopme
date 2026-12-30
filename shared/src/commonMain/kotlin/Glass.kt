package at.quickme.shopme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

@Composable
internal fun Modifier.frosted(source: HazeState, tint: Color): Modifier {
    val surface = MaterialTheme.colorScheme.surface
    val style = remember(surface, tint) {
        HazeBlurStyle {
            backgroundColor(surface)
            blurRadius(18.dp)
            noiseFactor(0.025f)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = 0.96f)))
        }
    }
    return hazeBlur(HazeInput.Sources(source), style)
}

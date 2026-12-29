package at.quickme.shopme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.app_name
import org.jetbrains.compose.resources.stringResource

/**
 * The name of the app. The ribbon of the logo is its S, in the colors of the theme. The launch screen ends by flying
 * to where this is.
 */
@Composable
fun Wordmark(height: Dp, modifier: Modifier = Modifier) {
    val name = stringResource(Res.string.app_name)
    val colors = MaterialTheme.colorScheme.wordmark()
    Canvas(
        modifier
            .height(height)
            .aspectRatio(WordmarkWidth / WordmarkHeight)
            .onGloballyPositioned { Launch.target = it.boundsInRoot() }
            // A layer of its own, since the check mark is cut out of the ribbon.
            .graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
                alpha = if (Launch.done) 1f else 0f
            }
            .semantics {
                contentDescription = name
                heading()
            },
    ) {
        scale(size.height / WordmarkHeight, Offset.Zero) { drawWordmark(colors) }
    }
}

/** [fold] is the back of the paper, and [shade] where it curls. */
internal class WordmarkColors(val ink: Color, val fold: Color, val shade: Color)

internal fun ColorScheme.wordmark() =
    WordmarkColors(ink = primary, fold = lerp(primary, surface, 0.45f), shade = lerp(primary, onSurface, 0.35f))

internal const val WordmarkWidth = 176.41f
internal const val WordmarkHeight = 48f

/** The ribbon is drawn in a square of 64 units, and this is how large one of them is in the wordmark. */
internal const val RibbonScale = 0.5904f
internal val RibbonOffset = Offset(-3.678f, 1.867f)
internal const val RibbonSize = 64f

/**
 * Draws the wordmark with its own units as pixels, into a layer of its own. [tick] is how much of the check mark is
 * there, and [letters] how far they have come out from behind the S.
 */
internal fun DrawScope.drawWordmark(colors: WordmarkColors, tick: Float = 1f, letters: Float = 1f) {
    if (letters > 0f) {
        Shapes.letters.forEachIndexed { index, letter ->
            // One after the other.
            val part = (letters * 1.6f - index * 0.15f).coerceIn(0f, 1f)
            translate(left = (part - 1f) * 26f) { drawPath(letter, colors.ink, alpha = part) }
        }
    }
    withTransform({
        translate(RibbonOffset.x, RibbonOffset.y)
        scale(RibbonScale, RibbonScale, Offset.Zero)
    }) { drawRibbon(colors, tick) }
}

/** Only the S, in a square of [RibbonSize] pixels. */
private fun DrawScope.drawRibbon(colors: WordmarkColors, tick: Float) =
    withTransform({ rotate(-11f, Offset(RibbonSize / 2, RibbonSize / 2)) }) {
        drawPath(Shapes.silhouette, colors.shade)
        drawPath(Shapes.fold, colors.fold)
        drawPath(Shapes.checkedRow, colors.ink)
        drawPath(Shapes.openRow, colors.ink)
        if (tick > 0f) {
            val drawn = Path()
            Shapes.check.getSegment(0f, Shapes.check.length * tick, drawn, startWithMoveTo = true)
            drawPath(drawn, Color.Black, style = Stroke(3.7f, cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Clear)
        }
    }

/** From `assets/logo/logo-wordmark.svg`. */
private object Shapes {
    private fun path(data: String, fill: PathFillType = PathFillType.EvenOdd) =
        PathParser().parsePathString(data).toPath().apply { fillType = fill }

    val silhouette = path("M24 6H54.5Q56.07 6 54.89 7.04L52.08 9.5L55.39 12.4Q56.07 13 55.39 13.6L52.08 16.5L54.89 18.96Q56.07 20 54.5 20H24C20 20 20 26 24 26H40C45.92 26 51.09 29.22 53.86 34C55.22 36.35 56 39.09 56 42C56 50.84 48.84 58 40 58H9.5Q7.93 58 9.11 56.96L11.92 54.5L8.61 51.6Q7.93 51 8.61 50.4L11.92 47.5L9.11 45.04Q7.93 44 9.5 44H40C44 44 44 38 40 38H24C18.08 38 12.91 34.78 10.14 30C8.78 27.65 8 24.91 8 22C8 13.16 15.16 6 24 6ZM36.5 11H46A2 2 0 0 1 46 15H36.5A2 2 0 0 1 36.5 11ZM17.5 51A2.5 2.5 0 1 1 22.5 51A2.5 2.5 0 1 1 17.5 51ZM28.5 49H41A2 2 0 0 1 41 53H28.5A2 2 0 0 1 28.5 49Z")
    val fold = path("M10.14 30C14.34 26.35 20 26 30 26H40C45.92 26 51.09 29.22 53.86 34C49.66 37.65 44 38 34 38H24C18.08 38 12.91 34.78 10.14 30Z")
    val checkedRow = path("M24 6H54.5Q56.07 6 54.89 7.04L52.08 9.5L55.39 12.4Q56.07 13 55.39 13.6L52.08 16.5L54.89 18.96Q56.07 20 54.5 20H24C14.3 20 9 23.25 10.14 30C8.78 27.65 8 24.91 8 22C8 13.16 15.16 6 24 6ZM36.5 11H46A2 2 0 0 1 46 15H36.5A2 2 0 0 1 36.5 11Z")
    val openRow = path("M40 58H9.5Q7.93 58 9.11 56.96L11.92 54.5L8.61 51.6Q7.93 51 8.61 50.4L11.92 47.5L9.11 45.04Q7.93 44 9.5 44H40C49.7 44 55 40.75 53.86 34C55.22 36.35 56 39.09 56 42C56 50.84 48.84 58 40 58ZM17.5 51A2.5 2.5 0 1 1 22.5 51A2.5 2.5 0 1 1 17.5 51ZM28.5 49H41A2 2 0 0 1 41 53H28.5A2 2 0 0 1 28.5 49Z")
    val check = PathMeasure().apply { setPath(path("M20.78 12.14L24.4 15.76L30.03 10.13"), forceClosed = false) }

    val letters = listOf(
        "M36.49 37.38Q35.07 37.38 34.05 36.35Q33.03 35.33 33.03 33.88V8.55Q33.03 7.14 34.03 6.13Q35.03 5.12 36.43 5.12Q37.83 5.12 38.83 6.13Q39.83 7.14 39.83 8.55V17.61H39.96Q40.95 15.77 42.91 14.68Q44.87 13.58 47.22 13.58Q50.96 13.58 53.15 15.88Q55.34 18.18 55.34 22.02V33.88Q55.34 35.33 54.32 36.35Q53.3 37.38 51.89 37.38Q50.47 37.38 49.45 36.35Q48.43 35.33 48.43 33.88V23.65Q48.43 21.55 47.39 20.39Q46.36 19.23 44.44 19.23Q42.55 19.23 41.24 20.72Q39.94 22.2 39.94 24.35V33.88Q39.94 35.33 38.92 36.35Q37.9 37.38 36.49 37.38Z",
        "M70.51 37.73Q65.11 37.73 61.62 34.31Q58.13 30.89 58.13 25.66Q58.13 20.37 61.62 16.97Q65.12 13.57 70.51 13.57Q75.89 13.57 79.38 16.99Q82.88 20.4 82.88 25.66Q82.88 30.89 79.4 34.31Q75.91 37.73 70.51 37.73ZM70.51 31.86Q72.92 31.86 74.56 30.12Q76.19 28.37 76.19 25.65Q76.19 22.89 74.55 21.16Q72.91 19.44 70.51 19.44Q68.09 19.44 66.46 21.17Q64.82 22.9 64.82 25.65Q64.82 28.37 66.45 30.12Q68.07 31.86 70.51 31.86Z",
        "M89.39 46.72Q87.97 46.72 86.95 45.69Q85.93 44.67 85.93 43.22V17.26Q85.93 15.89 86.92 14.86Q87.92 13.83 89.29 13.83Q90.59 13.83 91.54 14.68Q92.49 15.52 92.49 16.45V18.7L91 17.15L92.56 17.15Q93.59 15.55 95.54 14.56Q97.49 13.58 100 13.58Q104.57 13.58 107.52 16.85Q110.48 20.12 110.48 25.58Q110.47 30.94 107.49 34.33Q104.51 37.73 99.91 37.73Q97.59 37.73 95.72 36.83Q93.86 35.93 92.9 34.48L92.84 34.43V43.22Q92.84 44.67 91.82 45.69Q90.8 46.72 89.39 46.72ZM98.2 31.91Q100.57 31.91 102.13 30.17Q103.7 28.42 103.7 25.65Q103.7 22.81 102.12 21.09Q100.54 19.38 98.2 19.38Q95.85 19.38 94.26 21.12Q92.68 22.85 92.68 25.65Q92.68 28.4 94.26 30.16Q95.84 31.91 98.2 31.91Z",
        "M116.97 37.38Q115.55 37.38 114.53 36.35Q113.51 35.33 113.51 33.88V17.28Q113.51 15.91 114.48 14.92Q115.45 13.93 116.8 13.93Q118.2 13.93 119.17 14.87Q120.14 15.81 120.14 17.09V18.39L119.53 17.59L120.25 17.61Q121.22 15.83 123.18 14.7Q125.15 13.57 127.49 13.57Q129.87 13.57 131.73 14.68Q133.59 15.79 134.38 17.73Q135.75 15.6 137.75 14.59Q139.75 13.57 142.11 13.57Q146.15 13.57 148.23 15.9Q150.32 18.22 150.32 22.38V33.9Q150.32 35.33 149.3 36.35Q148.28 37.38 146.88 37.38Q145.47 37.38 144.45 36.35Q143.43 35.33 143.43 33.9V23.76Q143.43 21.53 142.49 20.4Q141.55 19.28 139.67 19.28Q137.83 19.28 136.6 20.72Q135.37 22.15 135.37 24.36V33.84Q135.37 35.3 134.35 36.34Q133.33 37.38 131.92 37.38Q130.5 37.38 129.48 36.34Q128.46 35.3 128.46 33.84V23.77Q128.46 21.55 127.51 20.41Q126.56 19.26 124.7 19.26Q122.86 19.26 121.64 20.73Q120.42 22.19 120.42 24.39V33.88Q120.42 35.33 119.4 36.35Q118.38 37.38 116.97 37.38Z",
        "M165.3 37.72Q159.63 37.72 156.38 34.37Q153.13 31.02 153.13 25.73Q153.13 20.46 156.44 17.05Q159.76 13.63 165.18 13.63Q170.06 13.63 173.24 16.87Q176.41 20.12 176.41 24.68Q176.41 24.68 176.41 24.68Q176.41 24.68 176.41 24.68Q176.41 26.04 175.59 26.96Q174.77 27.88 172.79 27.88H156.37V22.83H169.94Q169.62 21.02 168.42 19.98Q167.21 18.94 165.17 18.94Q162.79 18.94 161.28 20.68Q159.78 22.41 159.78 25.48Q159.78 28.84 161.43 30.76Q163.07 32.68 166.1 32.68Q167.73 32.68 169 32.06Q170.27 31.44 171.08 30.54Q171.82 29.67 172.78 29.63Q173.73 29.6 174.54 30.29Q175.37 30.99 175.41 31.99Q175.44 32.98 174.69 33.86Q173.32 35.46 170.9 36.59Q168.48 37.72 165.3 37.72Z",
        // The parts of a letter overlap.
    ).map { path(it, PathFillType.NonZero) }
}

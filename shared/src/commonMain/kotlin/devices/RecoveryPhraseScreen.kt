package at.quickme.shopme.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import at.quickme.shopme.AppSession
import at.quickme.shopme.onboarding.OnboardingLayout
import at.quickme.shopme.hiddenInReplays
import at.quickme.shopme.resources.Res
import at.quickme.shopme.resources.back
import at.quickme.shopme.resources.phrase_done
import at.quickme.shopme.resources.phrase_empty
import at.quickme.shopme.resources.phrase_text
import at.quickme.shopme.resources.phrase_title
import io.github.bierdav.schmaeh.compose.schmaehString

/** Shows [AppSession.revealedPhrase] once. */
@Composable
fun RecoveryPhraseScreen(onDone: () -> Unit) {
    val words = AppSession.revealedPhrase?.split(" ").orEmpty()
    OnboardingLayout(
        title = schmaehString(Res.string.phrase_title),
        subtitle = schmaehString(Res.string.phrase_text),
    ) {
        if (words.isEmpty()) {
            Text(schmaehString(Res.string.phrase_empty), style = MaterialTheme.typography.bodyMedium)
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().hiddenInReplays(),
            ) {
                androidx.compose.foundation.layout.Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // Two columns: 1–12 and 13–24, read top to bottom.
                    val half = (words.size + 1) / 2
                    for (row in 0 until half) {
                        Row {
                            PhraseWord(row + 1, words[row], Modifier.weight(1f))
                            words.getOrNull(row + half)?.let { PhraseWord(row + half + 1, it, Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text(if (words.isEmpty()) schmaehString(Res.string.back) else schmaehString(Res.string.phrase_done))
        }
    }
}

@Composable
private fun PhraseWord(number: Int, word: String, modifier: Modifier) {
    Row(modifier) {
        Text(
            "$number.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(32.dp),
        )
        Text(word, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
    }
}

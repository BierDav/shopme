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

/** Shows [AppSession.revealedPhrase] once. */
@Composable
fun RecoveryPhraseScreen(onDone: () -> Unit) {
    val words = AppSession.revealedPhrase?.split(" ").orEmpty()
    OnboardingLayout(
        title = "Your recovery phrase",
        subtitle = "Write these 24 words down and keep them safe. They unlock your list on a new " +
            "device. Anyone who has them can read your list, and shopme can't show them again " +
            "without your passkey.",
    ) {
        if (words.isEmpty()) {
            Text("Nothing to show.", style = MaterialTheme.typography.bodyMedium)
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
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
            Text(if (words.isEmpty()) "Back" else "I wrote it down")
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

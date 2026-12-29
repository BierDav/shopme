package at.quickme.shopme

import androidx.compose.ui.window.ComposeUIViewController

fun ViewController() = ComposeUIViewController { App() }.also { startSentry() }

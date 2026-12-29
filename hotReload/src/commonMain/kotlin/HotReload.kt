package at.quickme.shopme.hotreload

import androidx.compose.runtime.Composable
import at.quickme.overdub.app.OverdubApp
import at.quickme.overdub.dev.OverdubDev

/** Shows every saved change of `shared` while `overdub dev` runs, see the README. */
@Composable
fun HotReload(content: @Composable () -> Unit) = OverdubDev(OverdubApp, content = content)

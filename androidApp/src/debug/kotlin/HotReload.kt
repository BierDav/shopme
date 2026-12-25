package at.quickme.shopme

import androidx.compose.runtime.Composable
import at.quickme.overdub.app.OverdubApp
import at.quickme.overdub.dev.OverdubDev

/** Shows every saved change of `shared` while `overdub dev` runs, see the README. */
@Composable
internal fun HotReload(content: @Composable () -> Unit) = OverdubDev(OverdubApp, content = content)

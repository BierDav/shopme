package at.quickme.shopme

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

/** Shows every saved change of `shared` while `overdub dev` runs, see the README. */
@Composable
internal fun HotReload(content: @Composable () -> Unit) {
    // Android only asks if the user has not decided yet.
    val permission = rememberLauncherForActivityResult(RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 37) permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }
    at.quickme.shopme.hotreload.HotReload(content)
}

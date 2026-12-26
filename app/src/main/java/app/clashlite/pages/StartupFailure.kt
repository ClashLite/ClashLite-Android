package app.clashlite.pages

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import app.clashlite.R
import app.clashlite.demo.DemoState
import app.clashlite.ui.*
import app.clashlite.vpn.installGeo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun StartupFailure(state: DemoState) {
    val context = LocalContext.current
    var downloading by remember { mutableStateOf(false) }
    var feedback by remember { mutableIntStateOf(0) }
    val close = { state.startupFailure = 0 }
    LaunchedEffect(downloading) {
        if (!downloading) return@LaunchedEffect
        val ok = withContext(Dispatchers.IO) { runCatching { context.installGeo() }.isSuccess }
        feedback = if (ok) R.string.geo_ready else R.string.geo_fail
        downloading = false
    }
    LiteDialog(tr(R.string.start_failed),close) {
        if (feedback != R.string.geo_ready) Text(tr(state.startupFailure))
        if (feedback != 0) Caption(tr(feedback))
        if (state.startupFailure == R.string.start_geo && feedback != R.string.geo_ready) {
            LiteAction({ downloading = true },enabled = !downloading && !state.busy) {
                Text(tr(if (downloading) R.string.testing else R.string.geo_install))
            }
        }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({ close(); if (!state.running) state.toggleService() },
                enabled = !downloading && !state.busy && state.synced) { Text(tr(R.string.start_retry)) }
        }
    }
}

package app.clashlite.pages

import androidx.compose.foundation.layout.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.Text
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import android.os.SystemClock
import app.clashlite.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import app.clashlite.R
import app.clashlite.ui.*
import kotlinx.coroutines.delay

internal class DebugTaps {
    private var last = 0L
    private var count = 0

    fun tap(now: Long): Boolean {
        if (now - last !in 0L..1200L) count = 0
        last = now
        if (++count < 5) return false
        count = 0
        return true
    }
}

private enum class Preview { Notes, Download, Install, TileOff, TileOn }

@Composable
private fun DebugTools(say: (String) -> Unit, close: () -> Unit) {
    var page by remember { mutableStateOf<Preview?>(null) }
    val exit = { page = null }
    val finished = tr(R.string.debug_done)
    val message = tr(R.string.debug_preview)
    ToolDialog(tr(R.string.debug_tools), close, secure = true) {
        Caption(tr(R.string.debug_scope))
        SectionTitle(R.drawable.ic_refresh, tr(R.string.about_section_updates))
        PrefLink(tr(R.string.app_notes)) { page = Preview.Notes }
        PrefLink(tr(R.string.debug_download)) { page = Preview.Download }
        PrefLink(tr(R.string.debug_install)) { page = Preview.Install }
        Spacer(Modifier.height(6.dp))
        SectionTitle(R.drawable.ic_tile_cat, tr(R.string.pref_shortcuts))
        PrefLink(tr(R.string.off)) { page = Preview.TileOff }
        PrefLink(tr(R.string.connected)) { page = Preview.TileOn }
        Spacer(Modifier.height(6.dp))
        SectionTitle(R.drawable.ic_flash, tr(R.string.latency))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(-1, 42, 165, 360, 650, 0).forEach { DelayLabel(it) }
        }
        SettingDivider()
        SettingAction("Toast", tr(R.string.debug_show)) { say(message) }
        val mismatch = tr(R.string.app_mismatch)
        SettingAction(tr(R.string.debug_mismatch), tr(R.string.debug_show)) { say("$message · $mismatch") }
    }
    when (page) {
        Preview.TileOff, Preview.TileOn -> TilePrompt(page == Preview.TileOn, false, true, exit) {
            exit()
            say(finished)
        }
        Preview.Notes, Preview.Download, Preview.Install -> {
            var mirror by remember { mutableIntStateOf(0) }
            val simulated = remember { java.util.concurrent.atomic.AtomicLong() }
            val size = 26_064_461L
            LaunchedEffect(page) {
                if (page == Preview.Download) {
                    for (step in 1..80) {
                        delay(100)
                        simulated.set(size * step * step / 6400)
                    }
                    delay(700)
                    page = Preview.Install
                }
            }
            UpdatePrompt("0.1.1", size, tr(R.string.debug_notes), page == Preview.Install,
                page == Preview.Download, simulated::get, mirror, { mirror = it }, true, exit) {
                if (page == Preview.Notes) page = Preview.Download
                else {
                    exit()
                    say(finished)
                }
            }
        }
        null -> Unit
    }
}

@Composable
internal fun DebugGate(say: (String) -> Unit, close: () -> Unit) {
    val activity = LocalActivity.current as ComponentActivity
    val lifecycle = activity.lifecycle
    val prefs = remember(activity) { activity.getSharedPreferences("debug-access", 0) }
    val scope = rememberCoroutineScope()
    var unlocked by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var blockedUntil by remember { mutableLongStateOf(prefs.getLong("until", 0L)) }
    var seconds by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                unlocked = false
                password = ""
                close()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(blockedUntil) {
        do {
            seconds = remainingWait(blockedUntil, SystemClock.elapsedRealtime())
            if (seconds > 0) delay(250)
        } while (seconds > 0)
    }
    if (unlocked) return DebugTools(say, close)
    val incorrect = tr(R.string.debug_wrong)
    LiteDialog(tr(R.string.debug_tools), close, tr(R.string.cancel), secure = true) {
        LiteField(password, tr(R.string.debug_password), secret = true) {
            if (!checking && seconds == 0) password = it.take(128)
        }
        if (seconds > 0) Caption(tr(R.string.debug_wait, seconds), palette.error)
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({
                if (checking || remainingWait(blockedUntil, SystemClock.elapsedRealtime()) > 0) return@LiteAction
                val input = password.toCharArray()
                password = ""
                checking = true
                scope.launch {
                    val valid = try {
                        withContext(Dispatchers.Default) { verifyDebugAccess(input, BuildConfig.DEBUG_VERIFIER) }
                    } finally {
                        input.fill(0.toChar())
                        checking = false
                    }
                    if (valid) {
                        prefs.edit().clear().apply()
                        unlocked = true
                    } else {
                        val failures = prefs.getInt("failures", 0) + 1
                        if (failures >= 5) {
                            blockedUntil = SystemClock.elapsedRealtime() + 30000
                            prefs.edit().putLong("until", blockedUntil).putInt("failures", 0).apply()
                        } else {
                            prefs.edit().putInt("failures", failures).apply()
                            say(incorrect)
                        }
                    }
                }
            }, enabled = password.isNotEmpty() && !checking && seconds == 0) {
                if (checking) androidx.compose.material3.CircularProgressIndicator(
                    Modifier.size(18.dp), color = androidx.compose.material3.LocalContentColor.current, strokeWidth = 2.dp)
                else Text(tr(R.string.confirm))
            }
        }
    }
}

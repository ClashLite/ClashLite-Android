package app.clashlite.pages

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.activity.ComponentActivity
import androidx.compose.ui.res.stringResource as tr
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun Changes(before: Profile, after: Profile) {
    val changes = remember(before, after) {
        val old = before.directory.associateBy { it.name }
        val next = after.directory.associateBy { it.name }
        val added = next.keys - old.keys
        val removed = old.keys - next.keys
        val changed = next.keys.intersect(old.keys).count { name ->
            val a = old.getValue(name)
            val b = next.getValue(name)
            a.protocol != b.protocol || a.udp != b.udp
        }
        val routes = (before.routes.keys + after.routes.keys).count { before.routes[it] != after.routes[it] }
        listOf(added.size, removed.size, changed, routes, (before.favorites.size - after.favorites.size).coerceAtLeast(0))
    }
    Caption(tr(R.string.node_changes) + " · +" + changes[0] + "  −" + changes[1])
    Caption(tr(R.string.transport_changes) + " · " + changes[2])
    Caption(tr(R.string.changed_routes) + " · " + changes[3])
    if (changes[4] > 0) Caption(tr(R.string.lost_stars) + " · " + changes[4], palette.error)
    if (before.dns != after.dns) Caption(tr(R.string.dns_changed))
}

// 只在用户主动查看时打开本地原文。离开前台清空草稿，避免配置进入系统恢复状态。
@Composable
internal fun LocalConfig(state: DemoState, profile: Profile, close: () -> Unit, say: (String) -> Unit) {
    val lifecycle = (LocalActivity.current as ComponentActivity).lifecycle
    var draft by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Profile?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val saved = tr(R.string.saved)
    DisposableEffect(lifecycle) {
        val watcher = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                draft = null
                preview = null
                close()
            }
        }
        lifecycle.addObserver(watcher)
        onDispose { lifecycle.removeObserver(watcher) }
    }
    LiteDialog(tr(R.string.edit_yaml), close, tr(R.string.cancel), secure = true) {
        Caption(tr(R.string.yaml_warning))
        val text = draft
        val candidate = preview
        when {
            busy -> Caption(tr(R.string.testing))
            candidate != null -> {
                Changes(profile, candidate)
                DialogFooter(divided = true) {
                    LiteTool({ preview = null }) { Text(tr(R.string.edit)) }
                    LiteAction({
                        val current = state.profiles.find { it.id == profile.id }
                        when {
                            state.busy || state.running -> state.warn(R.string.stop_before_change)
                            current != profile -> state.warn(R.string.conflict)
                            else -> {
                                state.save(candidate, true)
                                close()
                                say(saved)
                            }
                        }
                    }) { Text(tr(R.string.save)) }
                }
            }
            text == null -> LiteTool({
                busy = true
                scope.launch {
                    val raw = withContext(Dispatchers.IO) {
                        runCatching {
                            val data = LinkVault.open(requireNotNull(profile.subscription?.sealedNodes))
                            require(data.toByteArray().size <= YAML_LIMIT && inspect(data, 1) != null)
                            data
                        }.getOrNull()
                    }
                    draft = raw
                    if (raw == null) state.warn(R.string.yaml_unavailable)
                    busy = false
                }
            }, icon = R.drawable.ic_eye) { Text(tr(R.string.reveal_yaml)) }
            else -> {
                LiteField(text, "YAML", minLines = 6, maxLines = 14) {
                    error = if (it.length > YAML_LIMIT) R.string.check_fail else 0
                    if (error == 0) draft = it
                }
                DialogFooter(divided = true) {
                    LiteTool(close) { Text(tr(R.string.cancel)) }
                    LiteAction({
                        busy = true
                        scope.launch {
                            val next = withContext(Dispatchers.IO) {
                                runCatching {
                                    require(text.toByteArray().size <= YAML_LIMIT)
                                    val result = requireNotNull(resolveImport(text, 1))
                                    val data = Subscription(result.entries, sealedNodes = result.sealedNodes,
                                        selectors = result.selectors)
                                    profile.refreshed(data, System.currentTimeMillis())
                                }.getOrNull()
                            }
                            if (next == null) state.log(R.string.yaml_invalid, false)
                            state.warn(if (next == null) R.string.yaml_invalid else R.string.check_pass)
                            preview = next
                            busy = false
                        }
                    }, enabled = text.isNotBlank() && error != R.string.check_fail) {
                        Text(tr(R.string.review_changes))
                    }
                }
            }
        }
        if (error != 0) Caption(tr(error), palette.error)
    }
}

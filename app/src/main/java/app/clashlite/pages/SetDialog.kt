package app.clashlite.pages

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import kotlinx.coroutines.*

@Composable
internal fun SetDialog(state: DemoState, p: Profile, ids: List<Int>, targets: List<String>,
                       close: () -> Unit, say: (String) -> Unit, initial: Int = 0) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember(p.ruleSets) { mutableIntStateOf(initial.coerceIn(0, p.ruleSets.size)) }
    var busy by remember { mutableStateOf(false) }
    LiteDialog(tr(R.string.rule_sets), close, tr(R.string.cancel), secure = true) {
        if (!busy) ChoiceMenu(tr(R.string.rule_sets), listOf(tr(R.string.add)) + p.ruleSets.map { it.name }, selected) {
            selected = it
        }
        val item = p.ruleSets.getOrNull(selected - 1)
        key(item, p.subscription?.sealedNodes) {
            var name by remember { mutableStateOf(item?.name.orEmpty()) }
            var link by remember { mutableStateOf("") }
            var behavior by remember { mutableIntStateOf(item?.let { setBehaviors.indexOf(it.behavior) } ?: 0) }
            var format by remember { mutableIntStateOf(item?.let { setFormats.indexOf(it.format) } ?: 0) }
            var target by remember { mutableIntStateOf(p.routes["set:$name"] ?: 1) }
            var remove by remember { mutableStateOf(false) }
            if (busy) {
                Caption(tr(R.string.testing))
            } else {
                val valid = setNameValid(name) && (item != null || p.ruleSets.none { it.name == name })
                fun commit(next: Profile?) {
                    when {
                        next == null -> say(context.getString(R.string.verify_fail))
                        state.profile != p || state.busy -> say(context.getString(R.string.conflict))
                        else -> {
                            state.save(next,true)
                            close()
                            say(context.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
                        }
                    }
                }
                if (item == null) LiteField(name, tr(R.string.name), error = name.isNotEmpty() && !valid) { name = it.take(48) }
                else Caption((if (item.format == "mrs") "MRS" else item.count.toString()) + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.updated)))
                LiteField(link, if (item == null) "HTTPS" else tr(R.string.replace_set_url)) { link = it.trim().take(8192) }
                ChoiceMenu(tr(R.string.set_behavior), setBehaviors, behavior) {
                    behavior = it
                    if (it == 2 && format == 2) format = 0
                }
                ChoiceMenu(tr(R.string.set_format), if (behavior == 2) setFormats.take(2) else setFormats, format) {
                    format = it
                }
                if (format == 2) Caption(tr(R.string.rule_mrs_hint))
                ChoiceMenu(tr(R.string.destination),targets,ids.indexOf(target).coerceAtLeast(0), searchable = true) { target = ids[it] }
                Caption(tr(R.string.set_note))
                val same = item != null && link.isEmpty() && item.format == setFormats[format] &&
                    item.behavior == setBehaviors[behavior]
                if (!remove && item != null && same && target in ids && target != p.routes["set:$name"]) {
                    LiteTool({ commit(p.withSet(item,target)) }) { Text(tr(R.string.apply_rules)) }
                }
                if (item != null && remove) {
                    Caption(tr(R.string.set_confirm), palette.error)
                    DialogFooter(divided = true) {
                        LiteTool({ remove = false }) { Text(tr(R.string.cancel)) }
                        LiteTool({ commit(p.removeSet(name)) }, tone = Tone.Danger) { Text(tr(R.string.remove)) }
                    }
                } else {
                    DialogFooter(divided = true, leading = if (item != null) {
                        { IconTool(R.drawable.ic_delete_02, tr(R.string.remove), danger = true) { remove = true } }
                    } else null) {
                        LiteTool(close) { Text(tr(R.string.cancel)) }
                        LiteAction({
                            busy = true
                            scope.launch {
                                val next = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val url = link.ifEmpty { LinkVault.open(requireNotNull(item).link) }
                                        p.withSet(fetchSet(name,url,setFormats[format],setBehaviors[behavior]),target)
                                    }.getOrNull()
                                }
                                busy = false
                                commit(next)
                            }
                        }, enabled = valid && (item != null || link.isNotBlank()) && !state.busy) {
                            Text(tr(if (same) R.string.refresh else R.string.apply_rules))
                        }
                    }
                }
            }
        }
    }
}

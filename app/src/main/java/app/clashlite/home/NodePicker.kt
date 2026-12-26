package app.clashlite.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.pages.DelayLabel
import app.clashlite.ui.*

internal fun Profile.quickNodes(): List<Int> {
    val group = pool
    if (group != null) return if (group.kind == 0) group.members else emptyList()
    // 默认出口不能同时充当依赖它的链式代理中的其他一跳。
    val reserved = groups.filter { it.entry }.flatMap { it.members }.toSet()
    return nodes.filterNot { it in reserved }
}

@Composable
internal fun NodePicker(state: DemoState, profile: Profile, close: () -> Unit, manage: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val candidates = remember(profile) { profile.quickNodes() }
    val matches = remember(candidates, profile, query, context) {
        val term = query.trim()
        if (term.isEmpty()) candidates else candidates.filter { i ->
            val node = profile.directory[i]
            listOf(node.name, node.flag, node.city, node.transport, context.getString(node.country))
                .any { it.contains(term, ignoreCase = true) }
        }
    }
    LiteDialog(tr(R.string.choose_exit_node), close, tr(R.string.cancel), secure = true) {
        if (candidates.isEmpty()) {
            Caption(tr(R.string.managed_exit))
        } else {
            LiteField(query, tr(R.string.search_nodes), search = true) { query = it.take(128) }
            val list = rememberLazyListState()
            LaunchedEffect(query) {
                list.scrollToItem(if (query.isBlank()) matches.indexOf(profile.exit).coerceAtLeast(0) else 0)
            }
            if (matches.isEmpty()) EmptyHint(tr(R.string.no_results))
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp).selectableGroup(), state = list,
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(matches, key = { it }) { i ->
                    val node = profile.directory[i]
                    val current = i == profile.exit
                    Row(Modifier.fillMaxWidth().optionHover()
                        .background(if (current) palette.primaryContainer else Color.Transparent, controlShape)
                        .selectable(current, enabled = state.synced && !state.busy, role = Role.RadioButton) {
                            if (!current && state.profile === profile) state.chooseNode(i)
                            close()
                        }.heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(node.flag, fontSize = 18.sp)
                        Column(Modifier.weight(1f)) {
                            Text(node.name.removePrefix(node.flag).trim().ifBlank { node.name }, fontSize = 14.sp,
                                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Caption(node.transport)
                        }
                        DelayLabel(node.delay(state.round))
                        if (current) Glyph(R.drawable.ic_tick_02, size = 17.dp, tint = palette.onPrimaryContainer)
                    }
                }
            }
        }
        DialogFooter(divided = true) {
            LiteTool(manage, icon = R.drawable.ic_server_stack_01) { Text(tr(R.string.manage_exit_groups)) }
        }
    }
}

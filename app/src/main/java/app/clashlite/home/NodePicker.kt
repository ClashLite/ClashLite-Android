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
    LiteDialog(tr(R.string.choose_exit_node), close, tr(R.string.cancel), secure = true) {
        NodeChoices(state, profile, close, Modifier.heightIn(max = 340.dp))
        DialogFooter(divided = true) {
            LiteTool(manage, icon = R.drawable.ic_server_stack_01) { Text(tr(R.string.manage_exit_groups)) }
        }
    }
}

internal fun selectedFirst(nodes: List<Int>, selected: Int): List<Int> =
    if (nodes.firstOrNull() == selected || selected !in nodes) nodes else listOf(selected) + nodes.filterNot { it == selected }

@Composable
internal fun NodeChoices(state: DemoState, profile: Profile, close: () -> Unit, listBounds: Modifier,
                         manage: (() -> Unit)? = null) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val inline = manage != null
    val candidates = remember(profile, inline) {
        val nodes = profile.quickNodes()
        if (inline) selectedFirst(nodes, profile.exit) else nodes
    }
    val matches = remember(candidates, profile, query, context) {
        val term = query.trim()
        if (term.isEmpty()) candidates else candidates.filter { i ->
            val node = profile.directory[i]
            listOf(node.name, node.flag, node.city, node.transport, context.getString(node.country))
                .any { it.contains(term, ignoreCase = true) }
        }
    }
    if (candidates.isEmpty()) {
        Caption(tr(R.string.managed_exit))
        if (manage != null) LiteTool(manage, icon = R.drawable.ic_server_stack_01) { Text(tr(R.string.manage_exit_groups)) }
    } else {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                LiteField(query, tr(R.string.search_nodes), search = true) { query = it.take(128) }
            }
            if (manage != null) IconTool(R.drawable.ic_server_stack_01, tr(R.string.manage_exit_groups), onClick = manage)
        }
        Spacer(Modifier.height(12.dp))
        val list = rememberLazyListState()
        LaunchedEffect(query) {
            list.scrollToItem(if (!inline && query.isBlank()) matches.indexOf(profile.exit).coerceAtLeast(0) else 0)
        }
        if (matches.isEmpty()) EmptyHint(tr(R.string.no_results))
        else LazyColumn(listBounds.fillMaxWidth().selectableGroup(), state = list,
            verticalArrangement = Arrangement.spacedBy(if (inline) 6.dp else 3.dp)) {
            items(matches, key = { it }) { i ->
                val node = profile.directory[i]
                val current = i == profile.exit
                Row(Modifier.fillMaxWidth().optionHover()
                    .background(if (current) palette.primaryContainer else if (inline) palette.surfaceContainerLow else Color.Transparent, controlShape)
                    .selectable(current, enabled = state.synced && !state.busy, role = Role.RadioButton) {
                        if (!current && state.profile === profile) state.chooseNode(i)
                        close()
                    }.heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = if (inline) 10.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(node.flag, fontSize = 18.sp)
                    Column(Modifier.weight(1f)) {
                        Text(node.name.removePrefix(node.flag).trim().ifBlank { node.name }, fontSize = 14.sp,
                            fontWeight = if (inline && current) FontWeight.SemiBold else FontWeight.Medium,
                            lineHeight = 20.sp, maxLines = if (inline && i == matches.first()) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis)
                        if (inline) {
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Caption(node.transport)
                                DelayLabel(node.delay(state.round))
                            }
                        } else Caption(node.transport)
                    }
                    if (!inline) DelayLabel(node.delay(state.round))
                    if (current) Glyph(R.drawable.ic_tick_02, size = 17.dp, tint = palette.onPrimaryContainer)
                }
            }
        }
    }
}

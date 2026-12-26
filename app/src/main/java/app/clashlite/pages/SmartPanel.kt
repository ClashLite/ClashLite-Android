package app.clashlite.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

@Composable
internal fun routeLabels(p: Profile): List<String> {
    val node = tr(R.string.fixed_node)
    val group = tr(R.string.group)
    val source = tr(R.string.rule_source)
    val selectors = p.subscription?.selectors.orEmpty()
    val defaults = listOf(tr(R.string.direct), tr(R.string.proxy), tr(R.string.block))
    return remember(p.groups, p.nodes, p.directory, node, group, defaults, selectors, source) {
        defaults + p.groups.map { "$group · ${it.name}" } + p.nodes.map { "$node · ${p.directory[it].name}" } +
            selectors.map { "$source · ${it.name}" }
    }
}

@Composable
private fun SmartPath(label: String, destination: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.onSurfaceVariant)
        Text(destination, Modifier.weight(1.2f), fontSize = 14.sp, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis, color = palette.onPrimaryContainer)
    }
}

private data class SmartDraft(val mode: Int, val target: Int, val prefer: Boolean,
                              val apps: Boolean, val dns: Boolean, val auto: Boolean)

@Composable
internal fun SmartPanel(state: DemoState, p: Profile, ids: List<Int>,
                        labels: List<String>, say: (String) -> Unit) {
    val saved = SmartDraft(p.preset, p.proxy, p.preferSmart, p.smartApps, p.smartDns, p.autoRules)
    var draft by remember(p.id, saved, p.subscription?.sealedNodes, p.groups.map { it.id }) { mutableStateOf(saved) }
    val context = LocalContext.current
    ChoiceMenu(tr(R.string.route_plan),listOf(tr(R.string.mode_original), tr(R.string.mode_mainland), tr(R.string.mode_overseas)), draft.mode) { mode ->
        if (mode != draft.mode) draft = draft.copy(mode = mode, target = 1,
            auto = if (draft.mode == 0) true else draft.auto)
    }
    if (draft.mode == 0) Caption(tr(R.string.original_scope))
    if (draft.mode != 0) {
        val valid = remember(ids) { ids.indices.filter { ids[it] != 0 && ids[it] != 2 } }
        val selected = ids.indexOf(draft.target)
        val target = labels.getOrNull(selected) ?: tr(R.string.none)
        val pathShape = RoundedCornerShape(14.dp)
        Column(Modifier.fillMaxWidth().background(palette.surfaceContainerLow, pathShape)
            .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SmartPath(tr(R.string.cn_scope), if (draft.mode == 1) labels[0] else target)
            SmartPath(tr(R.string.outside_scope), if (draft.mode == 1) target else labels[0])
        }
        val options = remember(valid, labels) { valid.map { labels[it] } }
        ChoiceMenu(tr(R.string.rule_target), options, valid.indexOf(selected).coerceAtLeast(0), searchable = true) {
            draft = draft.copy(target = ids[valid[it]])
        }
        SettingDivider()
        Toggle(tr(R.string.auto_app_rules), draft.apps) { draft = draft.copy(apps = it) }
        SettingDivider()
        Toggle(tr(R.string.prefer_smart_rules), draft.prefer) { draft = draft.copy(prefer = it) }
        SettingDivider()
        Toggle(tr(R.string.smart_dns), draft.dns) { draft = draft.copy(dns = it) }
        if (draft.dns && p.dns.isNotBlank()) Caption(tr(R.string.custom_first))
        SettingDivider()
        Toggle(tr(R.string.auto_update), draft.auto) { draft = draft.copy(auto = it) }
    }
    Spacer(Modifier.height(8.dp))
    if (draft != saved) DialogFooter(divided = true) {
        LiteTool({ draft = saved }) { Text(tr(R.string.cancel)) }
        LiteAction({
            if (state.profile != p) say(context.getString(R.string.conflict))
            else {
                state.save(p.copy(preset = draft.mode, proxy = draft.target, preferSmart = draft.prefer,
                    smartApps = draft.apps, smartDns = draft.dns, autoRules = draft.mode != 0 && draft.auto), true)
                say(context.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
            }
        }, enabled = !state.busy && draft.target in ids) { Text(tr(R.string.apply_rules)) }
    }
}

@Composable
internal fun RuleOrderDialog(state: DemoState, p: Profile, close: () -> Unit, say: (String) -> Unit) {
    val context = LocalContext.current
    var order by remember(p.routes, p.routeOrder) { mutableStateOf(p.routeOrder) }
    val rows = remember(order, p.routes) { orderedRoutes(p.routes, order) }
    LiteDialog(tr(R.string.order_rules), close, tr(R.string.cancel), secure = true) {
        LiteTool({ order = emptyList() }) { Text(tr(R.string.source_default)) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            itemsIndexed(rows, key = { _, name -> name }) { i, name ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${i + 1} · " + ruleTypes.getValue(name.substringBefore(':')) + " · " + name.substringAfter(':'),
                        Modifier.weight(1f),
                        fontSize = 14.sp
                    )
                    IconTool(R.drawable.ic_arrow_up_01, tr(R.string.move_up), i > 0) { order = rows.move(i, i - 1) }
                    IconTool(R.drawable.ic_arrow_down_01, tr(R.string.move_down), i < rows.lastIndex) { order = rows.move(i, i + 1) }
                }
            }
        }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({
                if (state.profile != p) say(context.getString(R.string.conflict))
                else {
                    state.save(p.copy(routeOrder = order), true)
                    close()
                    say(context.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
                }
            }, enabled = order != p.routeOrder && !state.busy) { Text(tr(R.string.apply_rules)) }
        }
    }
}

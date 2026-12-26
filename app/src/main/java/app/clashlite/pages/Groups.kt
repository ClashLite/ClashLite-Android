package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

private val kinds = listOf(R.string.manual, R.string.auto, R.string.failover, R.string.rotation, R.string.chains, R.string.balance)

@Composable
internal fun NodeHeader(state: DemoState, p: Profile, edit: (Pool) -> Unit) {
    val active = p.pool
    val newId = p.nextGroupId()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val inline = maxWidth >= 600.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column {
            PageHeader(Page.Nodes) {
                if (inline) GroupTabs(state, p, Modifier.fillMaxWidth(.58f).padding(end = 8.dp))
                if (active != null && !active.builtin) {
                    IconTool(R.drawable.ic_sliders_horizontal, tr(R.string.edit)) { edit(active) }
                }
                IconTool(R.drawable.ic_plus_sign, tr(R.string.groups_edit)) {
                    edit(Pool(newId, "", 0, emptyList(), 0))
                }
                IconTool(R.drawable.ic_link_01, tr(R.string.chains)) {
                    edit(Pool(newId, "", CHAIN, emptyList(), 0))
                }
            }
            if (!inline) GroupTabs(state, p, Modifier.fillMaxWidth().padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun GroupTabs(state: DemoState, p: Profile, modifier: Modifier) {
    val custom = p.groups.filterNot { it.builtin }
    val options = listOf(tr(R.string.auto), tr(R.string.balance), "PROXY") + custom.map { it.name }
    val ids = listOf(AUTO_GROUP, BALANCED_GROUP, 0) + custom.map { it.id }
    ScrollableSegments(options, ids.indexOf(p.active).coerceAtLeast(0), modifier, compact = true, onCanvas = true) { idx ->
        if (p.active != ids[idx]) state.save(p.activateGroup(ids[idx], options[idx]))
    }
}

internal fun Profile.nextGroupId() = (groups.filterNot { it.builtin }.maxOfOrNull { it.id } ?: 2).coerceAtLeast(2) + 1

@Composable
internal fun GroupEditor(state: DemoState, p: Profile, g: Pool, say: (String) -> Unit, close: () -> Unit) {
    val saved = tr(R.string.saved)
    val removed = tr(R.string.removed)
    var deleting by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(g.name) }
    var kind by remember { mutableIntStateOf(g.kind) }
    var members by remember { mutableStateOf(g.members) }
    var entry by remember { mutableStateOf(g.entry) }
    var seconds by remember { mutableStateOf(g.seconds.toString()) }
    var periodic by remember { mutableStateOf(g.periodic) }
    val chain = kind == CHAIN
    val seed = Pool(g.id, name.trim(), kind, members, g.selected.takeIf { it in members } ?: members.firstOrNull() ?: 0,
        entry, if (kind in 1..3 && periodic) seconds.toIntOrNull() ?: 0 else 300, periodic = kind in 1..3 && periodic)
    val next = if (members.isEmpty()) seed else seed.copy(selected = seed.pick(state.round, p.directory))
    val valid = next.valid(p)
    val editing = p.groups.any { it.id == g.id }
    LiteDialog(tr(if (chain) R.string.chains else R.string.groups_edit), { close() }, tr(R.string.cancel)) {
        if (state.running || state.busy) Caption(tr(R.string.stop_before_change))
        Entry(name, R.string.name) { name = it }
        if (chain) {
            Caption(tr(R.string.chain_note))
            Toggle(tr(R.string.entry_group), entry) {
                entry = it
                if (it) members = members - p.node
            }
        } else {
            val strategies = listOf(0, 1, 2, 3, BALANCE)
            ChoiceMenu(tr(R.string.strategy), strategies.map { tr(kinds[it]) }, strategies.indexOf(kind)) { kind = strategies[it] }
            if (kind == BALANCE) Caption(tr(R.string.balance_hint))
            if (kind in 1..3) {
                Caption(tr(R.string.probe_selection))
                Toggle(tr(R.string.periodic_test), periodic) { periodic = it }
                if (periodic) Entry(seconds, R.string.test_interval, seconds.toIntOrNull() !in 1..86400) { seconds = it.trim() }
            }
        }
        Caption(tr(R.string.members) + " · " + (members.size + if (entry) 1 else 0))
        if (entry) Text(tr(R.string.default_proxy_group) + " → " + p.directory[p.node].name)
        members.forEachIndexed { index, id ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.directory[id].name, Modifier.weight(1f), fontSize = 14.sp)
                IconTool(R.drawable.ic_arrow_up_01, tr(R.string.move_up), index > 0) { members = members.move(index, index - 1) }
                IconTool(R.drawable.ic_arrow_down_01, tr(R.string.move_down), index < members.lastIndex) { members = members.move(index, index + 1) }
                IconTool(R.drawable.ic_cancel_01, tr(R.string.remove), danger = true) { members = members - id }
            }
        }
        val choices = p.nodes.filter { it !in members && !(entry && it == p.node) }
        if (choices.isNotEmpty()) ChoiceMenu(tr(R.string.add), listOf("＋") + choices.map { p.directory[it].name }, 0, searchable = true) {
            if (it > 0) members = members + choices[it - 1]
        }
        if (!valid && name.isNotBlank() && members.isNotEmpty()) {
            val reason = when {
                p.groups.any { it.id != g.id && it.name.equals(name.trim(), true) } -> R.string.conflict
                chain && next.hops(p.node).size < 2 -> R.string.chain_note
                else -> R.string.invalid
            }
            Caption(tr(reason), palette.error)
        }
        if (editing && (p.proxy == g.id || g.id in p.routes.values || g.id in p.overrides.values)) {
            Caption(tr(R.string.in_use))
        }
        DialogFooter(
            divided = true,
            leading = if (!state.busy && !state.running && editing && p.proxy != g.id && g.id !in p.routes.values && g.id !in p.overrides.values) {
                { LiteTool({ deleting = true }, tone = Tone.Danger, icon = R.drawable.ic_delete_02) { Text(tr(R.string.remove)) } }
            } else null
        ) {
            LiteAction({
                state.save(p.withPool(next).copy(active = g.id), true)
                close()
                say(saved)
            }, enabled = valid && !state.running && !state.busy) { Text(tr(R.string.save)) }
        }
    }
    if (deleting) LiteDialog(tr(R.string.confirm_delete), { deleting = false }, tr(R.string.cancel)) {
        Caption(g.name)
        DialogFooter {
            LiteTool({ deleting = false }) { Text(tr(R.string.cancel)) }
            LiteTool({
                state.save(p.dropPool(g.id), true)
                deleting = false
                close()
                say(removed)
            }, enabled = !state.busy && !state.running, tone = Tone.Danger) { Text(tr(R.string.remove)) }
        }
    }
}

@Composable
fun NodeInfo(state: DemoState, p: Profile, index: Int, round: Int, newGroup: () -> Unit, close: () -> Unit) {
    val node = p.directory[index]
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    LiteSheet(tr(R.string.node_info), close) {
        Heading(node.flag + "  " + node.name, tr(if (copied) R.string.copied else R.string.copy_name)) {
            context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("ClashLite", node.name))
            copied = true
        }
        Caption((p.pool?.name ?: tr(R.string.default_proxy_group)) + " · " + tr(node.country) + " · " + node.transport)
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            val chain = p.pool?.kind == CHAIN
            DelayLabel(if (chain && index == p.exit) p.delay(round) else node.delay(round))
            Spacer(Modifier.weight(1f))
            if (!chain || index == p.exit) PingButton(state, index)
        }
        if (p.pool?.kind == CHAIN) Text(p.path.joinToString(" → ") { p.directory[it].name })
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (index != p.exit && (p.pool?.kind ?: 0) == 0) LiteAction({
                if (p.pool == null && p.groups.any { it.entry && index in it.members }) state.warn(R.string.chain_note)
                else { state.chooseNode(index); close() }
            },enabled = !state.busy) { Text(tr(R.string.use)) }
            LiteTool(newGroup,enabled = !state.running && !state.busy,icon = R.drawable.ic_plus_sign) {
                Text(tr(R.string.groups_edit))
            }
        }
    }
}

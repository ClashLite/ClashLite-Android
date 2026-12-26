package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Nodes(state: DemoState, bottom: Dp, say: (String) -> Unit, profiles: () -> Unit) {
    val p = state.profile ?: return NodeScene(state, bottom, profiles)
    if (state.mode == 2) return NodeScene(state, bottom, profiles)
    key(p.id) {
        var query by remember { mutableStateOf("") }
        var searching by rememberSaveable { mutableStateOf(false) }
        var region by rememberSaveable(p.active) { mutableStateOf("") }
        var sort by rememberSaveable { mutableStateOf(false) }
        var hide by rememberSaveable { mutableStateOf(false) }
        var expanded by rememberSaveable(p.active) { mutableStateOf(true) }
        var detail by remember(p.subscription?.sealedNodes, p.active) { mutableStateOf<Int?>(null) }
        var draft by remember(p.subscription?.sealedNodes, p.active) { mutableStateOf<Pool?>(null) }
        detail?.let { index ->
            NodeInfo(state, p, index, state.round, {
                detail = null
                draft = Pool(p.nextGroupId(), "", 0, listOf(index), index)
            }) { detail = null }
        }
        draft?.let { GroupEditor(state, p, it, say) { draft = null } }
        val group = p.pool
        val members = if (group?.kind == CHAIN) p.path else group?.members ?: p.nodes
        val flags = listOf("", "★") + members.map { p.directory[it].flag }.distinct()
        val context = LocalContext.current
        val round = state.round
        val favorites = members.count { it in p.favorites }
        val counts = members.groupingBy { p.directory[it].flag }.eachCount()
        val matches = members.filter { i ->
            val n = p.directory[i]
            (region.isEmpty() || region == n.flag || region == "★" && i in p.favorites) &&
                (!hide || n.latency != 0) && (n.name + n.city + context.getString(n.country)).contains(query.trim(), true)
        }
        val shown = if (sort) matches.sortedBy { p.directory[it].delay(round).takeIf { ms -> ms > 0 } ?: Int.MAX_VALUE } else matches
        val cols = if (LocalConfiguration.current.screenWidthDp >= 650) 3
            else if (LocalDensity.current.fontScale > 1.18f || LocalConfiguration.current.screenWidthDp < 355) 1 else 2
        Feed(bottom) {
            item("group-bar") {
                GroupBar(state, p) { draft = it }
            }
            item("group-card") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.surface,
                    border = palette.panelBorder(),
                    shadowElevation = palette.panelElevation(),
                    tonalElevation = 0.dp
                ) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Column(Modifier.weight(1f).optionHover().clickable { expanded = !expanded }.heightIn(min = 44.dp), verticalArrangement = Arrangement.Center) {
                                val angle by androidx.compose.animation.core.animateFloatAsState(
                                    if (expanded) 90f else 0f, label = "expand")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.graphicsLayer { rotationZ = angle }) {
                                        Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.primary)
                                    }
                                    Spacer(Modifier.width(5.dp))
                                    Text((when (p.active) { AUTO_GROUP -> tr(R.string.auto); BALANCED_GROUP -> tr(R.string.balance); else -> group?.name ?: tr(R.string.default_proxy_group) }) + " · " + members.size,
                                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Caption(tr(listOf(R.string.manual, R.string.auto, R.string.failover, R.string.rotation, R.string.chains, R.string.balance)[group?.kind ?: 0]) + if (group?.kind == BALANCE) "" else " · " + p.directory[p.exit].name)
                            }
                            if (expanded) {
                                IconTool(
                                    if (searching || query.isNotEmpty()) R.drawable.ic_cancel_01 else R.drawable.ic_search_01,
                                    tr(R.string.search_nodes)
                                ) {
                                    if (searching || query.isNotEmpty()) {
                                        query = ""
                                        searching = false
                                    } else {
                                        searching = true
                                    }
                                }
                            }
                            PingButton(state)
                        }
                        if (group?.kind == CHAIN) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Caption(p.path.joinToString(" → ") { p.directory[it].name })
                                Spacer(Modifier.weight(1f))
                                DelayLabel(p.delay(round))
                            }
                        }
                        if (expanded && (searching || query.isNotEmpty())) {
                            Entry(query, R.string.search_nodes) { query = it }
                        }
                    }
                }
            }
            if (expanded) item("filters") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiteFilter(tr(R.string.sort), sort, R.drawable.ic_sorting_05, onCanvas = true) { sort = !sort }
                    LiteFilter(tr(R.string.hide), hide, if (hide) R.drawable.ic_tick_02 else null, onCanvas = true) { hide = !hide }
                    flags.forEachIndexed { idx, flag ->
                        val label = when (flag) {
                            "" -> tr(R.string.all) + " " + members.size
                            "★" -> "★ " + favorites
                            else -> flag + " " + counts.getValue(flag)
                        }
                        LiteFilter(label, flags.indexOf(region) == idx, exclusive = true, onCanvas = true) { region = flags[idx] }
                    }
                }
            }
            if (expanded && shown.isEmpty()) item("empty") {
                EmptyHint(tr(R.string.no_results)) {
                    LiteTool({ query = ""; region = ""; hide = false }) { Text(tr(R.string.reset)) }
                }
            }
            if (expanded) items(shown.chunked(cols), key = { it.joinToString("-") }) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { i ->
                        val n = p.directory[i]
                        val selected = group?.kind != BALANCE && p.exit == i
                        val star = i in p.favorites
                        val openDetails = tr(R.string.node_info)
                        Surface(modifier = Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                            .semantics { this.selected = selected }
                            .combinedClickable(onLongClickLabel = openDetails, onLongClick = { detail = i }, onClick = {
                                when {
                                    selected || (group != null && group.kind != 0) -> detail = i
                                    group == null && p.groups.any { it.entry && i in it.members } ->
                                        say(context.getString(R.string.chain_note))
                                    else -> state.chooseNode(i)
                                }
                            }),
                            shape = RoundedCornerShape(18.dp),
                            color = if (selected) palette.primaryContainer else palette.surface,
                            border = null,
                            shadowElevation = palette.panelElevation(),
                            tonalElevation = 0.dp) {
                            Column(Modifier.padding(start = 13.dp, top = 13.dp, end = 4.dp, bottom = 4.dp)) {
                                Text(n.flag + "  " + n.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    color = if (selected) palette.onPrimaryContainer else palette.onSurface)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(n.transport + "  ›", Modifier.clickable { detail = i },
                                            color = if (selected) palette.onPrimaryContainer.copy(.82f) else palette.onSurfaceVariant,
                                            fontSize = 13.sp)
                                        DelayLabel(n.delay(round))
                                    }
                                    IconToggleTool(star, if (star) R.drawable.ic_star_filled else R.drawable.ic_star, tr(R.string.favorite)) {
                                        state.save(p.copy(favorites = if (it) p.favorites + i else p.favorites - i))
                                    }
                                }
                            }
                        }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

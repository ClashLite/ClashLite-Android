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
import app.clashlite.vpn.*
import app.clashlite.ui.*

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow

private fun LiveConnection.endpoint(full: Boolean): String {
    if (port <= 0 || (!full && port in listOf(80,443))) return host
    return if (':' in host) "[$host]:$port" else "$host:$port"
}

private fun rate(value: Long?) = value?.let { bytesLabel(it) + "/s" } ?: "—"

@Composable
private fun RateGraph(values: List<Flow>, down: Boolean, color: Color, modifier: Modifier) {
    val samples = values.takeLast(30).map { if (down) it.down else it.up }
    val max = samples.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    val dark = palette.isDark
    val cardShape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(cardShape)
            .background(palette.surfaceContainerLow)
            .padding(10.dp)
    ) {
        Caption(tr(if (down) R.string.flow_down else R.string.flow_up))
        Text(
            rate(samples.lastOrNull()),
            color = color,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
        Canvas(Modifier.fillMaxWidth().height(28.dp).padding(top = 4.dp)) {
            if (samples.size < 2) return@Canvas
            val strokePath = Path()
            val fillPath = Path()
            fun xAt(i: Int) = size.width * (30 - samples.size + i) / 29f
            fun yAt(i: Int) = size.height * (1f - samples[i].toFloat() / max)
            val startX = xAt(0)
            strokePath.moveTo(startX, yAt(0))
            fillPath.moveTo(startX, yAt(0))
            for (i in 1 until samples.size) {
                val x = xAt(i)
                val y = yAt(i)
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            fillPath.lineTo(xAt(samples.lastIndex), size.height)
            fillPath.lineTo(startX, size.height)
            fillPath.close()
            drawPath(
                fillPath,
                Brush.verticalGradient(listOf(color.copy(if (dark) .28f else .18f), Color.Transparent))
            )
            drawPath(strokePath, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun Connections(state: DemoState, say: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var sort by remember { mutableIntStateOf(0) }
    var ascending by remember { mutableStateOf(false) }
    var route by remember(state.start) { mutableStateOf<String?>(null) }
    var focus by remember(state.start,state.mode) { mutableStateOf<LiveConnection?>(null) }
    var confirm by remember(state.start) { mutableStateOf(false) }
    var paused by remember(state.start,state.mode) { mutableStateOf<List<LiveConnection>?>(null) }
    DisposableEffect(state, paused == null) {
        state.showConnections = paused == null
        state.showRates = paused == null
        onDispose {
            state.showConnections = false
            state.showRates = false
            state.connections = emptyList()
        }
    }
    val list = if (state.running) paused ?: state.connections else emptyList()
    val p = state.profile
    val defaultGroup = tr(R.string.default_proxy_group)
    fun label(tag: String): String = when {
        tag == GROUP -> p?.pool?.name ?: defaultGroup
        tag.startsWith("Node-") -> tag.removePrefix("Node-").toIntOrNull()?.let { p?.directory?.getOrNull(it)?.name } ?: tag
        tag.startsWith("Balance-") -> p?.groups?.find { "Balance-${it.id}" == tag }?.name ?: tag
        else -> tag
    }
    fun chain(row: LiveConnection) = row.chain.asReversed().joinToString(" → ") { label(it) }
    fun exit(row: LiveConnection) = label(row.chain.firstOrNull() ?: row.via)
    val visible = remember(list,query,filter,sort,ascending,p) {
        val q = query.trim()
        val matches = list.filter { row ->
            (filter == 0 || row.via.equals("DIRECT",true) == (filter == 2)) &&
                (q.isEmpty() || listOf(row.endpoint(true),row.process,row.network,row.rule,row.ip,row.path,
                    row.inbound,row.source,chain(row)).any { it.contains(q,true) })
        }
        fun metric(row: LiveConnection) = when (sort) {
            1 -> row.down
            2 -> row.up
            3 -> row.downRate
            else -> row.upRate
        }
        if (sort == 0) matches else matches.sortedWith(compareBy<LiveConnection> { metric(it) == null }
            .thenBy { (metric(it) ?: 0L) * if (ascending) 1 else -1 })
    }
    val flows = state.flows
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RateGraph(flows,true,palette.primary,Modifier.weight(1f))
        RateGraph(flows,false,palette.tertiary,Modifier.weight(1f))
    }
    LiteField(query,tr(R.string.search),search = true) { query = it.take(255) }
    Options(listOf(tr(R.string.all),tr(R.string.proxy),tr(R.string.direct)),filter) { filter = it }
    val metrics = listOf(R.string.default_order,R.string.down,R.string.up,R.string.flow_down,R.string.flow_up).map { tr(it) }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        metrics.forEachIndexed { i, text ->
            LiteFilter(text + if (sort != i || i == 0) "" else if (ascending) " ↑" else " ↓",sort == i) {
                when {
                    sort != i -> { sort = i; ascending = false }
                    !ascending && i != 0 -> ascending = true
                    else -> { sort = 0; ascending = false }
                }
            }
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LiteTool({ paused = if (paused == null) list else null },enabled = state.running) {
            Text(tr(if (paused == null) R.string.pause else R.string.resume))
        }
        LiteTool({ confirm = true }, enabled = list.isNotEmpty() && paused == null, tone = Tone.Danger) { Text(tr(R.string.close_all)) }
    }
    Caption(tr(R.string.connections) + " · " + visible.size + " / " + list.size)
    if (state.connectionCount > list.size && list.isNotEmpty()) Caption(tr(R.string.flow_limit,list.size,state.connectionCount))
    if (visible.isEmpty()) EmptyHint(tr(if (state.running) R.string.empty else R.string.connect_first))
    val wide = LocalConfiguration.current.screenWidthDp >= 700 && LocalDensity.current.fontScale <= 1.15f
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
        items(visible,key = { it.id }) { row ->
            Column(Modifier.fillMaxWidth().clickable { focus = row }.padding(vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(row.endpoint(false),maxLines = 1,overflow = TextOverflow.Ellipsis,fontWeight = FontWeight.SemiBold)
                        Caption(listOf(row.network,row.process).filter { it.isNotBlank() }.joinToString(" · "))
                        if (!wide) Caption(listOf(exit(row),row.rule).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    if (wide) Column(Modifier.weight(.8f)) {
                        Text(exit(row),fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Caption(row.rule)
                    }
                    if (wide) Column {
                        Text("↓ " + bytesLabel(row.down), fontSize = 13.sp, color = palette.onSurfaceVariant,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                        Text("↑ " + bytesLabel(row.up), fontSize = 13.sp, color = palette.onSurfaceVariant,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                    }
                    Column {
                        Text("↓ " + rate(row.downRate), fontSize = 13.sp, color = palette.primary,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                        Text("↑ " + rate(row.upRate), fontSize = 13.sp, color = palette.tertiary,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                    }
                }
                if (!wide) Text("↓ " + bytesLabel(row.down) + "     ↑ " + bytesLabel(row.up),
                    fontSize = 13.sp, color = palette.onSurfaceVariant,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
            }
            HorizontalDivider(color = palette.outlineVariant)
        }
    }
    focus?.let { snapshot ->
        val live = list.find { it.id == snapshot.id && it.start == snapshot.start }
        val row = live ?: snapshot
        LiteDialog(tr(R.string.details), { focus = null }, secure = true) {
            Text(row.endpoint(true), fontWeight = FontWeight.SemiBold)
            val started = if (row.start > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(row.start)) else ""
            listOf(tr(R.string.application) to row.process,tr(R.string.flow_path) to row.path,
                "IP" to row.ip,tr(R.string.flow_source) to row.source,tr(R.string.flow_inbound) to row.inbound,
                tr(R.string.flow_protocol) to row.network, "DNS" to row.dnsMode,tr(R.string.flow_chain) to chain(row),
                tr(R.string.rule) to row.rule,tr(R.string.flow_start) to started,
                tr(R.string.down) to bytesLabel(row.down),tr(R.string.up) to bytesLabel(row.up)).forEach { (label,value) ->
                if (value.isNotBlank()) { Caption(label); Text(value,fontSize = 14.sp) }
            }
            val domain = routeKey(row.host,false)
            val pkg = routeKey(row.process,true)
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if (domain != null) LiteTool({ route = "host:$domain" }) { Text(tr(R.string.sites)) }
                if (pkg != null) LiteTool({ route = "app:$pkg" }) { Text(tr(R.string.apps)) }
                if (row.port in 1..65535) LiteTool({ route = "port:" + row.port }) { Text(tr(R.string.port_rule)) }
            }
            LiteTool({ state.measure(DROP,row.id); focus = null },enabled = live != null && paused == null,
                tone = Tone.Danger) { Text(tr(R.string.disconnect)) }
        }
    }
    route?.let { key -> p?.let { RouteEditor(state,it,key,{ route = null },say) } }
    if (confirm) LiteDialog(tr(R.string.confirm_close), { confirm = false }, tr(R.string.cancel)) {
        DialogFooter(divided = true) {
            LiteTool({ confirm = false }) { Text(tr(R.string.cancel)) }
            LiteAction({ state.measure(DROP,-1); confirm = false }, tone = Tone.Danger) { Text(tr(R.string.confirm)) }
        }
    }
}

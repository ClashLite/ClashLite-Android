package app.clashlite.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import app.clashlite.vpn.overrideKey

internal class RuleCatalog(
    val source: List<String>, val routes: Map<String,Int>, val custom: List<String>,
    val original: List<Int>, val apps: List<AppRow>, val changed: Map<Int,Int>,
    val appNames: Map<String,String>, val overrides: Map<String, Int>
) {
    val empty get() = custom.isEmpty() && original.isEmpty() && apps.isEmpty()
}

private fun stripFlag(line: String): String {
    val raw = line.trim()
    return if (raw.substringAfterLast(',').trim() == "no-resolve") raw.substringBeforeLast(',') else raw
}

internal fun ruleDestination(line: String) = stripFlag(line).substringAfterLast(',').trim()

internal fun ruleCondition(line: String): String {
    val raw = stripFlag(line)
    return raw.substringBeforeLast(',').substringAfter(',').trim()
}

internal fun matchesRuleFilter(filter: Int, assigned: Boolean, observed: Boolean?) = when (filter) {
    1 -> assigned
    2 -> !assigned
    3 -> observed == true
    4 -> observed == false
    else -> true
}

// 只归类展示名称，匹配和导出仍使用具体规则类型。
internal fun isAddressRule(type: String) = when (type.uppercase()) {
    "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN-WILDCARD",
    "IP-CIDR", "IP-CIDR6" -> true
    else -> false
}

private fun processOf(line: String) = if (line.substringBefore(',').trim().equals("PROCESS-NAME",true))
    ruleCondition(line) else null

private fun validOverrides(p: Profile, source: List<String>) = buildMap<Int,Int> {
    for ((key, target) in p.overrides) {
        val i = key.substringBefore(':').toIntOrNull() ?: continue
        if (i in source.indices && overrideKey(i,source[i]) == key) put(i,target)
    }
}

internal fun assignedPackages(p: Profile, source: List<String>) = buildSet {
    p.routes.keys.filter { it.startsWith("app:") }.forEach { add(it.drop(4)) }
    validOverrides(p,source).keys.forEach { i -> processOf(source[i])?.let { add(it) } }
}

// Dev 的已设置列表只包含用户分流和手动覆盖。订阅原文单独浏览。
internal fun buildRuleCatalog(p: Profile, source: List<String>, apps: List<AppRow>,
                              query: String, tab: Int): RuleCatalog {
    val changed = validOverrides(p,source)
    val byId = apps.associateBy { it.id }
    val names = if (query.isEmpty()) emptyMap() else p.targets()
    val assigned = mutableSetOf<String>()
    val custom = orderedRoutes(p.routes,p.routeOrder).filter { key ->
        val pkg = if (key.startsWith("app:")) key.drop(4) else null
        if (pkg != null) assigned.add(pkg)
        val app = pkg?.let { byId[it] }
        val kind = key.substringBefore(':')
        (pkg != null || isAddressRule(ruleTypes[kind].orEmpty())) &&
            matchesRuleFilter(tab,true,app?.observed) &&
            (query.isEmpty() || key.contains(query,true) || app?.label?.contains(query,true) == true ||
                names[p.routes.getValue(key)]?.contains(query,true) == true ||
                ruleTypes[kind]?.contains(query,true) == true)
    }
    val original = changed.keys.sorted().filter { i ->
        val pkg = processOf(source[i])
        if (pkg != null) assigned.add(pkg)
        val app = pkg?.let { byId[it] }
        matchesRuleFilter(tab,true,app?.observed) &&
            (source[i].contains(query,true) || app?.label?.contains(query,true) == true ||
                names[changed.getValue(i)]?.contains(query,true) == true)
    }
    val local = apps.filter { it.id !in assigned && matchesRuleFilter(tab,false,it.observed) &&
        (it.label.contains(query,true) || it.id.contains(query,true)) }
    return RuleCatalog(source,p.routes,custom,original,local,changed,byId.mapValues { it.value.label },p.overrides)
}

@Composable
internal fun ruleFilters() = listOf(R.string.all,R.string.rule_assigned,R.string.unset_apps,
    R.string.rule_observed,R.string.rule_unobserved).map { tr(it) }

@Composable
internal fun RuleToolbar(tab: Int, select: (Int) -> Unit) {
    val fullTitles = listOf(tr(R.string.rule_app_site), tr(R.string.custom_title), tr(R.string.rule_sets), tr(R.string.smart_title))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth
        val scale = LocalDensity.current.fontScale
        val chinese = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "zh"
        val compact = available < (if (chinese) 456 else 520).dp * scale
        val tabs = if (compact) listOf(tr(R.string.route_tab_apps), tr(R.string.route_tab_custom),
            tr(R.string.route_tab_sets), tr(R.string.route_tab_smart)) else fullTitles
        ScrollableSegments(tabs, tab, Modifier.padding(bottom = 6.dp), compact = true, onCanvas = true, choose = select)
    }
}

@Composable
internal fun RuleCountTitle(title: String, count: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Surface(shape = CircleShape, color = palette.surface) {
            Text(
                count.toString(),
                Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = palette.onSurfaceVariant,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            )
        }
    }
}

@Composable
internal fun RuleLine(kind: String, condition: String, target: String, click: () -> Unit,
                      changed: Boolean = false, packageId: String? = null, address: Boolean = false,
                      actions: (@Composable RowScope.() -> Unit)? = null) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.surface,
        border = palette.panelBorder(),
        shadowElevation = palette.panelElevation(),
        tonalElevation = 0.dp
    ) {
        Row(Modifier.padding(end = 6.dp),verticalAlignment = Alignment.CenterVertically) {
            if (packageId != null) {
                Spacer(Modifier.width(12.dp))
                AppMark(packageId)
            }
            Column(Modifier.weight(1f).clickable(onClick = click)
                .padding(start = 14.dp,end = 6.dp,top = 10.dp,bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (address || kind.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (address) Surface(shape = CircleShape, color = palette.surfaceContainerLow) {
                        Text(tr(R.string.rule_address), Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                            color = palette.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                    }
                    if (kind.isNotBlank()) Text(kind, color = if (changed) palette.primary else palette.onSurfaceVariant,
                        fontSize = 12.sp, maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                    Text(condition, Modifier.weight(1f),fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = 2,overflow = TextOverflow.Ellipsis)
                    Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Surface(Modifier.widthIn(max = if (actions == null) 132.dp else 90.dp),
                        shape = CircleShape, color = palette.primaryContainer) {
                        Text(target, Modifier.padding(horizontal = 11.dp, vertical = 4.dp), fontSize = 13.sp,
                            lineHeight = 17.sp, color = palette.onPrimaryContainer, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (actions != null) actions()
        }
    }
}

@Composable
internal fun OverrideDialog(state: DemoState, p: Profile, line: String, index: Int, ids: List<Int>,
                            labels: List<String>, close: () -> Unit, say: (String) -> Unit, side: Boolean = false) {
    val key = remember(line,index) { overrideKey(index,line) }
    val previous = p.overrides[key]
    val context = LocalContext.current
    var target by remember(previous,p.subscription?.sealedNodes) { mutableStateOf(previous) }
    val fallback = line.substringBefore(',').trim().uppercase() in setOf("MATCH","FINAL") && p.preset != 0
    RuleEditorFrame(tr(R.string.rule_override), side, close) {
        Caption(tr(R.string.line) + " " + (index + 1))
        Text(line,fontSize = 14.sp)
        if (fallback) Caption(tr(R.string.preset_final))
        if (previous != null) LiteTool({ target = null }, enabled = target != null) {
            Text(tr(R.string.rule_restore))
        }
        ChoiceMenu(tr(R.string.destination),listOf(tr(R.string.source_default)) + labels,target?.let { ids.indexOf(it) + 1 } ?: 0, searchable = true) {
            target = ids.getOrNull(it - 1)
        }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({
                val chosen = target
                if (state.profile != p) say(context.getString(R.string.conflict))
                else if (chosen != null && previous == null && p.overrides.size >= 256)
                    say(context.getString(R.string.override_limit))
                else {
                    val updated = if (chosen == null) p.overrides - key else p.overrides + (key to chosen)
                    state.save(p.copy(overrides = updated), true)
                    close()
                    say(context.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
                }
            }, enabled = !state.busy && target != previous) { Text(tr(R.string.apply_rules)) }
        }
    }
}

@Composable
internal fun RuleEditorFrame(title: String, side: Boolean, close: () -> Unit,
                             content: @Composable ColumnScope.() -> Unit) {
    if (!side) LiteDialog(title,close,tr(R.string.cancel),secure = true,body = content)
    else Panel {
        Heading(title)
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

// 只为可见行异步生成图标缩略图，不保留整份应用列表的 Drawable。
@Composable
internal fun AppMark(id: String) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { 28.dp.roundToPx() }
    val image by produceState<ImageBitmap?>(null,id,px) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(id)
                val bitmap = android.graphics.Bitmap.createBitmap(px,px,android.graphics.Bitmap.Config.ARGB_8888)
                drawable.setBounds(0,0,px,px)
                drawable.draw(android.graphics.Canvas(bitmap))
                bitmap.asImageBitmap()
            }.getOrNull()
        }
    }
    val bitmap = image
    if (bitmap != null) Image(bitmap,null,Modifier.size(28.dp))
    else Glyph(R.drawable.ic_home_01,size = 28.dp,tint = palette.onSurfaceVariant)
}

@Composable
internal fun AppRouteLine(app: AppRow, choose: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = palette.surface,
        border = palette.panelBorder(),
        shadowElevation = palette.panelElevation(),
        tonalElevation = 0.dp
    ) {
        Row(Modifier.clickable(onClick = choose).padding(horizontal = 12.dp,vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AppMark(app.id)
            Column(Modifier.weight(1f)) {
                Text(app.label,fontSize = 14.sp,fontWeight = FontWeight.Medium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                if (app.id != app.label) Text(app.id, color = palette.onSurfaceVariant, fontSize = 12.sp,
                    lineHeight = 16.sp, maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            LiteTool(choose, tone = Tone.Accent) { Text(tr(R.string.set_route)) }
        }
    }
}

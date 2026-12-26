package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import app.clashlite.vpn.RuleOrigin
import app.clashlite.vpn.ruleTable
import app.clashlite.vpn.syncRules
import app.clashlite.vpn.geoReady
import app.clashlite.vpn.installGeo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Rules(state: DemoState, bottom: Dp, say: (String) -> Unit) {
    val p = state.profile ?: return RuleEmpty(state, bottom, say)
    val ids = remember(p.groups, p.directory, p.nodes, p.subscription?.selectors) { p.targets().keys.toList() }
    val targets = routeLabels(p)
    var sets by remember(p.id) { mutableStateOf(false) }
    var reorder by remember(p.id) { mutableStateOf(false) }
    var batch by remember(p.id) { mutableStateOf(false) }
    var filter by remember(p.id) { mutableStateOf("") }
    var verifying by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var installing by remember { mutableStateOf(false) }
    var installed by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(installing) {
        if (!installing) return@LaunchedEffect
        val ok = withContext(Dispatchers.IO) { runCatching { ctx.installGeo() }.isSuccess }
        installed = ok
        installing = false
        state.log(R.string.geo_install, ok)
        say(ctx.getString(if (ok) R.string.geo_ready else R.string.geo_fail))
    }
    LaunchedEffect(verifying) {
        if (!verifying) return@LaunchedEffect
        val ok = withContext(Dispatchers.IO) { ctx.syncRules(true) }
        if (ok) state.profile?.takeIf { it.id == p.id }?.let { state.save(it.copy(verified = System.currentTimeMillis())) }
        verifying = false
        state.log(R.string.rule_check, ok)
        say(ctx.getString(if (ok) R.string.verified else R.string.verify_fail))
    }
    var editing by remember(p.id) { mutableStateOf<String?>(null) }
    var dns by remember(p.id) { mutableStateOf(false) }
    var tab by rememberSaveable(p.id) { mutableIntStateOf(0) }
    var pageSize by rememberSaveable(p.id) { mutableIntStateOf(20) }
    var remove by remember(p.id, p.routes, p.overrides) { mutableStateOf<String?>(null) }
    var setIndex by remember(p.id) { mutableIntStateOf(0) }
    var adding by remember(p.id) { mutableStateOf(false) }
    var selectedLine by remember(p.id, p.subscription?.sealedNodes) { mutableIntStateOf(-1) }
    var sourceTab by rememberSaveable(p.id) { mutableIntStateOf(0) }
    var revision by remember(p.id) { mutableIntStateOf(0) }
    var pendingRefresh by remember(p.id) { mutableStateOf(false) }
    var seed by remember(p.id) { mutableStateOf("") }
    val view = tab
    // 仅智能分流展示 Geo 状态，规则预览不使用数据库。
    LaunchedEffect(view, installing) {
        if (view == 3 && !installing && installed == null) {
            installed = withContext(Dispatchers.IO) { runCatching { ctx.geoReady(true) }.getOrDefault(false) }
        }
    }
    val order = remember(p.routes, p.routeOrder) { orderedRoutes(p.routes, p.routeOrder) }
    val positions = remember(ids) { ids.withIndex().associate { it.value to it.index } }
    val missing = tr(R.string.rule_no_target)
    fun label(id: Int) = targets.getOrNull(positions[id] ?: -1) ?: missing
    fun closeEditor() {
        editing = null
        selectedLine = -1
        seed = ""
    }
    fun newRoute(value: String, app: Boolean) {
        closeEditor()
        val prefix = if (app) "app:" else "site:"
        val existing = prefix + value
        if (existing in p.routes) editing = existing
        else {
            seed = value
            editing = prefix
        }
    }
    fun editRule(key: String) {
        closeEditor()
        if (key.startsWith("set:")) {
            setIndex = p.ruleSets.indexOfFirst { it.name == key.substringAfter(':') } + 1
            sets = true
        } else {
            seed = ""
            editing = key
        }
    }
    fun shift(i: Int, by: Int) {
        if (state.profile != p || state.busy) return say(ctx.getString(R.string.conflict))
        state.save(p.copy(routeOrder = order.move(i, i + by)), true)
        say(ctx.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
    }
    // 在规则页内往返不重复解密，离开底部页签或切换订阅后释放。
    val sourceResult by key(p.id, p.subscription?.sealedNodes) {
        produceState<Result<List<String>>?>(null, revision) {
            value = null
            if (revision > 0) pendingRefresh = true
            value = withContext(Dispatchers.IO) {
                runCatching { p.subscription?.sourceDocument()?.rules.orEmpty() }
            }
            if (revision == 0 && value?.isFailure == true) say(ctx.getString(R.string.verify_fail))
        }
    }
    val source = sourceResult?.getOrNull().orEmpty()
    val apps = rememberAppRows(revision).value
    val catalog by key(p.id, p.subscription?.sealedNodes) {
        produceState<RuleCatalog?>(null, source, p,
            apps, filter, sourceTab, view) {
            if (view == 0) value = withContext(Dispatchers.Default) {
                buildRuleCatalog(p, source, apps.orEmpty(), filter.trim(), sourceTab)
            }
        }
    }
    val listings = catalog?.takeIf { it.source == source && it.routes == p.routes && it.overrides == p.overrides }
    val refreshMessage = tr(R.string.catalog_refreshed)
    LaunchedEffect(apps, sourceResult, pendingRefresh) {
        if (pendingRefresh && apps != null && sourceResult != null) {
            pendingRefresh = false
            say(if (sourceResult?.isSuccess == true) refreshMessage else ctx.getString(R.string.verify_fail))
        }
    }
    androidx.activity.compose.BackHandler(enabled = editing != null || selectedLine >= 0 || tab != 0) {
        if (editing != null || selectedLine >= 0) closeEditor() else tab = 0
    }
    val editor: @Composable (Boolean) -> Unit = { side ->
        val old = editing
        when {
            old != null -> key(old, seed) { RouteEditor(state,p,old,::closeEditor,say,seed,side,apps,source) }
            selectedLine in source.indices -> key(selectedLine) {
                OverrideDialog(state,p,source[selectedLine],selectedLine,ids,targets,::closeEditor,say,side)
            }
            side -> Panel {
                Heading(tr(R.string.rule_editor_title))
                Spacer(Modifier.height(8.dp))
                Caption(tr(R.string.rule_idle_hint))
            }
            else -> Unit
        }
    }
    val savedLists = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val mainList = key(p.id, "catalog") { rememberLazyListState() }
    val customList = key(p.id, "custom") { rememberLazyListState() }
    Column(Modifier.fillMaxSize()) {
        RuleToolbar(tab) { closeEditor(); tab = it }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = view == 0 && maxWidth >= 800.dp && LocalDensity.current.fontScale <= 1.3f
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.weight(1f)) {
                    savedLists.SaveableStateProvider("${p.id}:$view") {
                        val list = when (view) {
                            0 -> mainList
                            1 -> customList
                            else -> rememberLazyListState()
                        }
                        LazyColumn(state = list, contentPadding = PaddingValues(top = 6.dp, bottom = bottom),
                            verticalArrangement = Arrangement.spacedBy(if (view <= 1) 6.dp else 12.dp)) {
                            if (state.mode != 0) item("inactive") {
                                Panel {
                                    Caption(tr(R.string.rule_mode_note), palette.error)
                                    RuleModeAction(state)
                                }
                            }
                            if (view == 0) {
                                item("filters") {
                                    var filterMenu by remember { mutableStateOf(false) }
                                    val filterLabels = ruleFilters()
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LiteField(
                                            value = filter,
                                            label = tr(R.string.rule_search),
                                            search = true,
                                            onCanvas = true,
                                            trailing = {
                                                VerticalDivider(Modifier.height(20.dp), color = palette.outlineVariant)
                                                Box {
                                                    val active = sourceTab != 0
                                                    Box(
                                                        Modifier.size(40.dp).clip(CircleShape)
                                                            .background(if (active) palette.primaryContainer else Color.Transparent)
                                                            .clickable(role = Role.Button) { filterMenu = true },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Glyph(
                                                            R.drawable.ic_sliders_horizontal,
                                                            tr(R.string.all),
                                                            18.dp,
                                                            if (active) palette.primary else palette.onSurfaceVariant
                                                        )
                                                    }
                                                    LitePopupMenu(filterMenu, { filterMenu = false }) {
                                                        filterLabels.forEachIndexed { idx, label ->
                                                            LiteMenuOption(label, idx == sourceTab) {
                                                                filterMenu = false
                                                                sourceTab = idx
                                                                pageSize = 20
                                                            }
                                                        }
                                                    }
                                                }
                                                Box(
                                                    Modifier.size(40.dp).clip(CircleShape)
                                                        .clickable(enabled = !pendingRefresh, role = Role.Button) { revision++ },
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Glyph(
                                                        R.drawable.ic_refresh,
                                                        tr(R.string.refresh),
                                                        18.dp,
                                                        if (pendingRefresh) palette.onSurfaceVariant.copy(.4f) else palette.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        ) { filter = it.take(255); pageSize = 20 }
                                        if (sourceTab != 0) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Surface(
                                                    onClick = { sourceTab = 0; pageSize = 20 },
                                                    shape = CircleShape,
                                                    color = palette.primaryContainer
                                                ) {
                                                    Row(
                                                        Modifier.padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                    ) {
                                                        Text(filterLabels[sourceTab], fontSize = 13.sp, fontWeight = FontWeight.Medium, color = palette.onPrimaryContainer)
                                                        Glyph(R.drawable.ic_cancel_01, tr(R.string.clear_filter), 14.dp, palette.onPrimaryContainer)
                                                    }
                                                }
                                            }
                                        }
                                        if (listings != null && listings.changed.size < p.overrides.size)
                                            Caption(tr(R.string.rule_lost), palette.error)
                                    }
                                }
                                if (listings == null || sourceResult == null || (apps == null && listings.empty)) {
                                    item("loading") { EmptyHint(tr(R.string.testing), Modifier.fillParentMaxHeight(.35f)) }
                                } else {
                                    if (listings.custom.isNotEmpty() || listings.original.isNotEmpty()) {
                                        item("custom") {
                                            RuleCountTitle(tr(R.string.rule_assigned), listings.custom.size + listings.original.size)
                                        }
                                        items(listings.custom, key = { "local:$it" }) { name ->
                                            val condition = name.substringAfter(':')
                                            val app = name.startsWith("app:")
                                            val title = if (app) listings.appNames[condition]?.takeUnless { it == condition }.orEmpty() else ""
                                            RuleLine(title, condition,
                                                label(p.routes.getValue(name)), { editRule(name) },
                                                packageId = condition.takeIf { app }, address = !app, actions = {
                                                    IconTool(R.drawable.ic_delete_02, tr(R.string.remove), !state.busy, danger = true) {
                                                        remove = name
                                                    }
                                                })
                                        }
                                    }
                                    if (listings.original.isNotEmpty()) {
                                        items(listings.original, key = { "source:$it" }) { i ->
                                            val line = source[i]
                                            val override = listings.changed[i]
                                            val condition = ruleCondition(line)
                                            val type = line.substringBefore(',').trim()
                                            val app = type.equals("PROCESS-NAME", true)
                                            val address = isAddressRule(type)
                                            val title = when {
                                                app -> listings.appNames[condition]?.takeUnless { it == condition }.orEmpty()
                                                address -> ""
                                                else -> "${i+1} · $type"
                                            }
                                            RuleLine(title, condition,
                                                override?.let { label(it) } ?: ruleDestination(line), { closeEditor(); selectedLine = i },
                                                changed = true, packageId = condition.takeIf { app }, address = address,
                                                actions = {
                                                    LiteTool({ remove = "override:$i" }, enabled = !state.busy, tone = Tone.Plain) {
                                                        Text(tr(R.string.rule_restore))
                                                    }
                                                })
                                        }
                                    }
                                    if (listings.apps.isNotEmpty()) {
                                        item("catalog") { RuleCountTitle(tr(R.string.unset_apps), listings.apps.size) }
                                        items(listings.apps.take(pageSize), key = { "app:" + it.id }) { app ->
                                            AppRouteLine(app) { newRoute(app.id, true) }
                                        }
                                        if (listings.apps.size > pageSize) item("more") {
                                            Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically) {
                                                Caption("$pageSize / ${listings.apps.size}")
                                                LiteTool({ pageSize += 20 }) { Text(tr(R.string.rule_more_apps)) }
                                            }
                                        }
                                    }
                                    if (listings.empty) item("empty") {
                                        EmptyHint(tr(R.string.rule_empty), Modifier.fillParentMaxHeight(.35f))
                                    }
                                }
                            }
                            if (view == 1) {
                                item("match") { RuleTester(p, verifying, ::editRule) }
                                item("customTools") {
                                    Panel {
                                        Heading(tr(R.string.custom_title), tr(R.string.add)) { adding = true }
                                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                                            LiteTool({ batch = true }, icon = R.drawable.ic_code) { Text(tr(R.string.policy_batch)) }
                                            if (order.size > 1) LiteTool({ reorder = true }, icon = R.drawable.ic_sorting_05) {
                                                Text(tr(R.string.order_rules))
                                            }
                                        }
                                    }
                                }
                                if (order.isEmpty()) item("empty") { EmptyHint(tr(R.string.rule_no_custom), Modifier.fillParentMaxHeight(.3f)) }
                                itemsIndexed(order, key = { _, key -> key }) { i, name ->
                                    val type = ruleTypes.getValue(name.substringBefore(':'))
                                    val address = isAddressRule(type)
                                    val title = if (address || type == "PROCESS-NAME") "#${i+1}" else "${i+1} · $type"
                                    RuleLine(title,name.substringAfter(':'),
                                        label(p.routes.getValue(name)), { editRule(name) }, address = address, actions = {
                                            IconTool(R.drawable.ic_arrow_up_01, tr(R.string.move_up), i > 0 && !state.busy) { shift(i,-1) }
                                            IconTool(R.drawable.ic_arrow_down_01, tr(R.string.move_down), i < order.lastIndex && !state.busy) { shift(i,1) }
                                        })
                                }
                            }
                            if (view == 2) {
                                item("sets") {
                                    Panel {
                                        Heading(tr(R.string.rule_sets), tr(R.string.add)) { setIndex = 0; sets = true }
                                        Caption(tr(R.string.set_note))
                                    }
                                }
                                if (p.ruleSets.isEmpty()) item("empty") {
                                    EmptyHint(tr(R.string.rule_no_sets), Modifier.fillParentMaxHeight(.45f))
                                }
                                itemsIndexed(p.ruleSets, key = { _, set -> "bundle:" + set.name }) { i, set ->
                                    RuleLine(set.behavior + " · " + if (set.format == "mrs") "MRS" else "${set.format} · ${set.count}", set.name,
                                        label(p.routes["set:" + set.name] ?: 1), { setIndex = i + 1; sets = true })
                                }
                            }
                            if (view == 3) {
                                item("smart") {
                                    Panel {
                                        Heading(tr(R.string.smart_title))
                                        SmartPanel(state, p, ids, targets, say)
                                    }
                                }
                                item("updates") {
                                    Panel {
                                        Heading("ClashLite-Rules", tr(if (verifying) R.string.testing else R.string.rule_check)) { verifying = true }
                                        val last = ctx.getSharedPreferences("rule-sync", android.content.Context.MODE_PRIVATE).getLong("last", 0)
                                        Caption(if (last > 0) tr(R.string.last_check) + " · " +
                                            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last))
                                            else tr(R.string.rule_version) + " · 2d512a6")
                                        SettingDivider()
                                        Heading("GeoSite · GeoIP", tr(if (installing) R.string.testing else R.string.geo_install)) {
                                            if (state.running || state.busy) say(ctx.getString(R.string.stop_before_change))
                                            else installing = true
                                        }
                                        Caption(tr(when (installed) {
                                            null -> R.string.testing
                                            true -> R.string.geo_ready
                                            false -> R.string.geo_info
                                        }))
                                        SettingDivider()
                                        Heading(tr(R.string.custom_dns), tr(R.string.edit)) { dns = true }
                                        Caption(tr(if (p.dns.isBlank()) R.string.dns_default else R.string.pref_custom_active))
                                    }
                                }
                            }
                        }
                    }
                }
                if (wide) Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(top = 6.dp, bottom = bottom)) { editor(true) }
            }
            if (!wide) editor(false)
        }
    }
    if (adding) LiteDialog(tr(R.string.rule_create), { adding = false }) {
        for ((type, title) in listOf("app" to R.string.apps, "site" to R.string.sites, "v4" to R.string.rule_other)) {
            LiteTool({
                adding = false
                if (type == "v4") editRule("v4:") else newRoute(if (tab == 0) filter.trim() else "",type == "app")
            }, Modifier.fillMaxWidth(), icon = when(type) {
                "app" -> R.drawable.ic_home_01
                "site" -> R.drawable.ic_globe_02
                else -> R.drawable.ic_code
            }) { Text(tr(title)) }
        }
    }
    remove?.let { key ->
        val index = key.removePrefix("override:").toIntOrNull()
        val line = index?.let { source.getOrNull(it) }
        val title = if (index == null) R.string.rule_delete_title else R.string.rule_reset_title
        LiteDialog(tr(title), { remove = null }, secure = true) {
            Text(line ?: key.substringAfter(':'))
            DialogFooter(divided = true) {
                LiteTool({ remove = null }) { Text(tr(R.string.cancel)) }
                LiteAction({
                    val updated = if (index != null && line != null) {
                        p.copy(overrides = p.overrides - app.clashlite.vpn.overrideKey(index,line))
                    } else p.copy(routes = p.routes - key,routeOrder = p.routeOrder - key)
                    if (state.profile != p) say(ctx.getString(R.string.conflict)) else {
                        closeEditor()
                        state.save(updated,true)
                        say(ctx.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
                    }
                    remove = null
                }, enabled = !state.busy && (index == null || line != null), tone = Tone.Danger) {
                    Text(tr(if (index == null) R.string.remove else R.string.rule_restore))
                }
            }
        }
    }
    if (sets) SetDialog(state, p, ids, targets, { sets = false }, say, setIndex)
    if (reorder) RuleOrderDialog(state, p, { reorder = false }, say)
    if (batch) BatchDialog(state, p, { batch = false }, say)
    if (dns) DnsEditor(state,p,say) { dns = false }
}

@Composable
private fun RuleTester(p: Profile, verifying: Boolean, edit: (String) -> Unit) {
    val ctx = LocalContext.current
    Panel {
        var input by remember { mutableStateOf("") }
        var mode by remember { mutableIntStateOf(0) }
        var port by remember { mutableStateOf("") }
        var network by remember { mutableIntStateOf(0) }
        val app = mode == 1
        val endpoint = mode == 2
        val host = if (endpoint) null else if (app) routeKey(input,true) else websiteHost(input)
        val address = remember(input, endpoint) { if (endpoint) literalAddress(input) else null }
        val valid = if (endpoint) (input.isBlank() || address != null) &&
            (port.isBlank() || port.toIntOrNull() in 1..65535) &&
            (address != null || port.isNotBlank() || network != 0) else host != null
        val preview by key(p, verifying, valid) {
            produceState<Result<Preview>?>(null) {
                if (!valid) return@produceState
                value = withContext(Dispatchers.IO) {
                    // 预览只编译条件，不需要解包数据库。实际连接时由 VPN 进程校验。
                    runCatching { p.preview(if (p.preset == 0) "" else ctx.ruleTable(p.preset), true) }
                }
            }
        }
        val table = preview?.getOrNull()
        val hit by key(input, mode, port, network, table) {
            produceState<Result<PreviewHit?>?>(null) {
                if (!valid || table == null) return@produceState
                val test = PreviewInput(if (mode == 0) host else null, if (app) host else null,
                    address, if (endpoint) port.toIntOrNull() else null, if (endpoint) listOf(null,"TCP","UDP")[network] else null)
                value = withContext(Dispatchers.Default) { runCatching { test.inspect(table.rules) } }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading(tr(R.string.route_test))
            Caption(tr(R.string.match_note))
            LiteSegments(listOf(tr(R.string.rule_sites), tr(R.string.rule_apps), tr(R.string.endpoint)), mode) {
                mode = it
                input = ""
            }
            if (endpoint) {
                Entry(input, R.string.ip_literal, input.isNotBlank() && address == null) { input = it.take(45) }
                Entry(port, R.string.destination_port, port.isNotBlank() && port.toIntOrNull() !in 1..65535) { port = it.take(5) }
                Options(listOf(tr(R.string.all), "TCP", "UDP"), network) { network = it }
            } else Entry(input, if (app) R.string.package_name else R.string.domain, input.isNotBlank() && host == null) { input = it }
            val result = hit?.getOrNull()
            if (valid) {
                if (preview == null) Caption(tr(R.string.testing))
                else if (table == null || hit?.isFailure == true) Caption(tr(R.string.verify_fail))
                else if (hit == null) Caption(tr(R.string.testing))
                else if (result == null) Caption(tr(R.string.rule_none))
                else {
                    val location = table.location(result.index)
                    val origin = when (location.origin) {
                        RuleOrigin.APP -> R.string.rule_apps
                        RuleOrigin.SITE -> R.string.rule_sites
                        RuleOrigin.SET -> R.string.rule_sets
                        RuleOrigin.CUSTOM -> R.string.custom_title
                        RuleOrigin.SMART -> R.string.smart_title
                        RuleOrigin.PROFILE -> R.string.rule_source
                        RuleOrigin.BUILTIN -> R.string.preview_builtin
                    }
                    Caption(tr(origin) + " · " + tr(R.string.preview_order, result.index + 1))
                    Text(result.condition + "  →  " + (table.labels[result.target] ?: result.target), color = palette.primary)
                    if (result.skipped) Caption(tr(R.string.preview_skipped))
                    location.key?.let { key ->
                        LiteTool({ edit(key) }, tone = Tone.Plain) { Text(tr(R.string.edit)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchDialog(state: DemoState, p: Profile, close: () -> Unit, say: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val parsed = remember(input, p) { p.parseBatch(input) }
    val saved = tr(R.string.saved)
    val copied = tr(R.string.copied)
    val context = LocalContext.current
    LiteDialog(tr(R.string.policy_batch), close, tr(R.string.cancel), secure = true) {
        Caption(tr(R.string.batch_note))
        Caption("DOMAIN-SUFFIX,example.org,DIRECT")
        LiteField(input, tr(R.string.policy_batch), error = parsed.error != null,
            minLines = 3, maxLines = 7) { if (it.length <= 16384) input = it }
        parsed.error?.let { Caption(tr(R.string.invalid_line) + " · " + tr(R.string.line) + " $it", palette.error) }
        LiteTool({
            context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("ClashLite", p.exportText()))
            close()
            say(copied)
        }, enabled = p.routes.isNotEmpty()) { Text(tr(R.string.export_rules)) }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({
                if (state.profile != p) say(context.getString(R.string.conflict))
                else {
                    val updated = p.routes + parsed.rules
                    state.save(p.copy(routes = updated,
                        routeOrder = orderedRoutes(p.routes, p.routeOrder) + parsed.rules.keys), true)
                    close()
                    say(if (state.running) context.getString(R.string.reconnect_rules) else saved)
                }
            }, enabled = parsed.rules.isNotEmpty() && !state.busy) {
                Text(tr(R.string.import_rules) + " · " + parsed.rules.size)
            }
        }
    }
}

@Composable
internal fun RouteEditor(state: DemoState, p: Profile, old: String, close: () -> Unit, say: (String) -> Unit, seed: String = "",
                         side: Boolean = false, knownApps: List<AppRow>? = null, source: List<String>? = null) {
    val app = old.startsWith("app:")
    val ids = remember(p.groups,p.nodes,p.directory,p.subscription?.selectors) { p.targets().keys.toList() }
    val destinations = routeLabels(p)
    var input by remember(old) { mutableStateOf(old.substringAfter(':').ifEmpty { seed }) }
    var target by remember(old) { mutableIntStateOf(p.routes[old] ?: 1) }
    val initialRoutes = remember(p.id, old) { p.routes }
    val initialSource = remember(p.id, old) { p.subscription?.sealedNodes }
    val initialNodes = remember(p.id, old) { p.directory }
    val types = ruleTypes.keys.filter { it != "app" && it != "set" }
    var match by remember(old) { mutableIntStateOf(types.indexOf(old.substringBefore(':')).coerceAtLeast(0)) }
    val kind = if (app) "app" else types[match]
    val normalized = normalizeRoute(kind, input)
    val key = "$kind:$normalized"
    val invalid = normalized == null || (key != old && key in p.routes) ||
        (old !in p.routes && p.routes.size >= 256) || target !in ids
    val context = LocalContext.current
    var deleting by remember(old) { mutableStateOf(false) }
    fun commit(remove: Boolean) {
        if (state.busy) return say(context.getString(R.string.conflict))
        val current = state.profile
        if (current == null || current.id != p.id || current.routes != initialRoutes || current.directory != initialNodes ||
            current.subscription?.sealedNodes != initialSource || target !in current.targets()) {
            say(context.getString(R.string.conflict))
            return
        }
        val updated = if (remove) current.copy(routes = current.routes - old, routeOrder = current.routeOrder - old) else current.withRoute(old, key, target)
        state.save(updated, true)
        close()
        say(context.getString(when {
            state.running -> R.string.reconnect_rules
            remove -> R.string.removed
            else -> R.string.saved
        }))
    }
    if (deleting) LiteDialog(tr(R.string.rule_delete_title), { deleting = false }, secure = true) {
        Text(old.substringAfter(':'))
        DialogFooter(divided = true) {
            LiteTool({ deleting = false }) { Text(tr(R.string.cancel)) }
            LiteAction({ deleting = false; commit(true) }, enabled = !state.busy, tone = Tone.Danger) {
                Text(tr(R.string.remove))
            }
        }
    }
    RuleEditorFrame(tr(if (app) R.string.apps else R.string.rule_editor_title), side, close) {
        if (!app) ChoiceMenu(tr(R.string.match_type), types.map {
            when (it) {
                "site" -> tr(R.string.by_suffix)
                "host" -> tr(R.string.by_host)
                "word" -> tr(R.string.by_keyword)
                else -> ruleTypes.getValue(it)
            }
        }, match) { match = it }
        val example = when (kind) {
            "port" -> "80/443/8000-8100"
            "network" -> "TCP / UDP"
            "v4" -> "192.0.2.0/24"
            "v6" -> "2001:db8::/32"
            "wild" -> "*.example.org"
            "word" -> "example"
            "geosite" -> "cn"
            "geoip" -> "CN"
            else -> "example.org"
        }
        if (app && seed.isNotBlank()) {
            val row = knownApps?.firstOrNull { it.id == seed }
            Text(row?.label ?: seed, fontWeight = FontWeight.SemiBold)
            if (row != null && row.label != seed) Caption(seed)
        } else {
            LiteField(input, if (app) tr(R.string.package_name) else ruleTypes.getValue(kind),
                error = input.isNotBlank() && invalid) { input = it.take(512) }
            if (app) AppPicker(p, knownApps = knownApps, source = source) { input = it }
        }
        if (kind == "site") {
            LiteTool({ input = "GitHub" }, icon = R.drawable.ic_globe_02) { Text("GitHub") }
            Caption(if (input == "GitHub") githubSites.joinToString(" · ") else normalized ?: example)
        } else if (kind in listOf("geoip","geosite")) {
            Caption(tr(R.string.rule_geo_hint))
        } else if (!app) Caption(example)
        ChoiceMenu(tr(R.string.destination), destinations, ids.indexOf(target).coerceAtLeast(0), searchable = true) { target = ids[it] }
        DialogFooter(divided = true, leading = if (old in p.routes) {
            { IconTool(R.drawable.ic_delete_02, tr(R.string.remove), danger = true) { deleting = true } }
        } else null) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({ commit(false) }, enabled = !invalid && !state.busy) { Text(tr(R.string.save)) }
        }
    }
}

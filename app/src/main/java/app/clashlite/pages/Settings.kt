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
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.clashlite.vpn.geoReady
import app.clashlite.vpn.installGeo
import app.clashlite.vpn.syncRules
import app.clashlite.vpn.NetworkOptions
import app.clashlite.vpn.probeNames
import app.clashlite.vpn.probeTimeouts


@Composable
fun Settings(state: DemoState, bottom: Dp, say: (String) -> Unit,
             appearance: @Composable () -> Unit, search: Boolean, closeSearch: () -> Unit, go: (Page) -> Unit) {
    var tool by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var diagnosticText by remember { mutableStateOf<String?>(null) }
    val diagnosticExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = diagnosticText
        diagnosticText = null
        if (uri != null && text != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                        .bufferedWriter().use { it.write(text) }
                }.isSuccess
            }
            say(context.getString(if (ok) R.string.saved else R.string.log_export_failed))
        }
    }
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by remember(search) { mutableStateOf("") }
    val sections = listOf(
        listOf(R.string.pref_general,R.string.appearance,R.string.theme,R.string.lang,R.string.pref_accent,R.string.minimal_home),
        listOf(R.string.pref_general,R.string.vpn_settings,R.string.vpn_notifications,R.string.pref_shortcuts),
        listOf(R.string.pref_network,R.string.pref_port,R.string.pref_sniff,R.string.pref_ipv6),
        listOf(R.string.pref_security,R.string.custom_dns,R.string.dns_query,R.string.dns_clear),
        listOf(R.string.pref_data,R.string.profiles,R.string.history,R.string.rules,R.string.rule_check,R.string.geo_install,R.string.pref_backup,R.string.restore,R.string.pref_file_access),
        listOf(R.string.pref_advanced,R.string.tools,R.string.connections,R.string.logs,R.string.tests,R.string.pref_probe,R.string.pref_timeout,R.string.pref_config,R.string.restore_defaults),
        listOf(R.string.pref_about,R.string.version,R.string.licenses,R.string.check_updates,R.string.about_app,
            R.string.about_section_info,R.string.about_section_links,R.string.about_license,
            R.string.about_section_updates,R.string.app_auto_check,R.string.app_channel,R.string.app_mirror,
            R.string.app_stable,R.string.app_beta,
            R.string.about_website,R.string.about_source,R.string.about_releases,R.string.about_repository,R.string.about_community)
    )
    val titles = sections.map { it.first() }.distinct()
    val matched = sections.indices.filter { i ->
        if (query.isBlank()) sections[i].first() == titles[tab]
        else sections[i].any { context.getString(it).contains(query.trim(),true) } ||
            (i == 4 && "GeoSite GeoIP".contains(query.trim(),true)) ||
            (i == 6 && "ClashLite Concord GitHub Telegram".contains(query.trim(),true))
    }
    val list = rememberLazyListState()
    LaunchedEffect(tab,query) { list.scrollToItem(0) }
    androidx.activity.compose.BackHandler(enabled = search || tab != 0) {
        if (search) closeSearch() else tab = 0
    }
    Column(Modifier.fillMaxSize()) {
        if (search) LiteField(query, tr(R.string.pref_search), search = true, onCanvas = true) { query = it.take(80) }
        else AdaptiveTabs(titles.map { tr(it) }, tab) { tab = it }
        LazyColumn(state = list,contentPadding = PaddingValues(top = 8.dp,bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (matched.isEmpty()) item("empty") { EmptyHint(tr(R.string.no_results),Modifier.fillParentMaxHeight(.65f)) }
            items(matched,key = { it }) { i ->
                if (query.isNotBlank()) Caption(tr(sections[i].first()),palette.primary)
                when (i) {
                    0 -> appearance()
                    1 -> Panel {
                        SectionTitle(R.drawable.ic_power, tr(R.string.pref_startup))
                        PrefLink(tr(R.string.vpn_notifications)) {
                            val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                            runCatching { context.startActivity(intent) }.onFailure { say(context.getString(R.string.core_error)) }
                        }
                        PrefLink(tr(R.string.vpn_settings)) { openSystemVpn(context, say) }
                        SettingDivider()
                        TileShortcut(state, say)
                    }
                    2 -> Panel { NetworkControls(state) }
                    3 -> Panel {
                        SettingAction(tr(R.string.custom_dns), tr(R.string.edit),
                            tr(if (state.profile?.dns.isNullOrBlank()) R.string.dns_default else R.string.pref_custom_active),
                            icon = R.drawable.ic_shield) {
                            if (state.profile == null) go(Page.Profiles) else tool = R.string.custom_dns
                        }
                        PrefLink(tr(R.string.dns_query)) { tool = R.string.dns_query }
                        SettingDivider()
                        SettingAction(tr(R.string.pref_dns_cache), tr(R.string.clear), enabled = state.running) {
                            state.measure(app.clashlite.vpn.DNS_CLEAR,-1)
                        }
                    }
                    4 -> {
                        Panel {
                            SettingAction(tr(R.string.profiles), tr(R.string.manage),
                                tr(R.string.pref_counts,state.profiles.size,state.profile?.nodes?.size ?: 0),
                                icon = R.drawable.ic_backup) { go(Page.Profiles) }
                            if (state.profile != null) PrefLink(tr(R.string.history)) { tool = R.string.history }
                            PrefLink(tr(R.string.pref_backup)) { tool = R.string.pref_backup }
                            PrefLink(tr(R.string.rules)) { go(Page.Rules) }
                            SettingDivider()
                            FileAccessSetting(context, say)
                        }
                        Spacer(Modifier.height(12.dp))
                        RuleData(state,say)
                    }
                    5 -> AdvancedSections(state, { tool = it }) {
                        diagnosticText = diagnosticReport(context, state)
                        runCatching { diagnosticExport.launch("ClashLite-diagnostic.txt") }
                            .onFailure { diagnosticText = null; say(context.getString(R.string.log_export_failed)) }
                    }
                    6 -> AboutTab(version, state.appUpdates, say)
                }
            }
        }
    }
    val close = { tool = 0 }
    when (tool) {
        0 -> Unit
        R.string.pref_backup -> ProfileArchive(state,say,close)
        R.string.connections -> ToolDialog(tr(tool),close,secure = true) { Connections(state,say) }
        R.string.logs -> ToolDialog(tr(tool),close) { Logs(state,say) }
        R.string.pref_config -> LiteDialog(tr(tool),close,secure = true) {
            val profile = state.profile
            if (profile == null) EmptyHint(tr(R.string.no_profiles))
            else {
                ProfileSummary(profile)
                Caption(tr(R.string.mode) + " · " + tr(listOf(R.string.rule,R.string.global,R.string.direct)[state.mode]))
                Caption(tr(R.string.rule_sets) + " · " + profile.ruleSets.size)
                Caption(tr(R.string.pref_ipv6) + " · " + tr(protectionLabel(state.options.ipv6)))
                Caption(tr(R.string.pref_probe) + " · " + probeNames[state.options.target] + " · " + state.options.timeout + " ms")
            }
        }
        R.string.custom_dns -> state.profile?.let { DnsEditor(state,it,say,close) }
        R.string.history -> state.profile?.let { History(state,it,close,say) }
        R.string.dns_query -> LiteDialog(tr(tool),close,secure = true) { DnsTools(state) }
        R.string.tests -> LiteSheet(tr(tool),close) { Probes(state) }
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(label, Modifier.weight(.44f).alignByBaseline(), fontSize = 14.sp, lineHeight = 20.sp,
            fontWeight = FontWeight.Medium)
        Text(value, Modifier.weight(.56f).alignByBaseline(), color = palette.onSurfaceVariant,
            fontSize = 14.sp, lineHeight = 20.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Start)
    }
}

@Composable
private fun CollapsibleNoticeRow(title: String, open: Boolean, toggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val angle by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, label = "notices")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().optionHover().clickable(onClick = toggle).heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.graphicsLayer { rotationZ = angle }) {
                Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.onSurfaceVariant)
            }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                SettingDivider()
                content()
            }
        }
    }
}

@Composable
private fun AboutHeader(version: String, checking: Boolean, enabled: Boolean, check: () -> Unit, debug: () -> Unit) {
    val taps = remember { DebugTaps() }
    val trigger = if (app.clashlite.BuildConfig.DEBUG_VERIFIER.isEmpty()) Modifier else Modifier.clickable {
        if (taps.tap(android.os.SystemClock.elapsedRealtime())) debug()
    }
    val versionLabel = tr(R.string.version) + " " + version
    val update = tr(if (checking) R.string.testing else R.string.check_updates)
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp)) {
        val titleStyle = LocalTextStyle.current.copy(fontWeight = FontWeight.Bold, fontSize = 21.sp)
        val subtitleStyle = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 18.sp)
        val full = versionLabel + "  ·  " + tr(R.string.about_tagline)
        val buttonWidth = with(density) {
            measure.measure(update, MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold)).size.width.toDp() + 42.dp
        }
        val required = with(density) {
            maxOf(measure.measure("Clash Lite", titleStyle).size.width,
                measure.measure(versionLabel, subtitleStyle).size.width).toDp()
        }
        val iconOnly = maxWidth < required + buttonWidth + 78.dp
        val compact = iconOnly && maxWidth < required + 118.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp)) {
            Image(androidx.compose.ui.res.painterResource(R.drawable.cat), null,
                Modifier.size(if (compact) 38.dp else 52.dp).clip(CircleShape).then(trigger))
            BoxWithConstraints(Modifier.weight(1f)) {
                val subtitle = when {
                    measure.measure(full, subtitleStyle).size.width <= constraints.maxWidth -> full
                    measure.measure(versionLabel, subtitleStyle).size.width <= constraints.maxWidth -> versionLabel
                    else -> "v$version"
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Clash Lite", modifier = trigger, style = titleStyle, letterSpacing = (-.4).sp)
                    Text(subtitle, style = subtitleStyle, maxLines = 1, softWrap = false,
                        color = palette.onSurfaceVariant, modifier = Modifier.horizontalScroll(rememberScrollState()))
                }
            }
            if (iconOnly) IconTool(R.drawable.ic_refresh, update, enabled = enabled && !checking, onClick = check)
            else LiteTool(check, enabled = enabled && !checking) { Text(update, maxLines = 1) }
        }
    }
}

@Composable
private fun AboutTab(version: String, updates: AppUpdates, say: (String) -> Unit) {
    val ctx = LocalContext.current
    var noticesOpen by remember { mutableStateOf(false) }

    fun openExternalUrl(url: String) {
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
        }.onFailure { say(ctx.getString(R.string.release_error)) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        var debug by remember { mutableStateOf(false) }
        AboutHeader(version, updates.checking, !updates.transferring, updates::checkNow) { debug = true }
        if (debug) DebugGate(say) { debug = false }
        UpdatePanel(updates)

        Panel {
            SectionTitle(R.drawable.ic_info, tr(R.string.about_section_info))
            Spacer(Modifier.height(4.dp))
            AboutInfoRow(tr(R.string.about_core), "Concord v0.1.0+3")
            SettingDivider()
            AboutInfoRow(tr(R.string.about_ui), "Jetpack Compose · Android " + android.os.Build.VERSION.RELEASE)
            SettingDivider()
            AboutInfoRow(tr(R.string.about_license), "GPL-3.0-or-later")
            SettingDivider()
            CollapsibleNoticeRow(tr(R.string.licenses), noticesOpen, { noticesOpen = !noticesOpen }) {
                AboutInfoRow("AndroidX · Compose · M3", "Apache-2.0")
                AboutInfoRow("ZXing Core 3.5.3", "Apache-2.0")
                AboutInfoRow("SnakeYAML Engine 2.9", "Apache-2.0")
                AboutInfoRow("Hugeicons · Rain UI", "MIT")
                AboutInfoRow("Simple Icons · GitHub", "CC0")
                AboutInfoRow("Concord v0.1.0+3", "GPL-3.0-or-later")
                AboutInfoRow("MetaCubeX/meta-rules-dat", "GeoSite · Country.mmdb")
                AboutInfoRow("ClashLite-Rules", "mainland · overseas")
            }
        }

        Panel {
            SectionTitle(R.drawable.ic_link_01, tr(R.string.about_section_links))
            ProjectLink(R.string.about_website, R.drawable.ic_globe_02, "clashlite.github.io") {
                openExternalUrl("https://clashlite.github.io/ClashLite-web/")
            }
            ProjectLink(R.string.about_source, R.drawable.mark_github, "ClashLite / ClashLite-Android") {
                openExternalUrl("https://github.com/ClashLite/ClashLite-Android")
            }
            ProjectLink(R.string.about_releases, R.drawable.ic_layers, "GitHub Releases") {
                openExternalUrl("https://github.com/ClashLite/ClashLite-Android/releases")
            }
            ProjectLink(R.string.about_repository, R.drawable.mark_github, "ClashLite / ClashLite-web") {
                openExternalUrl("https://github.com/ClashLite/ClashLite-web")
            }
            ProjectLink(R.string.about_community, R.drawable.mark_telegram, "Telegram") {
                openExternalUrl("https://t.me/+aDylVteIMMJhZGU1")
            }
        }
    }
}

@Composable
private fun ProjectLink(title: Int, mark: Int, destination: String, open: () -> Unit) {
    val ink = when (mark) {
        R.drawable.mark_github -> palette.onSurface
        R.drawable.mark_telegram -> if (palette.isDark) androidx.compose.ui.graphics.Color(0xff63c7ff)
            else androidx.compose.ui.graphics.Color(0xff087eb7)
        R.drawable.ic_layers -> palette.tertiary
        else -> palette.primary
    }
    HorizontalDivider(Modifier.padding(start = 50.dp, top = 4.dp, bottom = 4.dp), color = palette.outlineVariant)
    Row(Modifier.fillMaxWidth().optionHover().clickable(role = Role.Button, onClick = open)
        .heightIn(min = 60.dp).padding(horizontal = 3.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
        Box(Modifier.size(38.dp).background(ink.copy(.09f), controlShape), contentAlignment = Alignment.Center) {
            Glyph(mark, size = 22.dp, tint = ink)
        }
        Column(Modifier.weight(1f)) {
            Text(tr(title), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Caption(destination)
        }
        Glyph(R.drawable.ic_arrow_up_right, size = 16.dp, tint = palette.onSurfaceVariant)
    }
}

@Composable
private fun NetworkControls(state: DemoState) {
    val current = state.options
    val editable = state.synced && !state.busy && !state.running
    Toggle(tr(R.string.pref_ipv6), current.ipv6, enabled = editable) {
        state.updateOptions(current.copy(ipv6 = it))
    }
    SettingDivider()
    SettingSelect(tr(R.string.pref_sniff), listOf(tr(R.string.auto), tr(R.string.enabled), tr(R.string.disabled)),
        current.sniff, enabled = editable) { state.updateOptions(current.copy(sniff = it)) }
    SettingDivider()
    NumericSetting(tr(R.string.pref_port), current.port, 1024..65535, editable) {
        state.updateOptions(current.copy(port = it))
    }
    if (state.running || state.busy) Caption(tr(R.string.stop_before_change))
}

@Composable
private fun AdvancedSections(state: DemoState, openTool: (Int) -> Unit, exportDiagnostic: () -> Unit) {
    val current = state.options
    var reset by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            SectionTitle(R.drawable.ic_activity, tr(R.string.pref_probe_section))
            val editable = state.synced && !state.running && !state.busy
            SettingSelect(tr(R.string.pref_probe), probeNames, current.target, enabled = editable,
                marks = listOf(R.drawable.mark_google to false, R.drawable.mark_cloudflare to false,
                    R.drawable.mark_apple to true, R.drawable.mark_microsoft to false)) {
                state.updateOptions(current.copy(target = it))
            }
            SettingDivider()
            SettingSelect(tr(R.string.pref_timeout),
                probeTimeouts.map { if (it % 1000 == 0) "${it / 1000} s" else "${it / 1000.0} s" },
                probeTimeouts.indexOf(current.timeout).coerceAtLeast(0), enabled = editable) {
                state.updateOptions(current.copy(timeout = probeTimeouts[it]))
            }
        }
        Panel {
            SectionTitle(R.drawable.ic_code, tr(R.string.tools))
            PrefLink(tr(R.string.pref_config)) { openTool(R.string.pref_config) }
            listOf(R.string.connections, R.string.logs, R.string.tests).forEach { id ->
                PrefLink(tr(id)) { openTool(id) }
            }
            PrefLink(tr(R.string.log_diagnostic_export), exportDiagnostic)
        }
        Panel {
            SettingAction(tr(R.string.pref_reset), tr(R.string.restore_defaults),
                if (state.running || state.busy) tr(R.string.stop_before_change) else null,
                icon = R.drawable.ic_refresh, enabled = state.synced && !state.running && !state.busy && current != NetworkOptions(),
                tone = Tone.Danger) { reset = true }
        }
    }
    if (reset) LiteDialog(tr(R.string.restore_defaults), { reset = false }) {
        Caption(tr(R.string.pref_reset_note))
        DialogFooter(divided = true) {
            LiteTool({ reset = false }) { Text(tr(R.string.cancel)) }
            LiteAction({ state.updateOptions(NetworkOptions()); reset = false }, enabled = !state.running && !state.busy) {
                Text(tr(R.string.confirm))
            }
        }
    }
}

@Composable
private fun FileAccessSetting(context: android.content.Context, say: (String) -> Unit) {
    fun hasAllFilesAccess(): Boolean = android.os.Build.VERSION.SDK_INT < 30 ||
        runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false)
    var allFiles by remember { mutableStateOf(hasAllFilesAccess()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allFiles = hasAllFilesAccess()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    SettingAction(
        tr(R.string.pref_file_access),
        tr(if (allFiles) R.string.pref_file_access_enabled else R.string.pref_file_access_open),
        tr(if (allFiles) R.string.pref_file_access_all else R.string.pref_file_access_system),
        icon = R.drawable.ic_backup
    ) {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            say(context.getString(R.string.pref_file_access_enabled))
            return@SettingAction
        }
        runCatching {
            context.startActivity(android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:${context.packageName}")
            ))
        }.onFailure { say(context.getString(R.string.pref_file_access_failed)) }
    }
}

private fun openSystemVpn(context: android.content.Context, say: (String) -> Unit) {
    app.clashlite.vpn.openVpnSettings(context) { say(context.getString(R.string.vpn_settings_missing)) }
}

@Composable
internal fun PrefLink(label: String, click: () -> Unit) {
    SettingDivider()
    SettingRow(label, open = click) {
        Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.onSurfaceVariant)
    }
}

@Composable
internal fun DnsEditor(state: DemoState, p: Profile, say: (String) -> Unit, close: () -> Unit) {
    var input by remember(p.id) { mutableStateOf(p.dns) }
    val original = remember(p.id) { p.dns }
    val context = LocalContext.current
    LiteDialog(tr(R.string.custom_dns),close,tr(R.string.cancel),secure = true) {
        LiteField(input,tr(R.string.dns_list),error = !validServers(input),maxLines = 4) { input = it.trim().take(4096) }
        Caption(tr(R.string.dns_note))
        LiteTool({ input = "" }) { Text(tr(R.string.dns_default)) }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(R.string.cancel)) }
            LiteAction({
                val current = state.profile
                if (current == null || current.id != p.id || current.dns != original) say(context.getString(R.string.conflict))
                else {
                    state.save(current.copy(dns = input),true)
                    close()
                    say(context.getString(if (state.running) R.string.reconnect_rules else R.string.saved))
                }
            },enabled = validServers(input) && !state.busy) { Text(tr(R.string.save)) }
        }
    }
}

@Composable
private fun RuleData(state: DemoState, say: (String) -> Unit) {
    val context = LocalContext.current
    var task by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(task) {
        val action = task
        if (action == 0) {
            if (ready == null) ready = withContext(Dispatchers.IO) { runCatching { context.geoReady(true) }.getOrDefault(false) }
            return@LaunchedEffect
        }
        val geo = action == R.string.geo_install
        val ok = withContext(Dispatchers.IO) {
            runCatching { if (geo) { context.installGeo(); true } else context.syncRules(true) }.getOrDefault(false)
        }
        if (geo) ready = ok
        state.log(action,ok)
        say(context.getString(if (geo) (if (ok) R.string.geo_ready else R.string.geo_fail)
            else if (ok) R.string.verified else R.string.verify_fail))
        task = 0
    }
    Panel {
        val last = context.getSharedPreferences("rule-sync",android.content.Context.MODE_PRIVATE).getLong("last",0)
        SettingAction("ClashLite-Rules", tr(if (task == R.string.rule_check) R.string.testing else R.string.rule_check),
            if (last > 0) tr(R.string.last_check) + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last)) else null,
            enabled = task == 0) { task = R.string.rule_check }
        SettingDivider()
        SettingAction("GeoSite · GeoIP", tr(if (task == R.string.geo_install) R.string.testing else R.string.geo_install),
            tr(when (ready) {
                null -> R.string.testing
                true -> R.string.geo_ready
                false -> R.string.geo_info
            }), enabled = task == 0) {
            if (state.busy || state.running) say(context.getString(R.string.stop_before_change))
            else task = R.string.geo_install
        }
    }
}

@Composable
private fun TileShortcut(state: DemoState, say: (String) -> Unit) {
    val context = LocalContext.current
    var requested by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    SettingAction(tr(R.string.pref_shortcuts), tr(R.string.pref_add_tile), enabled = !requested) { preview = true }
    if (!preview) return
    TilePrompt(state.running, state.protection.managed, false, { preview = false }) {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            preview = false
            requested = true
            runCatching {
                context.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                    android.content.ComponentName(context,app.clashlite.vpn.VpnTile::class.java),
                    "ClashLite", android.graphics.drawable.Icon.createWithResource(context,R.drawable.ic_tile_cat),
                    context.mainExecutor
                ) { result ->
                    requested = false
                    say(context.getString(when (result) {
                        android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> R.string.pref_tile_added
                        android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> R.string.tile_exists
                        else -> R.string.pref_tile_skip
                    }))
                }
            }.onFailure { requested = false; say(context.getString(R.string.pref_tile_hint)) }
        }
    }
}

@Composable
internal fun TilePrompt(running: Boolean, managed: Boolean, demo: Boolean, close: () -> Unit, add: () -> Unit) {
    val supported = android.os.Build.VERSION.SDK_INT >= 33
    LiteDialog(tr(R.string.pref_shortcuts), close, tr(R.string.cancel)) {
        if (demo) Caption(tr(R.string.debug_preview), palette.primary)
        val fill = if (running) palette.primaryContainer else palette.surfaceContainerLow
        val ink = if (running) palette.onPrimaryContainer else palette.onSurface
        Surface(Modifier.fillMaxWidth(), color = fill, shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(40.dp).background(if (running) palette.primary else palette.surface, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_tile_cat, size = 30.dp, tint = if (running) palette.onPrimary else palette.primary)
                }
                Column(Modifier.weight(1f)) {
                    Text("ClashLite", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    Caption(tr(app.clashlite.vpn.tileAction(running, false, managed)))
                }
                NetworkTag(tr(if (running) R.string.connected else R.string.off))
            }
        }
        Caption(tr(if (supported) R.string.tile_explain else R.string.pref_tile_hint))
        DialogFooter(divided = true) {
            if (supported) {
                LiteTool(close) { Text(tr(R.string.cancel)) }
                LiteAction(add) { Text(tr(R.string.pref_add_tile)) }
            } else LiteAction(close) { Text(tr(R.string.done)) }
        }
    }
}

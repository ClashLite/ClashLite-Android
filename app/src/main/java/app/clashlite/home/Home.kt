package app.clashlite.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.vpn.EXIT
import app.clashlite.vpn.MANUAL_EXIT
import app.clashlite.pages.*
import app.clashlite.ui.*
import java.util.Locale

@Composable
fun Home(state: DemoState, active: Boolean, bottom: Dp, extraCards: Int, minimal: Boolean,
         go: (Page) -> Unit, say: (String) -> Unit) {
    val p = state.profile
    val node = state.node
    val balanced = p?.pool?.kind == app.clashlite.demo.BALANCE
    val mode = state.mode
    val running = state.running
    val start = state.start
    val context = LocalContext.current
    val local = rememberNetworkExit(active && !running && state.synced && !state.busy) {
        say(context.getString(R.string.no_exit))
    }
    // 同一会话仅自动查询一次。失败后保留手动重试，避免重组或切页重复请求。
    val autoExit = active && running && state.synced && !state.busy &&
        !state.exitRequested && state.exitInfo == null && state.checking == 0
    LaunchedEffect(autoExit, start) {
        if (autoExit) state.measure(EXIT, -1)
    }
    if (minimal) {
        MinimalHome(state, active, local, bottom, go)
        return
    }
    val clock = demoClock(start, active && running)
    var picking by remember(p?.id, p?.active, mode) { mutableStateOf(false) }
    if (picking && p != null) NodePicker(state, p, { picking = false }) {
        picking = false
        go(Page.Nodes)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 680.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p == null && !running) item("import") {
                ClickablePanel(onClick = { go(Page.Profiles) }, contentPadding = PaddingValues(20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Image(androidx.compose.ui.res.painterResource(if (palette.isDark)
                            R.drawable.home_sleep_dark else R.drawable.home_sleep_light), null, Modifier.width(112.dp).aspectRatio(244f/106f))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.empty_profile), fontWeight = FontWeight.SemiBold)
                            Caption(stringResource(R.string.import_title), palette.primary)
                        }
                        Glyph(R.drawable.ic_arrow_right_01, tint = palette.primary)
                    }
                }
            } else item("service") {
                Panel {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val dotColor = if (running) palette.tertiary else palette.onSurfaceVariant
                            Surface(
                                shape = CircleShape,
                                color = if (running) palette.tertiary.copy(.14f) else palette.surfaceContainer
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(10.dp), contentAlignment = Alignment.Center) {
                                        Spacer(Modifier.size(10.dp).background(dotColor.copy(if (running) .24f else .14f), CircleShape))
                                        Spacer(Modifier.size(6.5.dp).background(dotColor, CircleShape))
                                    }
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        stringResource(if (running) R.string.connected else R.string.off),
                                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = dotColor
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Duration(clock)
                        }
                        Power(running) {
                            if (p == null && !running) return@Power go(Page.Profiles)
                            state.toggleService()

                        }
                    }
                    if (node != null && mode != 2) {
                        val stripShape = RoundedCornerShape(14.dp)
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp)
                                .clip(stripShape)
                                .background(palette.surfaceContainerLow)
                                .clickable(enabled = !state.busy) { picking = true }
                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (balanced) stringResource(R.string.balance) else node.flag + "  " + node.name,
                                Modifier.weight(1f).padding(vertical = 8.dp),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Glyph(R.drawable.ic_arrow_down_01, size = 16.dp, tint = palette.primary)
                            Spacer(Modifier.width(8.dp))
                            if (!balanced) DelayLabel(p?.delay(state.round) ?: -1)
                            Spacer(Modifier.width(6.dp))
                            if (!balanced && p != null) PingButton(state, p.exit)
                        }
                    } else if (p == null) LiteTool({ go(Page.Profiles) }, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.empty_profile)) }
                    if (running && state.sharing) {
                        LiteTool({
                            val copied = runCatching {
                                context.getSystemService(android.content.ClipboardManager::class.java)
                                    .setPrimaryClip(android.content.ClipData.newPlainText("ClashLite", state.options.port.toString()))
                            }.isSuccess
                            say(context.getString(if (copied) R.string.copied else R.string.dashboard_copy_failed))
                        }, tone = Tone.Plain) { Text(stringResource(R.string.dashboard_port) + " " + state.options.port) }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = palette.outlineVariant)
                    ModePicker(state)
                }
            }
            item("traffic") { Traffic(state) }
            val left: @Composable () -> Unit = {
                ExitCard(state, active, local)
            }
            val right: @Composable () -> Unit = {
                if (extraCards and 16 != 0) Panel {
                    Heading(stringResource(R.string.sites_test))
                    Probes(state)
                }
                if (extraCards and 32 != 0) {
                    Detail(R.drawable.ic_filter, stringResource(R.string.protection), stringResource(R.string.kill_switch),
                        stringResource(protectionLabel(state.protection.lockdown))) { go(Page.Settings) }
                }
            }
            if (wide && extraCards != 0) item("dashboard") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { left() }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { right() }
                }
            } else {
                item("exit") { left() }
                if (extraCards != 0) item("extra") { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { right() } }
            }
        }
    }
}

@Composable
private fun ExitCard(state: DemoState, active: Boolean, local: NetworkExit) {
    val running = state.running
    val context = LocalContext.current
    val info = if (running) state.exitInfo else local.info
    val loading = if (running) state.checking == EXIT else local.loading
    val enabled = active && state.synced && !state.busy && state.checking == 0 && !loading
    val query = { if (running) state.measure(EXIT, MANUAL_EXIT) else local.request() }
    val title = stringResource(if (running) R.string.exit_ip else R.string.network_ip)
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(38.dp).background(palette.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(if (running) R.drawable.ic_shield else R.drawable.ic_globe_02, size = 21.dp,
                    tint = palette.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Caption(stringResource(when {
                        loading -> R.string.checking_ip
                        info == null -> R.string.network_source
                        running -> R.string.vpn_link
                        else -> R.string.current_link
                    }))
                    if (!loading && info != null && info.kind > 0) {
                        NetworkTag(stringResource(if (info.kind == 1) R.string.mobile_network else R.string.hosting_network))
                    }
                }
            }
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, strokeCap = StrokeCap.Round)
            else if (info != null) IconTool(R.drawable.ic_refresh, stringResource(R.string.refresh), enabled, onClick = query)
            else LiteTool(query, enabled = enabled, tone = Tone.Accent) {
                Text(stringResource(if (running || local.failed) R.string.retry_ip else R.string.query_ip))
            }
        }
        if (info == null) return@Panel
        val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
        val code = info.country.uppercase(Locale.ROOT).takeIf { it.matches(Regex("[A-Z]{2}")) }.orEmpty()
        val country = if (code.isEmpty()) "" else Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
        val city = cityLabel(info.city, locale.language == "zh")
        val location = listOf(country,city).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().background(palette.surfaceContainerLow, RoundedCornerShape(16.dp))
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.hidden) maskedAddress(info.ip) else info.ip, Modifier.weight(1f),
                    fontSize = if (':' in info.ip) 17.sp else 22.sp, lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = (-.2).sp,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                IconTool(if (state.hidden) R.drawable.ic_eye else R.drawable.ic_eye_off,
                    stringResource(if (state.hidden) R.string.reveal else R.string.conceal)) { state.mask() }
            }
            if (location.isNotBlank() || info.risk >= 0) Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (code.isNotEmpty()) Text(countryFlag(code), fontSize = 18.sp)
                    if (location.isNotBlank()) Caption(location)
                }
                if (info.risk >= 0) RiskBadge(info.risk)

            }
        }
        if (code in regionCenters) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            RegionMap(code, country)
        }
    }
}

@Composable
private fun Duration(clock: State<Long>) {
    val t = clock.value
    Text(
        String.format(Locale.ROOT, "%02d:%02d:%02d", t / 3600, t / 60 % 60, t % 60),
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        letterSpacing = (-0.8).sp,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    )
}

@Composable
internal fun Power(on: Boolean, diameter: Dp = 82.dp, enabled: Boolean = true, toggle: () -> Unit) {
    val label = stringResource(if (on) R.string.stop else R.string.start)
    val c = palette
    val dark = c.isDark
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, spring(.78f, 640f), label = "powerScale")
    val primary = c.primary
    val topHighlight = lerp(primary, Color.White, if (dark) .12f else .10f)
    val discTop by animateColorAsState(if (on) topHighlight else c.surfaceContainer, label = "powerTop")
    val discBottom by animateColorAsState(if (on) primary else c.surfaceContainer, label = "powerBottom")
    val ink by animateColorAsState(if (on) c.onPrimary else c.onSurfaceVariant, label = "powerInk")
    Canvas(
        Modifier.size(diameter)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Button, onClick = toggle)
            .semantics { contentDescription = label }
    ) {
        val unit = size.minDimension / 82f
        val discRadius = 34f * unit
        drawCircle(
            Brush.linearGradient(
                listOf(discTop, discBottom),
                start = Offset(center.x - discRadius, center.y - discRadius),
                end = Offset(center.x + discRadius, center.y + discRadius)
            ),
            radius = discRadius
        )
        val radius = 14f * unit
        val line = 3.3f * unit
        drawArc(ink, -52f, 284f, false, center - Offset(radius, radius),
            Size(radius * 2, radius * 2), style = Stroke(line, cap = StrokeCap.Round))
        drawLine(ink, center - Offset(0f, radius * 1.2f), center, line, StrokeCap.Round)
    }
}

@Composable
private fun Detail(icon: Int, label: String, value: String, tail: String, click: () -> Unit) {
    ClickablePanel(onClick = click, contentPadding = PaddingValues(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier.size(44.dp)
                    .background(palette.primaryContainer, CircleShape)
                    .border(1.dp, palette.primary.copy(if (palette.isDark) .22f else .14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Glyph(icon, tint = palette.primary)
            }
            Column(Modifier.weight(1f)) {
                Caption(label)
                Text(value, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (tail.endsWith("ms")) {
                Surface(shape = CircleShape, color = palette.tertiary.copy(.13f)) {
                    Text(
                        tail,
                        Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.tertiary,
                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                    )
                }
            } else {
                Caption(tail)
            }
            Glyph(R.drawable.ic_arrow_right_01, size = 16.dp, tint = palette.onSurfaceVariant)
        }
    }
}

internal fun maskedAddress(ip: String) = if (':' in ip) "****:****:****:****" else "***.***.***.***"

// 与桌面端一致，展示服务返回的风险分。缺失或越界不能算作零风险。
internal fun riskValue(risk: Int?): Int? = risk?.takeIf { it in 0..100 }

@Composable
internal fun RiskBadge(value: Int, showLabel: Boolean = false) {
    val risk = riskValue(value)
    val riskColor = when (risk) {
        null -> palette.onSurfaceVariant
        in 0..24 -> palette.tertiary
        in 25..49 -> if (palette.isDark) Color(0xffedb774) else Color(0xff916300)
        in 50..74 -> if (palette.isDark) Color(0xffffa16e) else Color(0xffb85012)
        else -> palette.error
    }
    val score = risk?.let { "$it/100" } ?: "—"
    val label = stringResource(R.string.risk) + "  " + score
    val compact = !showLabel && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <
        360 * LocalDensity.current.fontScale
    Surface(Modifier.semantics { contentDescription = label }, shape = CircleShape, color = riskColor.copy(.12f)) {
        Text(if (compact) score else label, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = riskColor)
    }
}

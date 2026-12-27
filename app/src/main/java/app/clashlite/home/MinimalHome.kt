package app.clashlite.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.platform.LocalConfiguration
import app.clashlite.vpn.EXIT
import app.clashlite.vpn.MANUAL_EXIT
import java.util.Locale
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import app.clashlite.R
import app.clashlite.demo.BALANCE
import app.clashlite.demo.DemoState
import app.clashlite.pages.ModePicker
import app.clashlite.ui.*

// 在安全区和页面边距之外绘制，避免渐变在导航或屏幕两侧出现截边。
@Composable
internal fun Modifier.minimalGlow(running: Boolean): Modifier {
    val accent = palette.primary
    val dark = palette.isDark
    val opacity = animateFloatAsState(
        if (running) 1f else .52f, tween(480), label = "minimalGlow"
    )
    return drawWithCache {
        val strength = if (dark) .34f else .24f
        val glow = Brush.radialGradient(
            0f to accent.copy(alpha = strength),
            .42f to accent.copy(alpha = strength * .67f),
            .76f to accent.copy(alpha = strength * .19f),
            1f to accent.copy(alpha = 0f),
            center = Offset(size.width * .5f, size.height * .47f),
            radius = minOf(size.minDimension * .94f, 520.dp.toPx()).coerceAtLeast(1f)
        )
        onDrawBehind { drawRect(glow, alpha = opacity.value) }
    }
}

@Composable
internal fun MinimalHome(state: DemoState, active: Boolean, local: NetworkExit, bottom: Dp, go: (Page) -> Unit) {
    val profile = state.profile
    val running = state.running
    val busy = state.busy || !state.synced
    var expanded by remember(profile?.id, profile?.active, state.mode) { mutableStateOf(false) }
    BackHandler(expanded) { expanded = false }
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = bottom), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth * .64f, (maxHeight * .32f).coerceIn(128.dp, 224.dp))
        val gap = (maxHeight * .035f).coerceIn(10.dp, 30.dp)
        val mapWidth = (maxHeight * .4f).coerceIn(190.dp, 310.dp)
        Column(Modifier.widthIn(max = 408.dp).fillMaxSize().padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(!expanded, enter = fadeIn(), exit = fadeOut()) {
                    Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(gap)) {
                        MinimalRegion(state, active, local, mapWidth)
                        MinimalRates(state)
                        Box(contentAlignment = Alignment.Center) {
                            Power(running, diameter = side, enabled = !busy) {
                                if (!running && profile == null) go(Page.Profiles) else state.toggleService()
                            }
                            if (busy) CircularProgressIndicator(Modifier.size(side * .88f), strokeWidth = 2.dp)
                        }
                    }
                }
                if (profile != null) androidx.compose.animation.AnimatedVisibility(expanded, modifier = Modifier.align(Alignment.BottomCenter),
                    enter = expandVertically(expandFrom = Alignment.Bottom),
                    exit = shrinkVertically(shrinkTowards = Alignment.Bottom)) {
                    SecureNodeList()
                    Panel(contentPadding = PaddingValues(12.dp)) {
                        if (state.mode == 2) ModePicker(state)
                        else {
                            NodeChoices(state, profile, { expanded = false }, Modifier.weight(1f, fill = false)) {
                                expanded = false
                                go(Page.Nodes)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            MinimalNode(state, busy, go, expanded) { expanded = !expanded }
        }
    }
}

// 内联列表没有单独的 Dialog 窗口，在展开及收起动画期间沿用原节点选择器的截屏保护。
@Composable
private fun SecureNodeList() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val added = window.attributes.flags and flag == 0
        if (added) window.addFlags(flag)
        onDispose { if (added) window.clearFlags(flag) }
    }
}

@Composable
private fun MinimalRegion(state: DemoState, active: Boolean, local: NetworkExit, mapWidth: Dp) {
    val running = state.running
    val info = if (running) state.exitInfo else local.info
    val loading = if (running) state.checking == EXIT else local.loading
    val locale = LocalConfiguration.current.locales[0]
    val flag = state.node?.flag
    val preview = remember(flag, state.mode) {
        if (state.mode == 2 || flag == null) null else regionCenters.keys.find { countryFlag(it) == flag }
    }
    val code = if (info == null) preview.orEmpty() else info.country.uppercase(Locale.ROOT)
        .takeIf { it.matches(Regex("[A-Z]{2}")) }.orEmpty()
    val country = remember(code, locale) {
        if (code.isEmpty()) "" else Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
    }
    val city = cityLabel(info?.city.orEmpty(), locale.language == "zh")
    val enabled = active && state.synced && !state.busy && state.checking == 0 && !loading
    val refresh = { if (running) state.measure(EXIT, MANUAL_EXIT) else local.request() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (code in regionCenters) Box(Modifier.widthIn(max = mapWidth)) { RegionMap(code, country) }
        else if (country.isNotEmpty()) Text(country, color = palette.primary)
        if (info == null) {
            if (code.isNotEmpty()) Caption(stringResource(R.string.node_region))
            LiteTool(refresh, enabled = enabled, tone = Tone.Plain) {
                if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(stringResource(when {
                    loading -> R.string.checking_ip
                    running || local.failed -> R.string.retry_ip
                    else -> R.string.query_ip
                }))
            }
        } else {
            val source = stringResource(if (running) R.string.exit_ip else R.string.network_ip)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (state.hidden) maskedAddress(info.ip) else info.ip, Modifier.weight(1f),
                    textAlign = TextAlign.Center, fontSize = if (':' in info.ip) 16.sp else 22.sp,
                    fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else IconTool(R.drawable.ic_refresh, stringResource(R.string.refresh), enabled, onClick = refresh)
                }
                IconTool(if (state.hidden) R.drawable.ic_eye else R.drawable.ic_eye_off,
                    stringResource(if (state.hidden) R.string.reveal else R.string.conceal)) { state.mask() }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                Text(listOf(source, city).filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.weight(1f, fill = false), color = palette.onSurfaceVariant,
                    fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                RiskBadge(info.risk, showLabel = true)
            }
        }
    }
}

// 仅速率区域订阅流量采样，仪表盘不随每个数据点重组。
@Composable
private fun MinimalRates(state: DemoState) {
    SpeedReadout(if (state.running) state.flows.lastOrNull() else null, minimal = true)
}

@Composable
private fun MinimalNode(state: DemoState, busy: Boolean, go: (Page) -> Unit, expanded: Boolean, pick: () -> Unit) {
    val profile = state.profile
    val node = state.node
    val direct = state.mode == 2
    val title = when {
        profile == null -> stringResource(R.string.import_title)
        direct -> stringResource(R.string.direct)
        profile.pool?.kind == BALANCE -> stringResource(R.string.balance)
        node == null -> stringResource(R.string.choose_exit_node)
        else -> node.flag + "  " + node.name.removePrefix(node.flag).trim().ifBlank { node.name }
    }
    LiteAction({
        when {
            profile == null -> go(Page.Profiles)
            else -> pick()
        }
    }, Modifier.widthIn(max = 320.dp).heightIn(min = 48.dp), enabled = expanded || !busy, tone = Tone.Secondary) {
        Text(if (expanded) stringResource(R.string.choose_exit_node) else title, Modifier.weight(1f, fill = false),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Glyph(if (expanded) R.drawable.ic_arrow_down_01 else R.drawable.ic_arrow_up_01, size = 16.dp)
    }
}

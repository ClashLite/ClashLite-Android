package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

@Composable
fun Feed(bottom: Dp, body: LazyListScope.() -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 6.dp, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = body)
}

@Composable
fun Heading(text: String, action: String? = null, click: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = (-0.1).sp)
        if (action != null) LiteTool(click, tone = Tone.Accent) { Text(action) }
    }
}

@Composable
fun SectionTitle(icon: Int, text: String, action: String? = null, click: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Glyph(icon, size = 18.dp, tint = palette.onSurfaceVariant)
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 16.sp, letterSpacing = (-0.1).sp)
        if (action != null) LiteTool(click, tone = Tone.Accent) { Text(action) }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, subtitle: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val interaction = if (enabled) Modifier.optionHover() else Modifier.graphicsLayer { alpha = .55f }
    Row(Modifier.fillMaxWidth().then(interaction).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp, top = 6.dp, bottom = 6.dp)) {
            Text(label, fontSize = 15.sp)
            if (!subtitle.isNullOrBlank()) Caption(subtitle)
        }
        LiteSwitch(checked)
    }
}

@Composable
fun Options(labels: List<String>, selected: Int, onCanvas: Boolean = false, choose: (Int) -> Unit) {
    if (labels.isEmpty()) return
    ScrollableSegments(
        labels = labels,
        selected = selected.coerceIn(labels.indices),
        compact = true,
        onCanvas = onCanvas,
        choose = choose
    )
}

@Composable
fun Entry(value: String, titleId: Int, error: Boolean = false, update: (String) -> Unit) {
    val search = titleId == R.string.search_nodes || titleId == R.string.search
    val numeric = titleId == R.string.test_interval || titleId == R.string.interval
    LiteField(value, tr(titleId), error, search, keyboard = if (numeric) KeyboardType.Number else KeyboardType.Text) {
        if (it.length <= 255) update(it)
    }
}

@Composable
fun EmptyProfile(bottom: Dp, go: () -> Unit) {
    EmptyHint(tr(R.string.no_profiles), Modifier.fillMaxSize().padding(bottom = bottom)) {
        LiteTool(go) { Text(tr(R.string.profiles)) }
    }
}

@Composable
fun PingButton(state: DemoState, index: Int? = null) {
    val cancel = state.testing && (index == null || state.probingIndex == index)
    LiteTool({ if (index == null) state.probe() else state.probeNode(index) }, enabled = !state.busy || cancel, tone = Tone.Accent,
        icon = if (cancel) null else R.drawable.ic_flash) {
        if (cancel) {
            CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        }
        Text(tr(if (cancel) R.string.cancel else R.string.ping))
    }
}

@Composable
fun DelayLabel(ms: Int) {
    Text(
        if (ms < 0) "—" else if (ms > 0) "$ms ms" else tr(R.string.timeout),
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = if (ms > 0) FontWeight.SemiBold else FontWeight.Medium,
        color = palette.latencyColor(ms),
        maxLines = 1,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
    )
}


internal fun protectionLabel(value: Boolean?) = when (value) {
    true -> R.string.enabled
    false -> R.string.disabled
    null -> R.string.check_system
}

@Composable
internal fun RuleModeAction(state: DemoState) {
    LiteAction({ state.setRouteMode(0) }, enabled = !state.busy) {
        Text(tr(if (state.switchingMode == 0) R.string.mode_switching else R.string.rule_switch_mode))
    }
}

@Composable
internal fun ModePicker(state: DemoState) {
    val titles = listOf(tr(R.string.rule), tr(R.string.global), tr(R.string.direct))
    LiteSegments(titles, state.mode, enabled = !state.busy) { state.setRouteMode(it) }
    if (state.switchingMode in titles.indices) Caption(tr(R.string.mode_switching) + " · " + titles[state.switchingMode])
}

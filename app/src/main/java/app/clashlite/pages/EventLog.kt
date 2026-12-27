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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.Build

private val levels = listOf("DEBUG","INFO","WARN","ERROR")
private data class LogLine(val event: DemoState.LogEvent, val text: String)

// 只合并同级别、同类别且相邻的记录。展开和导出仍保留每一次事件。
private fun runs(rows: List<LogLine>): List<List<LogLine>> {
    val groups = mutableListOf<MutableList<LogLine>>()
    for (row in rows) {
        val previous = groups.lastOrNull()?.last()?.event
        if (previous == null || previous.label != row.event.label || previous.level != row.event.level)
            groups.add(mutableListOf())
        groups.last().add(row)
    }
    return groups
}

internal fun diagnosticReport(context: android.content.Context, state: DemoState): String {
    val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        .getOrNull() ?: "unknown"
    val locale = context.resources.configuration.locales[0]?.toLanguageTag().orEmpty().ifBlank { "unknown" }
    val mode = listOf(R.string.rule, R.string.global, R.string.direct).getOrNull(state.mode)
        ?.let { runCatching { context.getString(it) }.getOrNull() } ?: "unknown"
    val clock = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    val output = StringBuilder()
    output.appendLine("ClashLite diagnostic report")
    output.appendLine("generated_at=${clock.format(Date())}")
    output.appendLine("app_version=$version")
    output.appendLine("android_release=${Build.VERSION.RELEASE}")
    output.appendLine("android_sdk=${Build.VERSION.SDK_INT}")
    output.appendLine("abi=${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
    output.appendLine("locale=$locale")
    output.appendLine("vpn_running=${state.running}")
    output.appendLine("state_busy=${state.busy}")
    output.appendLine("state_synced=${state.synced}")
    output.appendLine("route_mode=$mode")
    output.appendLine("profiles=${state.profiles.size}")
    output.appendLine("active_profile=${state.profile != null}")
    output.appendLine("app_events=${state.events.size}")
    output.appendLine("core_events=${state.coreEvents.size}")
    output.appendLine("privacy=No subscription URLs, node names, IP addresses or raw exception text are included.")
    fun appendEvents(name: String, rows: List<DemoState.LogEvent>) {
        output.appendLine("[$name]")
        rows.asReversed().forEach { row ->
            val label = runCatching { context.getString(row.label) }.getOrDefault("event_${row.label}")
            val level = levels.getOrNull(row.level) ?: "UNKNOWN"
            output.append(clock.format(Date(row.time))).append(' ').append(level).append(' ').appendLine(label)
        }
    }
    appendEvents("application", state.events)
    appendEvents("core", state.coreEvents)
    return output.toString()
}

@Composable
internal fun Logs(state: DemoState, say: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var source by remember { mutableIntStateOf(0) }
    var level by remember(source) { mutableIntStateOf(-1) }
    var oldest by remember { mutableStateOf(false) }
    var paused by remember(source) { mutableStateOf<List<DemoState.LogEvent>?>(null) }
    var expanded by remember(source,level,query,oldest) { mutableStateOf<Long?>(null) }
    var clear by remember { mutableStateOf(false) }
    var export by remember { mutableStateOf<String?>(null) }
    var exportName by remember { mutableStateOf("ClashLite-logs.txt") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exportFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = export
        export = null
        if (uri != null && text != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(text) }
                }.isSuccess
            }
            say(context.getString(if (ok) R.string.saved else R.string.log_export_failed))
        }
    }
    DisposableEffect(state,source,paused == null) {
        state.showLogs = source == 1 && paused == null
        onDispose { state.showLogs = false }
    }
    val entries = if (source == 0) state.events else state.coreEvents
    val snapshot = paused ?: entries.toList()
    val clock = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.ROOT) }
    val lines = remember(snapshot,query,oldest,context) {
        (if (oldest) snapshot.asReversed() else snapshot).map {
            LogLine(it,clock.format(Date(it.time)) + "  " + levels[it.level] + " · " + context.getString(it.label))
        }.filter { it.text.contains(query.trim(),true) }
    }
    val visible = lines.filter { level < 0 || it.event.level == level }
    val grouped = runs(visible)
    LiteSegments(listOf(tr(R.string.application),tr(R.string.core_log)),source) { source = it }
    LiteField(query,tr(R.string.search),search = true) { query = it.take(180) }
    val filters = if (source == 1) listOf(-1,0,1,2,3) else listOf(-1,1,2,3)
    Options(filters.map { i ->
        if (i < 0) tr(R.string.all) + " " + lines.size else levels[i] + " " + lines.count { it.event.level == i }
    },filters.indexOf(level)) { level = filters[it] }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        LiteTool({ paused = if (paused == null) entries.toList() else null }) {
            Text(tr(if (paused == null) R.string.pause else R.string.resume))
        }
        LiteTool({ oldest = !oldest }) { Text(tr(if (oldest) R.string.log_oldest else R.string.log_newest)) }
        LiteTool({
            export = visible.joinToString("\n") { it.text }
            exportName = "ClashLite-" + (if (source == 0) "app" else "core") + ".txt"
            runCatching { exportFile.launch(exportName) }
                .onFailure { export = null; say(context.getString(R.string.log_export_failed)) }
        },enabled = visible.isNotEmpty() && export == null) { Text(tr(R.string.log_export)) }
        LiteTool({
            export = diagnosticReport(context, state)
            exportName = "ClashLite-diagnostic.txt"
            runCatching { exportFile.launch(exportName) }
                .onFailure { export = null; say(context.getString(R.string.log_export_failed)) }
        }, enabled = export == null) { Text(tr(R.string.log_diagnostic_export)) }
        LiteTool({ clear = true },enabled = entries.isNotEmpty(),tone = Tone.Danger) { Text(tr(R.string.clear)) }
    }
    Caption(tr(R.string.log_privacy))
    Caption(tr(R.string.log_diagnostic_privacy))
    if (visible.isEmpty()) EmptyHint(tr(if (source == 1 && !state.running) R.string.connect_first else R.string.empty))
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        grouped.forEach { group ->
            val id = group.minOf { it.event.id }
            val open = expanded == id
            itemsIndexed(if (open) group else group.take(1),key = { _, line -> line.event.id }) { index,line ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val color = when (line.event.level) {
                            3 -> palette.error
                            2 -> palette.primary
                            1 -> palette.tertiary
                            else -> palette.onSurfaceVariant
                        }
                        Text(
                            line.text.substringBefore(" · "),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            letterSpacing = 0.1.sp,
                            color = color,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
                        )
                        Text(tr(line.event.label),fontSize = 14.sp)
                    }
                    if (index == 0 && group.size > 1) LiteTool({ expanded = if (open) null else id },tone = Tone.Plain) {
                        Text((if (open) "− " else "× ") + group.size)
                    }
                    LiteTool({
                        val ok = runCatching {
                            context.getSystemService(android.content.ClipboardManager::class.java)
                                .setPrimaryClip(android.content.ClipData.newPlainText("ClashLite",line.text))
                        }.isSuccess
                        say(context.getString(if (ok) R.string.copied else R.string.log_copy_failed))
                    },tone = Tone.Plain) { Text(tr(R.string.log_copy)) }
                }
                HorizontalDivider(color = palette.outlineVariant)
            }
        }
    }
    if (clear) LiteDialog(tr(R.string.log_clear_confirm),{ clear = false }) {
        DialogFooter(divided = true) {
            LiteTool({ clear = false }) { Text(tr(R.string.cancel)) }
            LiteAction({
                state.clearLogs(source == 1)
                if (paused != null) paused = emptyList()
                clear = false
                say(context.getString(R.string.log_cleared))
            },tone = Tone.Danger) { Text(tr(R.string.clear)) }
        }
    }
}

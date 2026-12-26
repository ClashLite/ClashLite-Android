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
            runCatching { exportFile.launch("ClashLite-" + (if (source == 0) "app" else "core") + ".txt") }
                .onFailure { export = null; say(context.getString(R.string.log_export_failed)) }
        },enabled = visible.isNotEmpty() && export == null) { Text(tr(R.string.log_export)) }
        LiteTool({ clear = true },enabled = entries.isNotEmpty(),tone = Tone.Danger) { Text(tr(R.string.clear)) }
    }
    Caption(tr(R.string.log_privacy))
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
                entries.clear()
                if (paused != null) paused = emptyList()
                clear = false
                say(context.getString(R.string.log_cleared))
            },tone = Tone.Danger) { Text(tr(R.string.clear)) }
        }
    }
}

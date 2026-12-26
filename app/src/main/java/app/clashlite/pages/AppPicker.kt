package app.clashlite.pages

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.clashlite.R
import app.clashlite.demo.routeKey
import app.clashlite.demo.Profile
import app.clashlite.demo.sourceDocument
import app.clashlite.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class AppRow(val label: String, val id: String, val observed: Boolean?)

@Composable
internal fun AppPicker(profile: Profile, initiallyOpen: Boolean = false,
                       knownApps: List<AppRow>? = null, source: List<String>? = null, choose: (String) -> Unit) {
    var expanded by remember { mutableStateOf(initiallyOpen) }
    if (!initiallyOpen) LiteTool({ expanded = !expanded }) { Text(stringResource(R.string.pick_app)) }
    if (!expanded) return
    val apps = knownApps ?: rememberAppRows().value
    val fromSource by produceState<Set<String>?>(null, profile.subscription?.sealedNodes, profile.overrides, profile.routes, source) {
        value = withContext(Dispatchers.IO) {
            runCatching { assignedPackages(profile, source ?: profile.subscription?.sourceDocument()?.rules.orEmpty()) }
                .getOrDefault(emptySet())
        }
    }
    var tab by remember { mutableIntStateOf(0) }
    Options(ruleFilters(),tab) { tab = it }
    if (tab >= 3) Caption(stringResource(R.string.rule_observation_note))
    var query by remember { mutableStateOf("") }
    Entry(query, R.string.search) { query = it }
    val matches = remember(apps, query, tab, fromSource, profile) {
        if (fromSource == null) null else apps?.filter {
            matchesRuleFilter(tab, it.id in fromSource.orEmpty(), it.observed) &&
                (it.id.contains(query.trim(),true) || it.label.contains(query.trim(),true))
        }
    }
    when {
        matches == null -> EmptyHint(stringResource(R.string.testing))
        matches.isEmpty() -> EmptyHint(stringResource(R.string.apps_empty))
        else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
            items(matches, key = { it.id }) { app ->
                Column(
                    Modifier.fillMaxWidth().clip(controlShape).optionHover().clickable {
                        choose(app.id)
                        expanded = false
                    }.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(app.label, maxLines = 1)
                    Caption(app.id)
                }
            }
        }
    }
}

@Composable
internal fun rememberAppRows(revision: Int = 0): State<List<AppRow>?> {
    val context = LocalContext.current
    // 只在规则页或选择器可见期间持有列表，不将安装清单写入偏好或日志。
    return produceState<List<AppRow>?>(null, context, revision) {
        value = null
        value = withContext(Dispatchers.IO) {
            // Android 限制可见进程，未观测到不能推断为已停止。
            val observed = runCatching {
                context.getSystemService(android.app.ActivityManager::class.java)
                    ?.runningAppProcesses?.flatMap { it.pkgList?.toList().orEmpty() }?.toSet()
            }.getOrNull()
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            runCatching {
                pm.queryIntentActivities(intent, 0).asSequence()
                    .distinctBy { it.activityInfo.packageName }
                    .mapNotNull {
                        val id = it.activityInfo.packageName
                        if (id == context.packageName || routeKey(id,true) != id) null
                        else AppRow(runCatching { it.loadLabel(pm).toString().take(80) }.getOrDefault(id), id, observed?.contains(id))
                    }.sortedWith(compareByDescending<AppRow> { it.observed == true }
                        .thenBy { it.label.lowercase() }).toList()
            }.getOrDefault(emptyList())
        }
    }
}

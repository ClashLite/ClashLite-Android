package app.clashlite.pages

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*

@Composable
fun Profiles(state: DemoState, bottom: Dp, say: (String) -> Unit) {
    var editing by remember { mutableStateOf<Profile?>(null) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var removing by remember { mutableStateOf<Profile?>(null) }
    val sources = listOf(R.string.remote, R.string.local_yaml, R.string.share_link, R.string.qr).map { tr(it) }
    var importing by remember { mutableStateOf(false) }
    var merge by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf<Profile?>(null) }
    val shareable = state.profile?.takeIf { it.subscription?.encryptedLink != null }
    var replacing by remember { mutableStateOf<Profile?>(null) }
    var localConfig by remember { mutableStateOf<Profile?>(null) }
    var history by remember { mutableStateOf<Profile?>(null) }
    var checking by remember { mutableStateOf<Profile?>(null) }
    var batch by remember { mutableStateOf<List<Int>?>(null) }
    var refreshing by remember { mutableStateOf<Int?>(null) }
    val saved = tr(R.string.saved)
    val removed = tr(R.string.removed)
    val updated = tr(R.string.updated)
    val failed = tr(R.string.refresh_failed)
    val conflict = tr(R.string.conflict)
    var permission by remember { mutableStateOf<Pair<String, kotlinx.coroutines.CompletableDeferred<Boolean>>?>(null) }
    permission?.let { (description, answer) ->
        LiteDialog(tr(R.string.permitted_sites), { answer.complete(false) }, tr(R.string.cancel), secure = true) {
            Caption(tr(R.string.new_origin))
            Text(description)
            DialogFooter(divided = true) {
                LiteTool({ answer.complete(false) }) { Text(tr(R.string.cancel)) }
                LiteAction({ answer.complete(true) }) { Text(tr(R.string.allow_site)) }
            }
        }
    }
    LaunchedEffect(batch) {
        refreshing = null
        batch?.let { ids ->
            val successes = ids.count { id ->
                refreshing = id
                state.updateSubscription(id, mayCommit = { batch === ids }, ask = { name, site ->
                    val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
                    permission = (name + "\n" + site) to answer
                    try { answer.await() } finally {
                        if (permission?.second === answer) permission = null
                    }
                })
            }
            if (batch !== ids) return@LaunchedEffect
            batch = null
            say(if (successes == ids.size) updated else "$failed · $successes/${ids.size}")
        }
    }
    val actions: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val ids = state.profiles.filter {
                it.source == 0 && it.subscription?.encryptedLink != null &&
                    (it.id != state.profile?.id || (!state.running && !state.busy))
            }.map { it.id }
            ActionGrid(listOf(
                ButtonAction(tr(R.string.profile_import_action), R.drawable.ic_plus_sign, tone = Tone.Primary) {
                    importing = true
                },
                ButtonAction(tr(if (batch == null) R.string.profile_update_action else R.string.cancel),
                    if (batch == null) R.drawable.ic_refresh else R.drawable.ic_cancel_01,
                    enabled = ids.isNotEmpty() || batch != null) {
                    batch = if (batch == null) ids else null
                },
                ButtonAction(tr(R.string.profile_merge_action), R.drawable.ic_layers, enabled = state.profiles.size >= 2) {
                    merge = true
                },
                ButtonAction(tr(R.string.profile_share_action), R.drawable.ic_qr_code, enabled = shareable != null) {
                    code = shareable
                }
            ))
            if (state.running || state.busy) Caption(tr(R.string.library_locked))
            state.deleted?.let { old ->
                LiteTool({
                    if (old.matchesName(state.profiles)) say(conflict)
                    else { state.undo(); say(saved) }
                }) { Text(tr(R.string.undo) + " · " + old.name) }
            }
        }
    }
    if (state.profiles.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(top = 6.dp, bottom = bottom)) {
            actions()
            EmptyHint(tr(R.string.no_profiles), Modifier.weight(1f))
        }
    } else BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = ((maxWidth + 12.dp) / (314.dp * scale + 12.dp)).toInt().coerceAtLeast(1)
        LazyVerticalGrid(GridCells.Fixed(columns),contentPadding = PaddingValues(top = 6.dp,bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "add", span = { GridItemSpan(maxLineSpan) }) { actions() }
            items(state.profiles, key = { it.id }) { p ->
                val current = state.profile?.id == p.id
                val updating = refreshing == p.id && batch != null
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Heading(p.name) }
                        LiteTool({ renaming = p.id }, tone = Tone.Plain) { Text(tr(R.string.rename_profile)) }
                        LiteTool({ batch = null; editing = p }, tone = Tone.Secondary) { Text(tr(R.string.manage)) }
                    }
                    Caption(sources[p.source] + "   ·   " + p.nodes.size + " " + tr(R.string.nodes))
                    Spacer(Modifier.height(12.dp))
                    QuotaSummary(p, compact = !current)
                    HorizontalDivider(Modifier.padding(vertical = 10.dp), color = palette.outlineVariant)
                    Caption(updateAge(p.updated))
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (p.source == 0 && p.subscription?.encryptedLink != null) LiteTool({
                                when {
                                    updating -> batch = null
                                    current && (state.busy || state.running) -> state.warn(R.string.stop_before_change)
                                    else -> batch = listOf(p.id)
                                }
                            }, enabled = updating || batch == null && (!current || !state.running && !state.busy), tone = Tone.Plain) {
                                if (updating) {
                                    CircularProgressIndicator(Modifier.size(16.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(tr(if (updating) R.string.cancel else R.string.update))
                            }
                            if (p.subscription?.encryptedLink != null) IconTool(R.drawable.ic_qr_code,
                                tr(R.string.share_qr), batch == null) { code = p }
                        }
                        val use = tr(R.string.use)
                        if (current) {
                            Surface(shape = CircleShape, color = palette.primaryContainer) {
                                Row(
                                    Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(Modifier.size(16.dp).background(palette.primary, CircleShape), contentAlignment = Alignment.Center) {
                                        Glyph(R.drawable.ic_tick_02, size = 11.dp, tint = palette.onPrimary)
                                    }
                                    Text(
                                        tr(R.string.active_profile),
                                        color = palette.onPrimaryContainer,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        } else {
                            LiteAction({ state.activate(p.id); if (state.profile?.id == p.id) say(use + " · " + p.name) },
                                enabled = batch == null && !state.running && !state.busy) { Text(use) }
                        }
                    }
                }
            }
        }
    }
    if (importing) ImportProfile(state, sources, { importing = false }) { importing = false; say(saved) }
    replacing?.let { old ->
        ImportProfile(state, sources, { replacing = null }, replacing = old) { replacing = null; say(saved) }
    }
    if (merge) MergeProfiles(state, { merge = false }) { merge = false; say(saved) }
    code?.let { ShareCode(it) { code = null } }
    localConfig?.let { profile -> LocalConfig(state, profile, { localConfig = null }, say) }
    history?.let { profile -> History(state, profile, { history = null }, say) }
    checking?.let { p ->
        LiteDialog(tr(R.string.check_profile), { checking = null }) {
            ProfileSummary(p)
            Caption(tr(if (p.consistent()) R.string.check_pass else R.string.check_fail))
            Caption(tr(R.string.profile_note))
        }
    }
    state.profiles.firstOrNull { it.id == renaming }?.let { live ->
        var name by remember(live.id) { mutableStateOf(live.name) }
        val candidate = live.copy(name = name.trim())
        val invalid = candidate.matchesName(state.profiles)
        LiteDialog(tr(R.string.rename_profile), { renaming = null }, tr(R.string.cancel), secure = true) {
            Entry(name, R.string.name, invalid) { name = it }
            if (invalid) Caption(tr(R.string.empty_name), palette.error)
            DialogFooter(divided = true) {
                LiteAction({
                    state.save(candidate, snapshot = true)
                    renaming = null
                    say(saved)
                }, enabled = !invalid && candidate.name != live.name) { Text(tr(R.string.save)) }
            }
        }
    }
    editing?.let { p ->
        var name by remember { mutableStateOf(p.name) }
        var keepGrants by remember(p.id) { mutableStateOf(true) }
        val source = p.source
        var interval by remember { mutableStateOf(p.interval.takeIf { it > 0 }?.toString().orEmpty()) }
        val badInterval = source == 0 && interval.isNotEmpty() && interval.toIntOrNull() !in 1..10080
        val badName = name.isBlank() || name.length > 40 || state.profiles.any { it.id != p.id && name.trim().equals(it.name, true) }
        LiteDialog(tr(R.string.manage), { editing = null }, tr(R.string.cancel), secure = true) {
            Caption(sources[source] + " · " + tr(R.string.profile_note))
            p.subscription?.encryptedLink?.let { SavedLink(it) }
            p.subscription?.grants?.let {
                SavedLink(it, R.string.permitted_sites)
                Toggle(tr(R.string.keep_sites), keepGrants) { enabled -> keepGrants = enabled }
            }
            if (source == 0) LiteTool({
                if (state.profile?.id == p.id && (state.busy || state.running)) state.warn(R.string.stop_before_change)
                else {
                    editing = null
                    replacing = p
                }
            }) { Text(tr(R.string.change_link)) }
            Entry(name, R.string.name, badName) { name = it }
            if (badName) Caption(tr(R.string.empty_name), palette.error)
            if (source == 0 && p.subscription?.encryptedLink != null) {
                Entry(interval, R.string.interval, badInterval) { interval = it.trim() }
                Caption(tr(R.string.interval_hint))
            }
            val pos = state.profiles.indexOfFirst { it.id == p.id }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                LiteTool({ editing = null; checking = p }) { Text(tr(R.string.check_profile)) }
                if (source == 1 && p.subscription?.sealedNodes?.startsWith("mix1:") == false) {
                    LiteTool({ editing = null; localConfig = p }) { Text(tr(R.string.edit_yaml)) }
                }
                LiteTool({ editing = null; history = p }) { Text(tr(R.string.history)) }
                LiteTool({
                    state.save(p.copy(id = state.nextId, name = state.copyName(), source = 1, interval = 0, subscription = p.subscription?.copy(encryptedLink = null, grants = null)))
                    editing = null
                    say(saved)
                }) { Text(tr(R.string.copy_as)) }
                LiteTool({ state.reorder(pos, pos - 1) }, enabled = pos > 0) { Text(tr(R.string.move_up)) }
                LiteTool({ state.reorder(pos, pos + 1) }, enabled = pos < state.profiles.lastIndex) { Text(tr(R.string.move_down)) }
            }
            DialogFooter(
                divided = true,
                leading = {
                    LiteTool({ editing = null; removing = p }, tone = Tone.Danger, icon = R.drawable.ic_delete_02) { Text(tr(R.string.remove)) }
                }
            ) {
                LiteAction({
                    val live = state.profiles.first { it.id == p.id }
                    state.save(live.copy(name = name.trim(),
                        subscription = if (keepGrants) live.subscription else live.subscription?.copy(grants = null),
                        interval = if (source == 0) interval.toIntOrNull() ?: 0 else 0), true)
                    editing = null
                    say(saved)
                }, enabled = !badName && !badInterval) { Text(tr(R.string.save)) }
            }
        }
    }
    removing?.let { p ->
        val blocked = (state.running || state.busy) && state.profile?.id == p.id
        LiteDialog(p.name, { removing = null }, tr(R.string.cancel)) {
            Caption(tr(when {
                blocked -> R.string.stop_first
                state.profiles.size == 1 -> R.string.library_remove_last
                p.id != state.profile?.id -> R.string.library_remove_inactive
                else -> R.string.remove_hint
            }))
            if (p.id == state.profile?.id) state.profiles.firstOrNull { it.id != p.id }?.let {
                Caption(tr(R.string.fallback) + " · " + it.name)
            }
            DialogFooter {
                LiteTool({ removing = null }) { Text(tr(R.string.cancel)) }
                if (!blocked) LiteTool({ state.remove(p); removing = null; say(removed) }, tone = Tone.Danger) {
                    Text(tr(R.string.remove))
                }
            }
        }
    }
}

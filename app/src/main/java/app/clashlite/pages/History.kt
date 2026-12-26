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
import app.clashlite.ui.*

fun DemoState.copyName(): String = generateSequence(nextId) { it + 1 }
    .map { "Copy $it" }.first { name -> profiles.none { it.name.equals(name, true) } }

@Composable
fun ProfileSummary(p: Profile) {
    Text(p.name, fontWeight = FontWeight.Bold)
    Caption(tr(R.string.nodes) + " · " + p.nodes.size + "    " + tr(R.string.group) + " · " + (1 + p.groups.size))
    Caption(tr(R.string.selected) + " · " + p.directory[p.exit].name)
    Caption(tr(R.string.rules) + " · " + p.routes.size + "    " +
        tr(listOf(R.string.original, R.string.mainland, R.string.overseas)[p.preset]))
    Caption(tr(R.string.custom_dns) + " · " + p.dns.ifBlank { tr(R.string.dns_default) })
    if (p.interval > 0) Caption(tr(R.string.interval) + " · " + p.interval)
    if (p.detected > 0) Caption(tr(R.string.import_count) + " · " + p.detected)
    if (p.updated > 0) Caption(tr(R.string.last_update) + " · " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(p.updated)))
}

@Composable
fun History(state: DemoState, p: Profile, close: () -> Unit, say: (String) -> Unit) {
    val versions = remember(p) { state.history(p.id) }
    var selected by remember { mutableStateOf<Profile?>(null) }
    val restored = tr(R.string.restore_done)
    val saved = tr(R.string.saved)
    LiteSheet(tr(R.string.history), close) {
        Caption(tr(R.string.history_note))
        if (versions.isEmpty()) EmptyHint(tr(R.string.empty))
        versions.forEachIndexed { i, old ->
            Heading("#${versions.size - i}  " + old.name, tr(R.string.inspect)) { selected = old }
        }
    }
    selected?.let { old ->
        LiteDialog(tr(R.string.inspect), { selected = null }, tr(R.string.cancel)) {
            ProfileSummary(old)
            Changes(p, old)
            val conflict = old.matchesName(state.profiles)
            Caption(tr(if (conflict) R.string.conflict else R.string.restore_hint))
            DialogFooter(divided = true) {
                LiteTool({
                    state.save(old.copy(id = state.nextId, name = state.copyName(), source = 1, interval = 0, subscription = old.subscription?.copy(encryptedLink = null, grants = null)))
                    close()
                    say(saved)
                }) { Text(tr(R.string.copy_as)) }
                LiteAction({
                    val grants = state.profiles.find { it.id == old.id }?.subscription
                        ?.takeIf { it.encryptedLink == old.subscription?.encryptedLink }?.grants
                    state.save(old.copy(subscription = old.subscription?.copy(grants = grants)), true)
                    close()
                    say(restored)
                },
                    enabled = !conflict && old.consistent() && old != p && !state.busy && !state.running) { Text(tr(R.string.restore)) }
            }
        }
    }
}

@Composable
fun MergeProfiles(state: DemoState, close: () -> Unit, saved: () -> Unit) {
    var name by remember { mutableStateOf("Merge " + state.nextId) }
    var ids by remember { mutableStateOf(emptySet<Int>()) }
    val invalid = Profile(state.nextId, name.trim()).matchesName(state.profiles)
    LiteDialog(tr(R.string.merge), close, tr(R.string.cancel)) {
        Entry(name, R.string.name, invalid) { name = it }
        Caption(tr(if (invalid) R.string.empty_name else R.string.choose_two))
        state.profiles.forEach { p ->
            Toggle(p.name, p.id in ids) { ids = if (it) ids + p.id else ids - p.id }
        }
        val inputs = state.profiles.filter { it.id in ids }
        if (inputs.size >= 2) {
            val combined = remember(inputs) {
                if (inputs.sumOf { it.nodes.size.toLong() } > 4096) null
                else merged(state.nextId, "", inputs).takeIf { it.subscription?.sealedNodes != null }
            }
            if (combined == null) Caption(tr(R.string.merge_unavailable), palette.error)
            else {
                Caption(tr(R.string.nodes) + " · " + combined.nodes.size)
                Caption(tr(R.string.merge_scope))
                DialogFooter(divided = true) {
                    LiteTool(close) { Text(tr(R.string.cancel)) }
                    LiteAction({
                        state.save(combined.copy(id = state.nextId, name = name.trim()))
                        saved()
                    }, enabled = !invalid) { Text(tr(R.string.merge)) }
                }
            }
        }
    }
}

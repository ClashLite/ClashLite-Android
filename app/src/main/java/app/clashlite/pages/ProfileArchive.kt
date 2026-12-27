package app.clashlite.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ARCHIVE_PREFIX = "ClashLite-Android/profiles/v1\n"
private const val MAX_ARCHIVE = 8 * 1024 * 1024

// 整个归档均为本机密文。恢复时不复用站点授权，不覆盖当前订阅。
private fun archive(items: List<Profile>, links: Boolean): String {
    require(items.isNotEmpty())
    val profiles = items.map { p ->
        val data = requireNotNull(p.subscription)
        if (links) p.copy(subscription = data.copy(grants = null))
        else p.copy(source = 1, interval = 0, subscription = data.copy(encryptedLink = null,grants = null))
    }
    val text = ARCHIVE_PREFIX + encodeProfiles(profiles)
    require(text.toByteArray().size <= MAX_ARCHIVE * 3 / 4 - 32)
    return LinkVault.seal(text)
}

private fun unpack(bytes: ByteArray): List<Profile> {
    val raw = LinkVault.open(bytes.decodeToString(throwOnInvalidSequence = true))
    require(raw.startsWith(ARCHIVE_PREFIX))
    return readProfiles(raw.removePrefix(ARCHIVE_PREFIX)).also { items ->
        require(items.isNotEmpty() && items.all { it.consistent() && !it.subscription?.sealedNodes.isNullOrEmpty() })
    }
}

@Composable
internal fun ProfileArchive(state: DemoState, say: (String) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var links by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<List<Profile>?>(null) }
    var fileSources by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val before = state.profiles
            val include = links
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val body = archive(before,include)
                        requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { it.write(body) }
                    }.isSuccess
                }
                busy = false
                say(context.getString(if (ok) R.string.saved else R.string.pref_archive_error))
            }
        }
    }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = if (result.resultCode == android.app.Activity.RESULT_OK)
            result.data?.data ?: result.data?.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri else null
        if (uri != null) {
            busy = true
            scope.launch {
                pending = withContext(Dispatchers.IO) {
                    runCatching { unpack(requireNotNull(context.contentResolver.openInputStream(uri)).use { it.bounded(MAX_ARCHIVE) }) }.getOrNull()
                }
                busy = false
                if (pending == null) say(context.getString(R.string.pref_archive_error))
            }
        }
    }
    LiteDialog(tr(R.string.pref_backup),close,secure = true) {
        Caption(tr(R.string.pref_backup_note))
        val items = pending
        when {
            busy -> Caption(tr(R.string.pref_processing))
            items != null -> {
                Text(tr(R.string.pref_restore_count,items.size))
                if (state.busy || state.running) Caption(tr(R.string.stop_before_change))
                DialogFooter(divided = true) {
                    LiteTool({ pending = null }) { Text(tr(R.string.cancel)) }
                    LiteAction({
                        if (state.restoreCopies(items)) {
                            say(context.getString(R.string.restore_done))
                            close()
                        } else say(context.getString(R.string.conflict))
                    },enabled = !state.running && !state.busy) { Text(tr(R.string.restore)) }
                }
            }
            else -> {
                Toggle(tr(R.string.pref_archive_links),links) { links = it }
                DialogFooter(divided = true) {
                    LiteTool({
                        fileSources = true
                    }) { Text(tr(R.string.restore)) }
                    LiteAction({
                        runCatching { save.launch("ClashLite-profiles.clb") }
                            .onFailure { say(context.getString(R.string.pref_archive_error)) }
                    },enabled = state.profiles.isNotEmpty()) { Text(tr(R.string.pref_export)) }
                }
            }
        }
    }
    if (fileSources) FileSourceDialog(
        context = context,
        mime = "*/*",
        close = { fileSources = false },
        launch = { intent -> runCatching { load.launch(intent) }
            .onFailure { say(context.getString(R.string.pref_archive_error)) } }
    )
}

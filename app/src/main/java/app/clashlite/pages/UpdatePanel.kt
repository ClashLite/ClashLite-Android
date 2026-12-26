package app.clashlite.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import app.clashlite.R
import app.clashlite.demo.*
import app.clashlite.ui.*
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun UpdatePanel(updates: AppUpdates, say: (String) -> Unit) {
    Panel {
        SectionTitle(R.drawable.ic_refresh, tr(R.string.about_section_updates))
        Toggle(tr(R.string.app_auto_check), updates.automatic, onChange = updates::enable)
        SettingDivider()
        SettingSelect(tr(R.string.app_channel), listOf(tr(R.string.app_stable), tr(R.string.app_beta)),
            if (updates.beta) 1 else 0, enabled = !updates.transferring, detail = tr(R.string.app_channel_hint)) {
            updates.channel(it == 1)
        }
        SettingDivider()
        SettingSelect(tr(R.string.app_mirror), downloadMirrors.map { if (it == "direct") tr(R.string.app_direct) else it },
            downloadMirrors.indexOf(updates.mirror), enabled = !updates.transferring,
            detail = tr(R.string.app_mirror_hint), choose = updates::selectMirror)
        val release = updates.release
        if (updates.status != 0) {
            SettingDivider()
            if (updates.status == R.string.testing) {
                SettingRow(tr(R.string.testing)) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
            } else if (release != null) {
                key(release) { SaveUpdate(updates, release, say) }
            } else Caption(tr(updates.status))
        }
    }
}

@Composable
private fun SaveUpdate(updates: AppUpdates, release: Release, say: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prepared by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            prepared?.delete()
            updates.transferring = false
        }
    }
    val save = rememberLauncherForActivityResult(CreateDocument("application/vnd.android.package-archive")) { uri ->
        val file = prepared
        if (file == null || uri == null) {
            file?.delete()
            prepared = null
            updates.transferring = false
            if (uri != null) say(context.getString(R.string.app_save_failed))
        } else job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                        file.inputStream().use { it.copyTo(output,65536) }
                    }
                }
                say(context.getString(R.string.app_saved))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                say(context.getString(R.string.app_save_failed))
            } finally {
                file.delete()
                prepared = null
                updates.transferring = false
            }
        }
    }
    SettingAction("ClashLite " + release.version,
        tr(if (updates.transferring) R.string.cancel else R.string.app_download),
        tr(if (updates.transferring) R.string.app_downloading else R.string.release_available)) {
        if (updates.transferring) {
            job?.cancel()
        } else {
            updates.transferring = true
            val mirror = updates.mirror
            job = scope.launch {
                var file: File? = null
                try {
                    val tmp = File.createTempFile("update-", ".part", context.cacheDir)
                    file = tmp
                    withContext(Dispatchers.IO) { release.downloadVerified(mirror,tmp) }
                    prepared = tmp
                    save.launch("ClashLite-${release.version}-arm64-v8a.apk")
                    file = null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    say(context.getString(if (e is DigestMismatch) R.string.app_mismatch else R.string.app_download_failed))
                } finally {
                    file?.delete()
                    if (prepared == null || file != null) updates.transferring = false
                }
            }
        }
    }
}

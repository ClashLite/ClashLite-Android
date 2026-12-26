package app.clashlite.pages

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import app.clashlite.vpn.bytesLabel
import androidx.compose.foundation.Image
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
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
internal fun UpdatePanel(updates: AppUpdates) {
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
        if (release != null) {
            SettingDivider()
            SettingAction("ClashLite " + release.version, tr(R.string.details), enabled = !updates.checking) { updates.showRelease = true }
        }
    }
}

@Composable
internal fun UpdateDialog(updates: AppUpdates, release: Release, say: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prepared by remember { mutableStateOf<File?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val received = remember { java.util.concurrent.atomic.AtomicLong() }
    val close = { job?.cancel(); updates.showRelease = false }
    DisposableEffect(Unit) {
        onDispose {
            job?.cancel()
            updates.transferring = false
        }
    }
    fun install(file: File) {
        runCatching {
            if (!context.packageManager.canRequestPackageInstalls()) {
                say(context.getString(R.string.app_allow_install))
                context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)))
            } else {
                val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
                context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }.onFailure { say(context.getString(R.string.app_install_error)) }
    }
    fun download() {
        if (updates.transferring) return
        updates.transferring = true
        received.set(0L)
        val mirror = updates.mirror
        job = scope.launch {
            try {
                prepared = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                    val target = File(dir, release.sha + ".apk")
                    val tmp = File.createTempFile("apk-", ".part", dir)
                    try {
                        release.downloadVerified(mirror, tmp, received::set)
                        ensureActive()
                        java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        dir.listFiles()?.filter { it != target && it.extension == "apk" }?.forEach { it.delete() }
                        target
                    } finally { tmp.delete() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say(context.getString(if (e is DigestMismatch) R.string.app_mismatch else R.string.app_download_failed))
            } finally { updates.transferring = false }
        }
    }
    UpdatePrompt(release.version, release.size, release.notes, prepared != null, updates.transferring, received::get,
        downloadMirrors.indexOf(updates.mirror), updates::selectMirror, false, close) {
        val apk = prepared
        if (apk == null) download() else install(apk)
    }
}

// 预览只复用显示层，下载地址、文件和安装权限仅由真实更新流程持有。
@Composable
internal fun UpdatePrompt(
    version: String, size: Long, notes: String, ready: Boolean, busy: Boolean, received: () -> Long,
    mirror: Int, selectMirror: (Int) -> Unit, demo: Boolean, close: () -> Unit, primary: () -> Unit
) {
    LiteDialog(tr(if (ready) R.string.app_install else R.string.release_available), close, tr(R.string.cancel)) {
        if (demo) Caption(tr(R.string.debug_preview), palette.primary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.cat), null, Modifier.size(46.dp))
            Column(Modifier.weight(1f)) {
                Text("ClashLite " + version, style = MaterialTheme.typography.titleMedium)
                Caption(tr(if ('-' in version) R.string.app_beta else R.string.app_stable) +
                    " · ARM64 · " + bytesLabel(size))
            }
        }
        if (notes.isNotBlank()) {
            SettingDivider()
            Heading(tr(R.string.app_notes))
            Text(notes.trim(), style = MaterialTheme.typography.bodyMedium)
        }
        when {
            ready -> {
                SettingDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Glyph(R.drawable.ic_shield, size = 18.dp, tint = palette.tertiary)
                    Caption(tr(R.string.app_verified), palette.tertiary)
                }
                Caption(tr(R.string.install_next))
            }
            busy -> DownloadProgress(size, received)
            else -> SettingSelect(tr(R.string.app_mirror),
                downloadMirrors.map { if (it == "direct") tr(R.string.app_direct) else it },
                mirror, choose = selectMirror)
        }
        DialogFooter(divided = true) {
            LiteTool(close) { Text(tr(if (busy) R.string.cancel else R.string.app_later)) }
            if (!busy) {
                LiteAction(primary) {
                    Text(tr(if (ready) R.string.app_install else R.string.app_download))
                }
            }
        }
    }
}

@Composable
private fun DownloadProgress(size: Long, received: () -> Long) {
    val read by rememberUpdatedState(received)
    val stats by produceState(DownloadSample(0, 0), size) {
        val meter = DownloadMeter(android.os.SystemClock.elapsedRealtime())
        while (true) {
            delay(500)
            value = meter.sample(read(), android.os.SystemClock.elapsedRealtime())
        }
    }
    val remaining = stats.remainingSeconds(size)
    val percentage = stats.bytes * 100 / size
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.app_downloading), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text("$percentage%", color = palette.primary, style = MaterialTheme.typography.titleSmall)
        }
        LinearProgressIndicator(progress = { stats.bytes.toFloat() / size }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption(bytesLabel(stats.bytes) + " / " + bytesLabel(size))
            Caption("↓ " + bytesLabel(stats.rate) + "/s", palette.primary)
        }
        Caption(when {
            stats.bytes == size -> tr(R.string.app_verifying)
            remaining == null -> tr(R.string.app_estimating)
            else -> tr(R.string.app_eta, remaining / 60, remaining % 60)
        })
    }
}

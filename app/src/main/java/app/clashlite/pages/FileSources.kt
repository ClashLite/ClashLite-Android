package app.clashlite.pages

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource as tr
import androidx.compose.ui.unit.dp
import app.clashlite.R
import app.clashlite.ui.Caption
import app.clashlite.ui.LiteDialog
import app.clashlite.ui.LiteTool

/**
 * 文件来源选择沿用 MatTrace 的方式。真正读取仍由系统 DocumentsUI 完成，
 * 应用只获得用户选中的 URI，不扫描整部手机。
 */
internal fun clashStoragePicker(id: String, mime: String): Intent =
    Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = mime
        putExtra(DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", id))
    }

private fun xiaomiPicker(context: Context, mime: String): Intent? {
    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = mime
        setPackage("com.android.fileexplorer")
    }
    val target = context.packageManager.queryIntentActivities(
        intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
    ).map { it.activityInfo }.firstOrNull {
        it.exported && it.name.endsWith(".PickMainNavigatorActivity")
    } ?: return null
    return intent.setClassName(target.packageName, target.name)
}

@Composable
internal fun FileSourceDialog(
    context: Context,
    mime: String,
    close: () -> Unit,
    launch: (Intent) -> Unit
) {
    val xiaomi = remember(context, mime) { xiaomiPicker(context, mime) }
    val removable = remember(context) {
        context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty().filter {
            it.isRemovable && !it.isPrimary && it.uuid != null &&
                it.state in listOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)
        }
    }
    fun open(intent: Intent) {
        close()
        launch(intent)
    }
    LiteDialog(tr(R.string.file_source_title), close, tr(R.string.cancel), secure = true) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            xiaomi?.let { intent ->
                LiteTool({ open(intent) }) { Text(tr(R.string.file_source_xiaomi)) }
            }
            LiteTool({ open(clashStoragePicker("primary:", mime)) }) {
                Text(tr(R.string.file_source_phone))
            }
            LiteTool({ open(clashStoragePicker("primary:Download", mime)) }) {
                Text(tr(R.string.file_source_download))
            }
            removable.forEach { volume ->
                val id = volume.uuid + ":"
                LiteTool({ open(clashStoragePicker(id, mime)) }) {
                    Text(volume.getDescription(context))
                }
            }
        }
        Caption(tr(R.string.file_source_note))
    }
}

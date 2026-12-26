package app.clashlite.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import app.clashlite.R
import app.clashlite.demo.revealLink
import app.clashlite.ui.Caption
import app.clashlite.ui.IconTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 关闭弹窗、窗口失焦或重建时丢弃明文，不把链接写进可恢复状态或无障碍描述。
@Composable
internal fun SavedLink(ciphertext: String, label: Int = R.string.source_text) {
    val focused = LocalWindowInfo.current.isWindowFocused
    var visible by remember(ciphertext, focused) { mutableStateOf(false) }
    var link by remember(ciphertext, visible, focused) { mutableStateOf<String?>(null) }
    LaunchedEffect(ciphertext, visible, focused) {
        if (visible && focused) link = withContext(Dispatchers.IO) { revealLink(ciphertext) }.orEmpty()
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Caption(stringResource(label))
            val text = link
            when {
                !visible || !focused || text == null -> Text("••••••••••••")
                text.isEmpty() -> Caption(stringResource(R.string.link_unavailable))
                else -> SelectionContainer { Text(text) }
            }
        }
        IconTool(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye,
            stringResource(if (visible) R.string.hide_link else R.string.show_link)) { visible = !visible }
    }
}

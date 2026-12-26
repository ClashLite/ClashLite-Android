package app.clashlite.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

// 同一条提示只计时一次。弹窗关闭后，剩余时间由重新获得焦点的窗口接续显示。
internal val LocalNotice = staticCompositionLocalOf<State<Pair<Long, String>?>> { mutableStateOf(null) }

@Composable
internal fun NoticeTimeout(notices: MutableState<Pair<Long, String>?>) {
    val current = notices.value ?: return
    LaunchedEffect(current) {
        delay(if (current.second.length > 32) 3500L else 2300L)
        if (notices.value == current) notices.value = null
    }
}

private class BottomNotice(val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
        layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset(
        (windowSize.width - popupContentSize.width) / 2,
        (windowSize.height - margin - popupContentSize.height).coerceAtLeast(0)
    )
}

@Composable
internal fun NoticeOverlay(modal: Boolean = false) {
    val notice = LocalNotice.current.value ?: return
    if (!LocalWindowInfo.current.isWindowFocused) return
    // 用坐标留出底栏空间，避免透明的 Popup 内边距挡住导航点击。
    val density = LocalDensity.current
    val margin = with(density) { (if (modal) 20.dp else 86.dp).roundToPx() }
    Popup(popupPositionProvider = remember(margin) { BottomNotice(margin) },
        properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        key(notice.first) {
            Capsule(notice.second, Modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp))
        }
    }
}

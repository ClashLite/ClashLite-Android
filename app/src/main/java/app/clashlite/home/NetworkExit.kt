package app.clashlite.home

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.clashlite.vpn.ExitInfo
import app.clashlite.vpn.queryNetworkExit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class NetworkExit {
    var info by mutableStateOf<ExitInfo?>(null)
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var manual = false
    fun request() {
        manual = true
        failed = false
        info = null
        loading = true
    }
}

@Composable
internal fun rememberNetworkExit(enabled: Boolean, onFailure: () -> Unit): NetworkExit {
    val report by rememberUpdatedState(onFailure)
    val manager = LocalContext.current.getSystemService(ConnectivityManager::class.java)
    var network by remember(enabled) { mutableStateOf(if (enabled) manager?.activeNetwork else null) }
    DisposableEffect(enabled, manager) {
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(value: Network) { network = value }
            override fun onLost(value: Network) { if (network == value) network = null }
        }
        if (enabled) manager?.registerDefaultNetworkCallback(listener)
        onDispose { if (enabled) manager?.unregisterNetworkCallback(listener) }
    }
    // 网络切换或 VPN 状态变化后丢弃旧结果，地址不会写入持久状态。
    val state = remember(enabled, network) { NetworkExit() }
    LaunchedEffect(state, state.loading) {
        if (!enabled || !state.loading) return@LaunchedEffect
        try {
            val before = requireNotNull(network)
            val result = withContext(Dispatchers.IO) { queryNetworkExit() }
            if (manager?.activeNetwork == before) state.info = result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.failed = true
            if (state.manual) report()
        } finally {
            state.manual = false
            state.loading = false
        }
    }
    return state
}

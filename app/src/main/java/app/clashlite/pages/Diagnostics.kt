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
import app.clashlite.vpn.*
import app.clashlite.ui.*

@Composable
fun Probes(state: DemoState) {
    var tab by remember { mutableIntStateOf(0) }
    DisposableEffect(tab) {
        state.showRates = tab == 1
        state.showConnections = tab == 2
        onDispose { state.showRates = false; state.showConnections = false; state.connections = emptyList() }
    }
    val context = LocalContext.current
    var privacy by remember(state.start) { mutableStateOf<Pair<Boolean, Boolean>?>(null) }
    val busy = state.checking == SITES
    Caption(tr(R.string.demo_diagnostics))
    Options(listOf(R.string.sites_test,R.string.speed_test,R.string.diagnose,R.string.privacy_test).map { tr(it) }, tab) {
        tab = it
    }
    val pending = tr(R.string.not_tested)
    val timeout = tr(R.string.timeout)
    val last = state.flows.lastOrNull()
    val data = when (tab) {
        0 -> listOf("GitHub","YouTube","Bilibili").mapIndexed { index, site ->
            site to (state.siteDelays?.getOrNull(index)?.let { if (it > 0) "$it ms" else timeout } ?: pending)
        }
        1 -> listOf(tr(R.string.down) to (last?.let { bytesLabel(it.down) + "/s" } ?: pending),
            tr(R.string.up) to (last?.let { bytesLabel(it.up) + "/s" } ?: pending),
            tr(R.string.latency) to (state.profile?.delay(state.round)?.let { when { it < 0 -> pending; it == 0 -> timeout; else -> "$it ms" } } ?: pending))
        2 -> listOf(tr(R.string.vpn) to tr(if (state.running) R.string.connected else R.string.off),
            tr(R.string.connections) to state.connectionCount.takeIf { state.showConnections }?.toString().orEmpty().ifEmpty { "—" })
        else -> listOf(
            "DNS" to tr(if (privacy?.first == true) R.string.vpn_dns else R.string.unverified),
            "IPv6" to tr(when (privacy?.second) {
                true -> R.string.v6_route
                false -> R.string.v6_no_route
                null -> R.string.unverified
            }),
            "WebRTC" to tr(R.string.unverified)
        )
    }
    if (tab == 0) LiteAction({ state.measure(if (busy) CANCEL_CHECK else SITES,-1) }) {
        Text(tr(if (busy) R.string.cancel else R.string.run_all))
    }
    if (tab == 1) PingButton(state)
    if (tab == 2) DnsTools(state)
    if (tab == 3) {
        Caption(tr(R.string.privacy_local))
        LiteAction({
            privacy = runCatching { context.vpnRoutes() }.getOrNull()
            if (privacy == null) state.warn(if (state.running) R.string.unverified else R.string.connect_first)
        }, enabled = state.running) { Text(tr(R.string.privacy_read)) }
    }
    if (busy && tab == 0) LinearProgressIndicator(
        Modifier.fillMaxWidth().clip(CircleShape),
        color = palette.primary, trackColor = palette.primaryContainer
    )
    data.forEachIndexed { idx, (label, result) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label)
            Text(
                result,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                letterSpacing = 0.1.sp,
                color = palette.onSurfaceVariant,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            )
        }
        if (idx < data.lastIndex) HorizontalDivider(color = palette.outlineVariant.copy(.65f))
    }
}

// ClashLite 自身不经过 TUN，不能使用默认网络代替本应用的 VPN。
@Suppress("DEPRECATION")
private fun android.content.Context.vpnRoutes(): Pair<Boolean, Boolean>? {
    val manager = getSystemService(android.net.ConnectivityManager::class.java)
    for (network in manager.allNetworks) {
        if (manager.getNetworkCapabilities(network)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) != true) continue
        val props = manager.getLinkProperties(network) ?: continue
        if (props.linkAddresses.none { it.address.hostAddress == "172.19.0.1" }) continue
        val dns = props.dnsServers.any { it.hostAddress == "172.19.0.2" }
        val v6 = props.routes.any { it.isDefaultRoute && it.destination.address is java.net.Inet6Address }
        return dns to v6
    }
    return null
}

@Composable
internal fun DnsTools(state: DemoState) {
    var name by remember { mutableStateOf("") }
    var family by remember { mutableIntStateOf(0) }
    val pending = state.checking == DNS_LOOKUP
    val valid = routeKey(name, false) != null
    DisposableEffect(state) {
        onDispose {
            if (state.checking == DNS_LOOKUP) state.measure(CANCEL_CHECK, -1)
            state.dnsResults = null
        }
    }
    Heading(tr(R.string.dns_query))
    LiteField(name, tr(R.string.domain), error = name.isNotEmpty() && !valid) {
        if (!pending) {
            name = it.take(255)
            state.dnsResults = null
        }
    }
    Options(listOf("A", "AAAA"), family) {
        if (!pending) {
            family = it
            state.dnsResults = null
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        LiteTool({
            if (pending) state.measure(CANCEL_CHECK, -1) else state.resolve(name, family == 1)
        }, enabled = state.running && (pending || valid)) {
            Text(tr(if (pending) R.string.cancel else R.string.dns_query))
        }
        LiteTool({ state.measure(DNS_CLEAR, -1) }, enabled = state.running && !pending) {
            Text(tr(R.string.dns_clear))
        }
    }
    if (pending) LinearProgressIndicator(
        Modifier.fillMaxWidth().clip(CircleShape),
        color = palette.primary, trackColor = palette.primaryContainer
    )
    state.dnsResults?.let { values ->
        if (values.isEmpty()) Caption(tr(R.string.no_results))
        else values.forEach { Text(it) }
    }
}

package app.clashlite.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import app.clashlite.demo.LinkVault
import java.net.Inet4Address
import java.security.SecureRandom
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

internal const val LAN_PORT = 7890

// 只接受当前 Wi-Fi 的私网地址。手动开启一次，凭据只随本次连接密文交接。
internal data class LanNetwork(val address: String, val handle: Long)

internal fun Context.wifiNetwork(): LanNetwork? {
    val cm = getSystemService(ConnectivityManager::class.java)
    val network = cm.activeNetwork ?: return null
    val caps = cm.getNetworkCapabilities(network) ?: return null
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return null
    return cm.getLinkProperties(network)?.linkAddresses?.firstOrNull {
        it.address is Inet4Address && it.address.isSiteLocalAddress && it.prefixLength in 8..30
    }?.address?.hostAddress?.let { LanNetwork(it, network.networkHandle) }
}

internal fun newLanSecret(): String {
    val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
    return LinkVault.seal(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
}

internal fun Context.configureLan(config: JSONObject, sealed: String, port: Int): LanNetwork {
    val parts = LinkVault.open(sealed).split('|')
    val network = requireNotNull(wifiNetwork())
    require(parts.size == 3 && parts[0] == network.address && parts[2].toLong() == network.handle && parts[1].matches(Regex("[A-Za-z0-9_-]{24}")))
    config.put("allow-lan", true).put("bind-address", parts.first()).put("mixed-port", port)
        .put("authentication", JSONArray().put("clashlite:" + parts[1]))
        .put("lan-allowed-ips", JSONArray(listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")))
    return network
}

// Wi-Fi 的网络标识也必须相同，防止重连到使用相同私网地址的另一网络。
internal fun Context.watchLan(expected: LanNetwork, lost: () -> Unit): () -> Unit {
    val manager = getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: android.net.Network) {
            if (network.networkHandle == expected.handle) lost()
        }
        override fun onAvailable(network: android.net.Network) {
            if (network.networkHandle != expected.handle) lost()
        }
        override fun onLinkPropertiesChanged(network: android.net.Network, props: android.net.LinkProperties) {
            if (network.networkHandle == expected.handle &&
                props.linkAddresses.none { it.address.hostAddress == expected.address }) lost()
        }
    }
    manager.registerDefaultNetworkCallback(callback)
    return { runCatching { manager.unregisterNetworkCallback(callback) }; Unit }
}

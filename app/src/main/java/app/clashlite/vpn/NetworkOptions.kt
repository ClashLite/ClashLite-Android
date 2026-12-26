package app.clashlite.vpn

import android.content.SharedPreferences
import android.os.Bundle

internal val probeNames = listOf("Google","Cloudflare","Apple","Microsoft")
internal val probeUrls = listOf("https://www.gstatic.com/generate_204","https://cp.cloudflare.com/generate_204",
    "https://captive.apple.com/hotspot-detect.html","https://www.msftconnecttest.com/connecttest.txt")
internal val probeTimeouts = listOf(2000,3500,5000,8000)

internal data class NetworkOptions(val port: Int = LAN_PORT, val ipv6: Boolean = false,
    val sniff: Int = 0, val target: Int = 0, val timeout: Int = 3500) {
    init {
        require(port in 1024..65535 && sniff in 0..2 && target in probeUrls.indices && timeout in probeTimeouts)
    }
    fun write(data: Bundle) {
        data.putInt("lanPort",port)
        data.putBoolean("ipv6",ipv6)
        data.putInt("sniff",sniff)
        data.putInt("target",target)
        data.putInt("timeout",timeout)
    }
    fun save(prefs: SharedPreferences) {
        prefs.edit().putInt("lanPort",port).putBoolean("ipv6",ipv6).putInt("sniff",sniff)
            .putInt("target",target).putInt("timeout",timeout).apply()
    }
    companion object {
        fun read(prefs: SharedPreferences) = NetworkOptions(prefs.getInt("lanPort",LAN_PORT),
            prefs.getBoolean("ipv6",false),prefs.getInt("sniff",0),prefs.getInt("target",0),prefs.getInt("timeout",3500))
        fun read(data: Bundle) = NetworkOptions(data.getInt("lanPort",LAN_PORT),
            data.getBoolean("ipv6"),data.getInt("sniff"),data.getInt("target"),data.getInt("timeout",3500))
    }
}

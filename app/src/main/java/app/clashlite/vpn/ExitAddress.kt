package app.clashlite.vpn

import app.clashlite.demo.bounded
import app.clashlite.demo.literalAddress
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal const val EXIT_URL = "https://api.ipquery.io/?format=json"

internal fun parseExit(body: String): ExitInfo {
    val response = JSONObject(body)
    val ip = response.getString("ip")
    require(ip.length in 2..45 && literalAddress(ip) != null)
    val location = response.optJSONObject("location")
    val risk = response.optJSONObject("risk")
    val kind = when {
        risk?.optBoolean("is_mobile") == true -> 1
        risk?.optBoolean("is_datacenter") == true -> 2
        else -> 0
    }
    return ExitInfo(ip, location?.optString("country_code")?.takeIf { it.length == 2 }.orEmpty(),
        location?.optString("city")?.take(80)?.filterNot { it.isISOControl() }.orEmpty(),
        risk?.optInt("risk_score",-1)?.takeIf { it in 0..100 } ?: -1, kind)
}

// 仅在用户点按时使用系统默认网络。不可作为代理查询失败的回退路径。
internal fun queryNetworkExit(): ExitInfo {
    val connection = URL(EXIT_URL).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 7000
        connection.useCaches = false
        connection.instanceFollowRedirects = false
        require(connection.responseCode == 200)
        return parseExit(connection.inputStream.use { it.bounded(64 * 1024) }.decodeToString())
    } finally {
        connection.disconnect()
    }
}

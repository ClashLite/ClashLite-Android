package app.clashlite.demo

import app.clashlite.vpn.geoKinds
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

// 列表只显示名称和数量。用户提供的 URL 和规则内容分别密封，交给内核时剔除 URL。
data class RuleBundle(val name: String, val behavior: String, val format: String,
                      val link: String, val payload: String, val count: Int, val updated: Long) {
    internal fun expand(target: String, geo: Boolean): List<String> {
        val entries = LinkVault.open(payload).lines()
        require(entries.size == count && count in 1..8192)
        return entries.map { line ->
            val rule = providerRule(behavior, line, target, false)
            if (!geo && geoKinds.any { rule.startsWith("$it,") || rule.contains("($it,") })
                throw app.clashlite.vpn.MissingGeo()
            rule
        }
    }
}

internal fun List<RuleBundle>.encodeSets(runtime: Boolean = false) = JSONArray().apply {
    for (item in this@encodeSets) put(JSONObject().apply {
        put("name",item.name)
        put("behavior",item.behavior)
        put("format",item.format)
        if (!runtime) put("link",item.link)
        put("payload",item.payload)
        put("count",item.count)
        put("updated",item.updated)
    })
}

internal fun JSONArray.readSets() = List(length()) { index ->
    val row = getJSONObject(index)
    RuleBundle(row.getString("name"), row.getString("behavior"), row.getString("format"),
        row.optString("link"), row.getString("payload"), row.getInt("count"), row.getLong("updated"))
}

internal val setBehaviors = listOf("domain", "ipcidr", "classical")
internal val setFormats = listOf("yaml", "text", "mrs")
internal fun setNameValid(value: String) = value.length in 1..48 &&
    value.all { it.isLetterOrDigit() || it in "-_." }

internal fun parseSet(body: String, format: String, behavior: String): List<String> {
    require(format in listOf("yaml","text") && behavior in setBehaviors && body.length <= YAML_LIMIT)
    val text = body.removePrefix("\uFEFF")
    val lines = if (format == "text") text.lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }.take(8193).toList()
    else {
        val root = yamlRoot(text)
        require(root.keys == setOf("payload"))
        (root["payload"] as List<*>).map { (it as String).trim() }
    }
    require(lines.size in 1..8192 && lines.sumOf { it.length + 1 } <= YAML_LIMIT)
    for (line in lines) {
        require(line.length in 1..8192 && line.none { it.isISOControl() })
        providerRule(behavior, line, "DIRECT", false)
    }
    return lines
}

internal fun fetchSet(name: String, link: String, format: String, behavior: String): RuleBundle {
    require(setNameValid(name) && link.length in 1..8192)
    val uri = URI(link)
    require(uri.scheme.equals("https",true) && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
        uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535))
    val bytes = fetchDocument(uri.toURL().openConnection() as HttpsURLConnection, YAML_LIMIT).first
    if (format == "mrs") {
        require(behavior in listOf("domain","ipcidr"))
        require(bytes.size >= 8 && bytes[0] == 0x28.toByte() && bytes[1] == 0xb5.toByte() &&
            bytes[2] == 0x2f.toByte() && bytes[3] == 0xfd.toByte())
        val encoded = java.util.Base64.getEncoder().encodeToString(bytes)
        return RuleBundle(name,behavior,format,LinkVault.seal(link),LinkVault.seal(encoded),0,System.currentTimeMillis())
    }
    val lines = parseSet(bytes.decodeToString(throwOnInvalidSequence = true),format,behavior)
    return RuleBundle(name,behavior,format,LinkVault.seal(link),LinkVault.seal(lines.joinToString("\n")),
        lines.size,System.currentTimeMillis())
}

internal fun Profile.withSet(item: RuleBundle, target: Int): Profile {
    val next = if (ruleSets.any { it.name == item.name }) ruleSets.map { if (it.name == item.name) item else it }
        else ruleSets + item
    require(next.size <= 8 && next.sumOf { it.count } <= 16384 && next.sumOf { it.payload.length } <= 640 * 1024)
    val updated = routes + ("set:" + item.name to target)
    require(updated.size <= 256 && target in targets())
    return copy(ruleSets = next, routes = updated)
}

internal fun Profile.removeSet(name: String): Profile {
    val key = "set:$name"
    return copy(ruleSets = ruleSets.filterNot { it.name == name },routes = routes - key,routeOrder = routeOrder - key)
}

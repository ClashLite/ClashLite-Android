package app.clashlite.demo

import java.net.URI

fun validServers(raw: String): Boolean {
    if (raw.isBlank()) return true
    val list = raw.split(',').map { it.trim() }
    return list.size <= 8 && list.all { address ->
        if (address == "system") return@all true
        if (address.isBlank() || address.length > 255) return@all false
        val bare = "://" !in address
        val uri = runCatching { URI(if (bare) "udp://$address" else address) }.getOrNull() ?: return@all false
        val host = uri.host ?: return@all false
        val literal = validDns(host) || host.startsWith("[") && host.endsWith("]") && ':' in host
        val validHost = literal || (!bare && routeKey(host, false) != null)
        validHost && uri.scheme in listOf("udp", "tcp", "tls", "quic", "https") &&
            (uri.port == -1 || uri.port in 1..65535) && uri.userInfo == null &&
            uri.fragment == null && uri.query == null && !uri.authority.endsWith(':') &&
            (uri.path.isEmpty() || uri.scheme == "https")
    }
}

val ruleTypes = mapOf("app" to "PROCESS-NAME", "site" to "DOMAIN-SUFFIX", "host" to "DOMAIN",
    "word" to "DOMAIN-KEYWORD", "wild" to "DOMAIN-WILDCARD", "v4" to "IP-CIDR",
    "v6" to "IP-CIDR6", "port" to "DST-PORT", "network" to "NETWORK", "geosite" to "GEOSITE", "geoip" to "GEOIP", "set" to "RULE-SET")

internal val githubSites = listOf("github.com","githubusercontent.com","githubassets.com","ghcr.io")

// URL 仅提取主机名，路径、查询参数和凭据不能写入规则。
internal fun websiteHost(input: String): String? {
    val raw = input.trim()
    if ("://" !in raw && ':' !in raw) return routeKey(raw,false)
    val uri = runCatching { URI(if ("://" in raw) raw else "https://$raw") }.getOrNull() ?: return null
    if (uri.scheme.lowercase() !in setOf("http","https") || uri.rawUserInfo != null ||
        uri.port !in -1..65535 || uri.port == 0 || uri.rawAuthority?.endsWith(':') == true) return null
    val authority = uri.rawAuthority ?: return null
    if ('@' in authority) return null
    val host = uri.host ?: run {
        // URI 对国际化域名可能不返回 host，也不会检查其端口。
        if (':' in authority) {
            val port = authority.substringAfter(':')
            if (!port.all { it in '0'..'9' } || (port.toIntOrNull() ?: 0) !in 1..65535) return null
        }
        authority.substringBefore(':')
    }
    return routeKey(host,false)
}

internal fun normalizeRoute(type: String?, input: String): String? {
    val raw = input.trim()
    val value = when (type) {
        "app" -> return routeKey(raw, true)
        "site", "host" -> return if (type == "site" && raw == "GitHub") raw else websiteHost(raw)
        "geoip", "geosite" -> raw
        "word" -> raw.lowercase().takeIf { it.length in 1..128 } ?: return null
        "wild" -> raw.lowercase()
        "network" -> raw.uppercase()
        "v4", "v6", "port" -> raw
        else -> return null
    }
    return try {
        app.clashlite.vpn.checkedRule(ruleTypes.getValue(requireNotNull(type)), value, "DIRECT")
        value
    } catch (_: app.clashlite.vpn.UnsupportedPolicy) { null }
}

internal fun Profile.withRoute(previous: String, key: String, target: Int): Profile {
    require(key == previous || key !in routes)
    val result = linkedMapOf<String, Int>()
    for ((name, id) in routes) {
        if (name == previous) result[key] = target else result[name] = id
    }
    if (previous !in routes) result[key] = target
    return copy(routes = result, routeOrder = routeOrder.map { if (it == previous) key else it })
}
// -1..-4096 属于固定节点，订阅手选组使用独立区间，刷新时按组名迁移。
internal const val SELECTOR_BASE = -4097
internal fun selectorId(index: Int) = SELECTOR_BASE - index

fun Profile.targets() = buildMap {
    put(0, "DIRECT")
    put(1, "PROXY")
    put(2, "REJECT")
    groups.forEach { put(it.id, it.name) }
    // 用保留前缀区分同名组和节点。逗号和百分号转义后可往返批量文本。
    val used = values.toMutableSet()
    for (index in nodes) {
        var label = "NODE:" + directory[index].name.replace("%", "%25").replace(",", "%2C")
            .replace("\n", "%0A").replace("\r", "%0D").replace(" ", "%20")
        while (!used.add(label)) label = "NODE:$label"
        put(index.inv(), label)
    }
    subscription?.selectors.orEmpty().forEachIndexed { index, selector ->
        var label = "GROUP:" + selector.name.replace("%", "%25").replace(",", "%2C").replace(" ", "%20")
        while (!used.add(label)) label = "GROUP:$label"
        put(selectorId(index), label)
    }
}

fun Profile.exportText(): String {
    val names = targets()
    return (if (routeOrder.isEmpty()) routes.keys.toList() else orderedRoutes(routes, routeOrder)).joinToString("\n") { key ->
        val target = routes.getValue(key)
        listOf(ruleTypes.getValue(key.substringBefore(':')), key.substringAfter(':'), names.getValue(target)).joinToString(",")
    }
}

data class Batch(val rules: Map<String, Int>, val error: Int? = null)

// 遇到错误直接返回空候选，避免前半段规则被意外保存。
fun Profile.parseBatch(text: String): Batch {
    val staged = linkedMapOf<String, Int>()
    val names = targets().entries.associate { it.value to it.key }
    for ((index, line) in text.lineSequence().withIndex()) {
        if (line.isBlank() || line.trimStart().startsWith('#')) continue
        val parts = line.split(',').map { it.trim() }
        val type = ruleTypes.entries.find { it.value == parts.first().uppercase() }?.key
        val value = parts.getOrNull(1).orEmpty()
        val normalized = if (type == "set") value.takeIf { name -> ruleSets.any { it.name == name } } else normalizeRoute(type, value)
        val key = "$type:$normalized"
        val target = parts.getOrNull(2)?.let { names[it] }
        val validSize = parts.size == 3 || parts.size == 4 && parts[3].equals("no-resolve",true) &&
            type in listOf("v4","v6","geoip")
        if (!validSize || type == null || normalized == null || target == null ||
            key in routes || key in staged || staged.size + routes.size >= 256) return Batch(emptyMap(), index + 1)
        staged[key] = target
    }
    return Batch(staged)
}

fun Profile.localHit(host: String, app: Boolean): Pair<String, Int>? {
    if (app) return routes["app:$host"]?.let { host to it }
    routes["host:$host"]?.let { return host to it }
    val suffix = routes.filterKeys { it.startsWith("site:") }
        .mapKeys { it.key.substringAfter(':') }.filterKeys { host == it || host.endsWith(".$it") }
        .maxByOrNull { it.key.length }
    if (suffix != null) return suffix.toPair()
    if (githubSites.any { host == it || host.endsWith(".$it") })
        routes["site:GitHub"]?.let { return "GitHub" to it }
    routes.entries.firstOrNull { it.key.startsWith("word:") && it.key.substringAfter(':') in host }
        ?.let { return it.key.substringAfter(':') to it.value }
    return routes.entries.firstOrNull { it.key.startsWith("wild:") && wildcard(it.key.substringAfter(':'), host) }
        ?.let { it.key.substringAfter(':') to it.value }
}

internal fun wildcard(pattern: String, host: String): Boolean {
    var p = 0
    var h = 0
    var star = -1
    var resume = 0
    while (h < host.length) {
        when (pattern.getOrNull(p)) {
            '*' -> { star = p++; resume = h }
            '?', host[h] -> { p++; h++ }
            else -> {
                if (star == -1) return false
                p = star + 1
                h = ++resume
            }
        }
    }
    return pattern.drop(p).all { it == '*' }
}

// 输入必须先经过数字字面量校验，离线匹配不通过系统 DNS 解析主机名。
internal fun literalAddress(raw: String): ByteArray? {
    val text = raw.trim()
    if (text.isEmpty() || (!validDns(text) && !(':' in text && text.matches(Regex("[0-9A-Fa-f:.]{2,45}")))))
        return null
    return runCatching { java.net.InetAddress.getByName(text).address }.getOrNull()
}

internal fun inSubnet(address: ByteArray, prefix: String): Boolean {
    val subnet = literalAddress(prefix.substringBefore('/')) ?: return false
    val bits = prefix.substringAfter('/', "").toIntOrNull() ?: return false
    if (subnet.size != address.size || bits !in 0..address.size * 8) return false
    for (i in 0 until (bits + 7) / 8) {
        val mask = 255 shl (8 - minOf(8, bits - i * 8))
        if (((address[i].toInt() xor subnet[i].toInt()) and mask) != 0) return false
    }
    return true
}

internal fun Profile.endpointHit(address: ByteArray?, port: Int?, network: String?): Pair<String, Int>? {
    if (address != null) {
        val kind = if (address.size == 4) "v4:" else "v6:"
        routes.entries.firstOrNull { it.key.startsWith(kind) && inSubnet(address, it.key.substringAfter(':')) }
            ?.let { return it.key.substringAfter(':') to it.value }
    }
    if (port != null) {
        for ((key, destination) in routes) {
            if (!key.startsWith("port:")) continue
            val ranges = key.substringAfter(':')
            if (ranges.split('/').any { part ->
                val from = part.substringBefore('-').toIntOrNull() ?: return@any false
                val to = part.substringAfter('-').toIntOrNull() ?: return@any false
                port in from..to
            }) return ranges to destination
        }
    }
    return network?.let { proto -> routes["network:$proto"]?.let { proto to it } }
}

// 未手动排序的旧配置沿用原先的匹配优先级，新加的规则排在手动列表后。
internal fun orderedRoutes(routes: Map<String, Int>, order: List<String>): List<String> {
    val explicit = order.filterTo(linkedSetOf()) { it in routes }
    val kinds = listOf("app", "host", "site", "word", "wild", "v4", "v6", "port", "network", "geosite", "geoip", "set")
    return explicit.toList() + routes.keys.filterNot { it in explicit }.sortedWith(
        compareBy<String> { kinds.indexOf(it.substringBefore(':')) }
            .thenByDescending { if (it.startsWith("site:")) it.length else 0 })
}

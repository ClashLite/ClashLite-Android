package app.clashlite.vpn

import app.clashlite.demo.*
import org.json.JSONArray
import org.json.JSONObject

internal const val GROUP = "LiteSelect"
internal fun tag(i: Int) = "Node-$i"

// 仅重建允许的节点、组和规则。订阅不能直接指定监听器、接口、文件路径或下载地址。
internal val supportedProxyTypes = setOf("ss", "ssr", "trojan", "vmess", "vless", "socks5", "http", "hysteria",
    "hysteria2", "tuic", "wireguard", "anytls", "snell", "mieru", "naive")
private val blocked = setOf("interface-name", "routing-mark", "dialer-proxy", "plugin-path", "path-file",
    "certificate", "private-key-path", "client-certificate", "client-key", "ca", "ca-file", "ip-version")
private fun checkFields(value: Any?) {
    when (value) {
        is JSONObject -> for (key in value.keys()) {
            require(key.lowercase().replace('_', '-') !in blocked)
            checkFields(value.get(key))
        }
        is JSONArray -> for (i in 0 until value.length()) checkFields(value.get(i))
    }
}

internal fun Profile.policyJson(): String {
    val selected = groups.associate { g -> g.id.toString() to when {
        g.id == active -> -1
        g.kind == CHAIN -> -2
        g.kind == BALANCE -> -3
        else -> g.selected
    } }
    val referenced = routes.values.toSet() + overrides.values + proxy + active
    val paths = groups.filter { it.kind == CHAIN && it.id in referenced }
        .associate { it.id.toString() to JSONArray(it.hops(node)) }
    val balances = groups.filter { it.kind == BALANCE && it.id in referenced }
        .associate { it.id.toString() to JSONArray(it.members) }
    val choices = subscription?.selectors.orEmpty().mapNotNull { group ->
        group.chosen?.let { group.name to it }
    }.toMap()
    return obj("choices" to JSONObject(choices), "balances" to JSONObject(balances), "activeBalance" to if (pool?.kind == BALANCE) active else 0,
        "preferSmart" to preferSmart, "smartApps" to smartApps, "smartDns" to smartDns,
        "selectorNames" to JSONArray(subscription?.selectors.orEmpty().map { it.name }),
        "sets" to ruleSets.encodeSets(runtime = true), "routeOrder" to JSONArray(routeOrder), "overrides" to JSONObject(overrides), "preset" to preset, "proxy" to proxy, "routes" to JSONObject(routes),
        "groups" to JSONObject(selected), "chains" to JSONObject(paths),
        "activeChain" to if (pool?.kind == CHAIN) active else 0).toString()
}

internal fun decodePolicy(json: String): Policy {
    val value = JSONObject(json)
    val routes = value.getJSONObject("routes")
    val groups = value.getJSONObject("groups")
    val chains = value.getJSONObject("chains")
    val balances = value.optJSONObject("balances") ?: JSONObject()
    val choices = value.optJSONObject("choices") ?: JSONObject()
    return Policy(value.getInt("preset"), value.getInt("proxy"),
        routes.keys().asSequence().associateWith { routes.getInt(it) },
        groups.keys().asSequence().associate { it.toInt() to groups.getInt(it) },
        chains.keys().asSequence().associate { key ->
            val path = chains.getJSONArray(key)
            key.toInt() to List(path.length()) { path.getInt(it) }
        }, value.getInt("activeChain"), balances.keys().asSequence().associate { key ->
            val members = balances.getJSONArray(key)
            key.toInt() to List(members.length()) { members.getInt(it) }
        }, value.optInt("activeBalance"),
        choices.keys().asSequence().associateWith { choices.getString(it) },
        value.optBoolean("preferSmart", true), value.optBoolean("smartApps"), value.optBoolean("smartDns"),
        value.optJSONObject("overrides")?.let { entries ->
            entries.keys().asSequence().associateWith { entries.getInt(it) }
        }.orEmpty(), value.optJSONArray("routeOrder")?.let { keys ->
            List(keys.length()) { keys.getString(it) }
        }.orEmpty(), value.optJSONArray("sets")?.readSets().orEmpty(),
        value.optJSONArray("selectorNames")?.let { names ->
            List(names.length()) { names.getString(it) }
        }.orEmpty())
}

internal suspend fun Concord.buildConfig(payload: String, count: Int, mode: Int, dns: String,
                                         policy: Policy, context: android.content.Context, options: NetworkOptions = NetworkOptions()): JSONObject {
    sourceControls = emptyList()
    sourceLabels = emptyMap()
    var source = SourceRules()
    // 测试包的合成代理只响应本机 HTTP 探测，避免 TLS 探测失败后所有成员被判离线。
    val healthUrl = if (context.packageName.endsWith(".devicecheck")) "http://192.0.2.1:8082/health"
        else probeUrls[options.target]
    val groups = JSONArray()
    val selections = JSONObject()
    val controls = mutableMapOf<String, List<String>>()
    val mrs = JSONArray()
    val sources = segments(payload, count)
    val nodes = JSONArray()
    for (part in sources) {
        val input = nodeDocument(LinkVault.open(part.encrypted), part.count) { root ->
            if (sources.size == 1 && mode == 0) {
                val names = (root["proxies"] as List<*>).mapIndexed { i, item ->
                    (item as Map<*, *>)["name"] as String to i
                }.toMap()
                val protocols = (root["proxies"] as List<*>).associate { item ->
                    val proxy = item as Map<*, *>
                    (proxy["name"] as String) to (proxy["type"] as String)
                }
                val aliases = sourceGroups((root["proxy-groups"] as? List<*>).orEmpty(), names, protocols, groups,
                    policy.choices, selections, controls, healthUrl)
                val namesByGroup = (root["proxy-groups"] as? List<*>).orEmpty().map { (it as Map<*, *>)["name"] as String }
                sourceLabels = namesByGroup.mapIndexed { i,name -> "Source-$i" to name }.toMap()
                sourceControls = namesByGroup.mapIndexedNotNull { index, name ->
                    val alias = "Source-$index"
                    controls[alias]?.let { options ->
                        val choice = policy.choices[name]
                        val current = if (choice == null) 0 else {
                            val group = (root["proxy-groups"] as List<*>)[index] as Map<*, *>
                            groupMembers(group, protocols).indexOf(choice) + 1
                        }
                        SourceControl(alias, options, current)
                    }
                }
                val binary = (root["lite-mrs"] as? List<*>).orEmpty()
                require(binary.size <= MAX_PROVIDER_REQUESTS)
                val ids = binary.mapIndexed { i, item ->
                    val row = item as Map<*, *>
                    val id = "Mrs-$i"
                    require(row["id"] == id && row["behavior"] in listOf("domain", "ipcidr"))
                    mrs.put(obj("behavior" to row["behavior"] as String, "data" to row["data"] as String))
                    id
                }.toSet()
                source = SourceRules((root["rules"] as? List<*>).orEmpty().map { it as String },
                    names, aliases.keys, aliases, ids)
            }
        }
        if (input.yaml != null) {
            val items = JSONArray(input.yaml)
            repeat(items.length()) { nodes.put(items.getJSONObject(it)) }
        } else {
            val converted = call("convert.decodeLinks", obj("lines" to JSONArray(input.links))).getJSONArray("results")
            require(converted.length() == part.count)
            repeat(part.count) {
                val row = converted.getJSONArray(it)
                require(row.length() == 1)
                nodes.put(row.getJSONObject(0))
            }
        }
    }
    require(count in 1..4096 && nodes.length() == count)
    val tags = JSONArray()
    repeat(count) { i ->
        val item = nodes.getJSONObject(i)
        val type = item.getString("type").lowercase()
        require(type in supportedProxyTypes && item.getString("server").isNotBlank() && item.optInt("port") in 1..65535)
        for (key in blocked) item.remove(key)
        checkFields(item)
        item.put("name", tag(i))
        tags.put(tag(i))
    }
    // 只在过滤订阅的 dialer-proxy 之后构造本地链路，原节点仍可单独选用。
    for (hop in policy.chainHops(count, mode)) {
        val copy = JSONObject(nodes.getJSONObject(hop.index).toString())
        copy.put("name", hop.name).put("dialer-proxy", hop.via)
        nodes.put(copy)
    }
    val choices = (policy.activeExit(count) ?: policy.balanceExit(count))?.let { JSONArray().put(it) } ?: tags
    groups.put(obj("name" to GROUP, "type" to "select", "proxies" to choices))
    for ((id, members) in policy.balances) {
        if (mode != 0 && id != policy.activeBalance) continue
        groups.put(obj("name" to policy.balanceName(id, count), "type" to "load-balance",
            "strategy" to "round-robin", "url" to healthUrl, "interval" to 0, "proxies" to JSONArray(members.map(::tag))))
    }
    require(mode in 0..2 && validServers(dns))
    if (mode == 0) {
        // 订阅的 MRS 编号在前。只传递密封快照内容，不允许外部指定本地路径。
        for (bundle in policy.sets.filter { it.format == "mrs" }) {
            require(mrs.length() < MAX_PROVIDER_REQUESTS + 8 && bundle.behavior in listOf("domain","ipcidr"))
            mrs.put(obj("behavior" to bundle.behavior, "data" to LinkVault.open(bundle.payload)))
        }
    }
    val geo = mode == 0 && (policy.preset != 0 || policy.routes.keys.any {
        it.startsWith("geoip:") || it.startsWith("geosite:")
    } || policy.sets.any { it.behavior == "classical" } || source.rules.any {
        it.contains("GEOIP", true) || it.contains("GEOSITE", true)
    })
    if (geo) {
        try {
            context.installGeo()
        } catch (_: java.io.IOException) {
            throw MissingGeo()
        }
    }
    val compiled = if (mode == 0 && policy.preset != 0) {
        compileRules(mode, count, policy, source, context.ruleTable(policy.preset).lineSequence(), geo)
    } else compileRules(mode, count, policy, source, geo = geo)
    val rules = JSONArray(compiled)
    val runtime = obj("lite-selection" to selections, "lite-mrs" to mrs, "proxies" to nodes, "proxy-groups" to groups,
        "find-process-mode" to if (compiled.any { it.contains("PROCESS-NAME,") || it.contains("UID,") }) "strict" else "off",
        "mode" to "rule", "rules" to rules, "ipv6" to options.ipv6, "allow-lan" to false,
        "geo-auto-update" to false, "mixed-port" to 0, "log-level" to "error", "dns" to runtimeDns(policy, mode, dns, geo).put("ipv6",options.ipv6))
    val siteRules = policy.routes.keys.any { it.substringBefore(':') in listOf("site","host","word","wild") }
    if (mode == 0 && (options.sniff == 1 || options.sniff == 0 && siteRules)) {
        fun port(n: Int) = obj("ports" to JSONArray().put(n))
        runtime.put("sniffer", obj("enable" to true, "parse-pure-ip" to true, "override-destination" to false,
            "sniff" to obj("HTTP" to port(80), "TLS" to port(443), "QUIC" to port(443))))
    }
    return runtime
}

// 与桌面端内置 DNS 使用同一组固定端点。自定义服务器优先，不从订阅接受监听或解析器配置。
internal fun runtimeDns(policy: Policy, mode: Int, dns: String, geo: Boolean): JSONObject {
    val servers = if (dns.isBlank()) listOf("1.1.1.1", "8.8.8.8") else dns.split(',').map { it.trim() }
    val config = obj("enable" to true, "enhanced-mode" to "fake-ip", "nameserver" to JSONArray(servers))
    if (mode != 0 || policy.preset == 0 || !policy.smartDns || dns.isNotBlank()) return config
    val cn = JSONArray(listOf("https://dns.alidns.com/dns-query", "https://doh.pub/dns-query"))
    val global = JSONArray(listOf("https://cloudflare-dns.com/dns-query", "https://dns.google/dns-query"))
    val domains = obj("+.cn" to cn)
    if (geo) domains.put("geosite:cn", cn)
    return config.put("respect-rules", true).put("ipv6", false)
        .put("default-nameserver", if (policy.preset == 1) JSONArray(listOf("223.5.5.5", "119.29.29.29")) else JSONArray(servers))
        .put("proxy-server-nameserver", if (policy.preset == 1) cn else global)
        .put("nameserver", global).put("nameserver-policy", domains)
}

package app.clashlite.vpn

import app.clashlite.demo.*
import java.net.Inet6Address
import java.net.InetAddress

internal open class UnsupportedPolicy : IllegalArgumentException()
internal class MissingGeo : UnsupportedPolicy()

internal data class Policy(
    val preset: Int = 0,
    val proxy: Int = 1,
    val routes: Map<String, Int> = emptyMap(),
    val groups: Map<Int, Int> = emptyMap(),
    val chains: Map<Int, List<Int>> = emptyMap(),
    val activeChain: Int = 0,
    val balances: Map<Int, List<Int>> = emptyMap(),
    val activeBalance: Int = 0,
    val choices: Map<String, String> = emptyMap(),
    val preferSmart: Boolean = true, val smartApps: Boolean = false, val smartDns: Boolean = false,
    val overrides: Map<String, Int> = emptyMap(), val routeOrder: List<String> = emptyList(),
    val sets: List<RuleBundle> = emptyList(),
    val selectorNames: List<String> = emptyList()
)

internal data class SourceRules(val rules: List<String> = emptyList(),
    val nodes: Map<String, Int> = emptyMap(), val groups: Set<String> = emptySet(),
    val aliases: Map<String, String> = emptyMap(), val binarySets: Set<String> = emptySet())

internal fun uniqueApp(packages: Array<String>?, allowed: Set<String>): String? =
    packages?.singleOrNull()?.takeIf { it in allowed }

private fun ensure(ok: Boolean) { if (!ok) throw UnsupportedPolicy() }

private fun validPrefix(value: String, v6: Boolean): Boolean {
    val ip = value.substringBefore('/')
    val mask = value.substringAfter('/', "")
    if (mask.length !in 1..3 || mask.any { it !in '0'..'9' }) return false
    val bits = mask.toIntOrNull() ?: return false
    if (ip.isEmpty()) return false
    if (!v6) return bits in 0..32 && validDns(ip)
    // 只允许数字 IPv6 字面量，不向系统解析器提交订阅中的主机名。
    return bits in 0..128 && ':' in ip && ip.matches(Regex("[a-fA-F0-9:.]{2,45}")) &&
        runCatching { InetAddress.getByName(ip) is Inet6Address }.getOrDefault(false)
}

internal fun checkedRule(type: String, value: String, target: String, noResolve: Boolean = false): String {
    ensure(value.none { it.isWhitespace() || it.isISOControl() || it == ',' })
    ensure(when (type) {
        "DOMAIN", "DOMAIN-SUFFIX" -> value.length in 1..253 &&
            value.split('.').all { it.length in 1..63 && it.all { c -> c.isLetterOrDigit() || c in "-_" } }
        "DOMAIN-WILDCARD" -> value.length in 1..253 && value.split('.').all { part ->
            part.length in 1..63 && part.all { it.isLetterOrDigit() || it in "-_*?" }
        }
        "NETWORK" -> value.uppercase() in setOf("TCP", "UDP")
        "SRC-PORT", "DST-PORT", "IN-PORT" -> ranges(value, 65535)
        "DSCP" -> ranges(value, 63)
        "UID" -> ranges(value, 4294967295L)
        "SRC-IP-CIDR", "IP-SUFFIX", "SRC-IP-SUFFIX" -> validPrefix(value, ':' in value)
        "GEOIP", "SRC-GEOIP", "GEOSITE" -> value.matches(Regex("[a-zA-Z0-9_@.!-]{1,96}"))
        "PROCESS-NAME" -> routeKey(value, true) == value
        "DOMAIN-KEYWORD" -> value.length in 1..255
        "IP-CIDR" -> validPrefix(value, false)
        "IP-CIDR6" -> validPrefix(value, true)
        else -> false
    })
    ensure(!noResolve || type in resolveKinds)
    return "$type,$value,$target" + if (noResolve) ",no-resolve" else ""
}

// 预览只记录来源切换的边界，VPN 编译不分配额外的索引。
internal enum class RuleOrigin { APP, SITE, CUSTOM, SET, BUILTIN, PROFILE, SMART }
internal data class RuleLocation(val origin: RuleOrigin, val key: String? = null)

internal fun compileRules(mode: Int, count: Int, policy: Policy, source: SourceRules,
                          presetLines: Sequence<String> = emptySequence(), geo: Boolean = false,
                          trace: ((Int, RuleLocation) -> Unit)? = null): List<String> {
    if (mode == 1) return listOf("MATCH,$GROUP")
    if (mode == 2) return listOf("MATCH,DIRECT")
    ensure(mode == 0 && policy.preset in 0..2 && policy.routes.size <= 256)
    fun node(i: Int): String {
        ensure(i in 0 until count)
        return tag(i)
    }
    fun destination(id: Int): String = when (id) {
        in Int.MIN_VALUE..SELECTOR_BASE -> {
            val name = policy.selectorNames.getOrNull(SELECTOR_BASE - id) ?: throw UnsupportedPolicy()
            source.aliases[name] ?: throw UnsupportedPolicy()
        }
        in -4096..-1 -> node(id.inv())
        0 -> "DIRECT"
        1 -> GROUP
        2 -> "REJECT"
        else -> when (val selected = policy.groups[id] ?: throw UnsupportedPolicy()) {
            -1 -> GROUP
            -3 -> policy.balanceName(id, count)
            -2 -> chainExit(id, policy.chains[id] ?: throw UnsupportedPolicy(), count)
            else -> node(selected)
        }
    }
    val preset = policy.preset != 0
    fun resolve(name: String): String = when {
        name in builtinTargets -> name
        name in source.nodes -> node(source.nodes.getValue(name))
        name in source.aliases -> source.aliases.getValue(name)
        name == "PROXY" || name == "GLOBAL" || name in source.groups -> GROUP
        name == "BLOCK" -> "REJECT"
        else -> throw UnsupportedPolicy()
    }
    val rules = mutableListOf<String>()
    val binaryNames = source.binarySets.indices.map { "Mrs-$it" }.toSet()
    val binarySets = policy.sets.filter { it.format == "mrs" }
    ensure(binarySets.size <= 8 && source.binarySets.size <= MAX_PROVIDER_REQUESTS)
    for (key in orderedRoutes(policy.routes, policy.routeOrder)) {
        val kind = key.substringBefore(':')
        val type = ruleTypes[kind] ?: throw UnsupportedPolicy()
        trace?.invoke(rules.size, RuleLocation(when (kind) {
            "app" -> RuleOrigin.APP
            "site", "host", "word", "wild" -> RuleOrigin.SITE
            "set" -> RuleOrigin.SET
            else -> RuleOrigin.CUSTOM
        },key))
        val out = destination(policy.routes.getValue(key))
        if (kind == "set") {
            val bundle = policy.sets.singleOrNull { it.name == key.substringAfter(':') } ?: throw UnsupportedPolicy()
            if (bundle.format == "mrs") {
                ensure(bundle.behavior == "domain" || bundle.behavior == "ipcidr")
                val index = source.binarySets.size + binarySets.indexOf(bundle)
                rules += "RULE-SET,Mrs-$index,$out"
            } else rules += bundle.expand(out, geo)
        } else if (key == "site:GitHub") {
            for (host in githubSites) if ("site:$host" !in policy.routes)
                rules += checkedRule("DOMAIN-SUFFIX",host,out)
        } else {
            if (!geo && type in geoKinds) throw MissingGeo()
            rules += checkedRule(type, key.substringAfter(':'), out, noResolve = kind in listOf("v4","v6","geoip"))
        }
    }
    ensure(rules.size <= 16644)
    if (!preset) {
        trace?.invoke(rules.size, RuleLocation(RuleOrigin.BUILTIN))
        for (ip in listOf("127.0.0.0/8", "10.0.0.0/8", "192.168.0.0/16", "172.16.0.0/12"))
            rules += "IP-CIDR,$ip,DIRECT,no-resolve"
    }
    // 同一条订阅规则只能改出口。刷新后行号或原文不符时，拒绝套用旧覆盖。
    val overrides = policy.overrides.entries.associate { (key, target) ->
        val index = key.substringBefore(':').toIntOrNull() ?: throw UnsupportedPolicy()
        val line = source.rules.getOrNull(index) ?: throw UnsupportedPolicy()
        ensure(key == overrideKey(index, line))
        index to destination(target)
    }
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.PROFILE))
    val remaining = mutableListOf<String>()
    val broadGeo = mutableListOf<String>()
    for ((index, line) in source.rules.withIndex()) {
        val type = line.substringBefore(',').trim().uppercase()
        val edited = overrides[index]
        fun target(name: String) = edited ?: resolve(name)
        if (type == "MATCH" || type == "FINAL") {
            if (preset) break
            ensure(line.count { it == ',' } == 1)
            rules += "MATCH," + target(line.substringAfter(',').trim())
            return rules
        }
        val compiled = if (type in logicalKinds) logicalRule(line, geo, ::target) else {
            val parts = line.split(',', limit = 5).map { it.trim() }
            ensure(parts.size == 3 || parts.size == 4 && parts[3] == "no-resolve")
            if (!geo && type in geoKinds) throw MissingGeo()
            if (type == "RULE-SET") {
                ensure(parts[1] in source.binarySets && parts[1] in binaryNames)
                "RULE-SET," + parts[1] + "," + target(parts[2]) + if (parts.size == 4) ",no-resolve" else ""
            } else checkedRule(type, parts[1], target(parts[2]), parts.size == 4)
        }
        when {
            !preset || !policy.preferSmart || edited != null ||
                compiled.removeSuffix(",no-resolve").substringAfterLast(',') in rejectTargets -> rules += compiled
            type == "GEOSITE" || type == "GEOIP" -> broadGeo += compiled
            else -> remaining += compiled
        }
    }
    if (!preset) {
        trace?.invoke(rules.size, RuleLocation(RuleOrigin.BUILTIN))
        return rules.apply { add("MATCH,$GROUP") }
    }

    // Windows smart.rs 将预设的两个 Geo 兜底和最终 MATCH 分开插入。
    val table = presetLines.filter { it.startsWith("- ") }.map { it.drop(2) }.toList()
    val mainland = policy.preset == 1
    val cn = if (mainland) "DIRECT" else "PROXY"
    val other = if (mainland) "PROXY" else "DIRECT"
    ensure(table.takeLast(3) == listOf("GEOSITE,cn,$cn", "GEOIP,CN,$cn", "MATCH,$other"))
    val proxy = destination(policy.proxy)
    fun bind(name: String) = when (name) {
        "PROXY" -> proxy
        "DIRECT", "REJECT" -> name
        else -> throw UnsupportedPolicy()
    }
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.SMART))
    for (i in 0 until table.size - 3) {
        val parts = table[i].split(',', limit = 5)
        ensure(parts.size == 3 || parts.size == 4 && parts[3] == "no-resolve")
        if (!geo && parts[0] in geoKinds) throw MissingGeo()
        rules += checkedRule(parts[0], parts[1], bind(parts[2]), parts.size == 4)
    }
    if (policy.smartApps) for ((pkg, domestic) in presetApps) {
        rules += checkedRule("PROCESS-NAME", pkg, if (domestic == mainland) "DIRECT" else proxy)
    }
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.PROFILE))
    rules += remaining
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.SMART))
    if (geo) {
        rules += "GEOSITE,cn," + bind(cn)
        rules += "GEOIP,CN," + bind(cn)
    }
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.PROFILE))
    rules += broadGeo
    trace?.invoke(rules.size, RuleLocation(RuleOrigin.SMART))
    rules += "MATCH," + bind(other)
    return rules
}

private val rejectTargets = setOf("REJECT", "REJECT-DROP", "REJECT-TINYGIF", "REJECT-NO-DROP",
    "REJECT-IMG", "REJECT-DICT", "REJECT-ARRAY", "REJECT-200", "REJECT-VIDEO")
internal val builtinTargets = rejectTargets + setOf("DIRECT", "PASS", "PASS-RULE", "COMPATIBLE")

internal fun overrideKey(index: Int, line: String) = "$index:" + sha256(line.toByteArray())

// 官方 applications 目前只有桌面进程。Android 仅按明确包名匹配，不包含浏览器和系统服务。
internal val presetApps = buildMap {
    for (pkg in listOf("com.tencent.mm", "com.tencent.mobileqq", "com.tencent.qqmusic",
        "com.tencent.qqlive", "tv.danmaku.bili", "com.ss.android.ugc.aweme", "com.netease.cloudmusic",
        "com.baidu.netdisk", "com.youku.phone", "com.smile.gifmaker", "com.kingsoft.moffice_eng",
        "com.ss.android.lark")) put(pkg, true)
    for (pkg in listOf("org.telegram.messenger", "com.discord", "com.spotify.music",
        "com.netflix.mediaclient", "com.google.android.youtube", "com.google.android.apps.docs",
        "com.twitter.android", "com.instagram.android", "com.whatsapp", "com.valvesoftware.android.steam.community",
        "com.github.android", "com.zhiliaoapp.musically")) put(pkg, false)
}

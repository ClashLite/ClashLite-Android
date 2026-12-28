package app.clashlite.demo

import app.clashlite.vpn.*

// 原始规则仅在用户打开规则详情或检查匹配时读取，混合订阅和连接时一样只使用节点。
internal fun Subscription.sourceDocument(): SourceRules {
    val payload = sealedNodes ?: return SourceRules()
    val part = segments(payload, entries.size).singleOrNull() ?: return SourceRules()
    var source = SourceRules()
    nodeDocument(LinkVault.open(part.encrypted), part.count) { root ->
        val names = (root["proxies"] as List<*>).mapIndexed { i, entry ->
            (entry as Map<*, *>)["name"] as String to i
        }.toMap()
        val types = (root["proxies"] as List<*>).associate { item ->
            val node = item as Map<*, *>
            node["name"] as String to node["type"] as String
        }
        val aliases = resolveGroups((root["proxy-groups"] as? List<*>).orEmpty(), names, types)
        val binary = (root["lite-mrs"] as? List<*>).orEmpty().map { (it as Map<*, *>)["id"] as String }
        source = SourceRules((root["rules"] as? List<*>).orEmpty().map { it as String },
            names, aliases.keys, aliases, binary.toSet())
    }
    return source
}

internal data class PreviewInput(val host: String? = null, val pkg: String? = null,
                                val address: ByteArray? = null, val port: Int? = null, val network: String? = null) {
    // 只对给定的静态条件作判断。缺少信息时 NOT 也不能将未知变为命中。
    private fun matches(parts: List<String>): Boolean? {
        val value = parts[1]
        return when (parts[0]) {
            "MATCH" -> true
            "DOMAIN" -> host?.equals(value, true)
            "DOMAIN-SUFFIX" -> host?.let { it.equals(value,true) || it.endsWith(".$value",true) }
            "DOMAIN-KEYWORD" -> host?.contains(value,true)
            "DOMAIN-WILDCARD" -> host?.let { wildcard(value.lowercase(),it) }
            "PROCESS-NAME" -> pkg?.equals(value)
            "IP-CIDR", "IP-CIDR6" -> address?.let { inSubnet(it, value) }
            "NETWORK" -> network?.equals(value, true)
            "DST-PORT" -> port?.let { n -> value.split('/').any { item ->
                n in item.substringBefore('-').toInt()..item.substringAfter('-').toInt()
            } }
            "AND", "OR", "NOT" -> {
                val checks = fields(value.drop(1).dropLast(1)).map { matches(fields(it.drop(1).dropLast(1))) }
                when (parts[0]) {
                    "NOT" -> checks.single()?.not()
                    "OR" -> if (true in checks) true else if (null in checks) null else false
                    else -> if (false in checks) false else if (null in checks) null else true
                }
            }
            else -> null
        }
    }

    fun first(lines: List<String>): Pair<String,String>? {
        return inspect(lines)?.let { it.condition to it.target }
    }

    fun inspect(lines: List<String>): PreviewHit? {
        var skipped = false
        for ((index, line) in lines.withIndex()) {
            val parts = if (line.substringBefore(',') in logicalKinds) fields(line) else line.split(',')
            when (matches(parts)) {
                null -> { skipped = true; continue }
                false -> continue
                true -> Unit
            }
            val target = if (parts.last() == "no-resolve") parts.lastIndex - 1 else parts.lastIndex
            return PreviewHit(index, parts.take(target).joinToString(","), parts[target], skipped)
        }
        return null
    }
}

internal data class PreviewHit(val index: Int, val condition: String, val target: String, val skipped: Boolean)
internal class Preview(val rules: List<String>, val labels: Map<String,String>,
                       private val origins: java.util.TreeMap<Int,RuleLocation>) {
    fun location(index: Int): RuleLocation = requireNotNull(origins.floorEntry(index)).value
}

internal fun Profile.preview(table: String, geo: Boolean): Preview {
    val source = subscription?.sourceDocument() ?: SourceRules()
    val policy = decodePolicy(policyJson())
    val origins = java.util.TreeMap<Int,RuleLocation>()
    val rules = compileRules(0, directory.size, policy, source, table.lineSequence(), geo) { index, location ->
        origins[index] = location
    }
    val labels = buildMap {
        directory.forEachIndexed { index, node -> put(tag(index),node.name) }
        source.aliases.forEach { (name, alias) -> put(alias,name) }
        groups.forEach { group ->
            if (group.kind == BALANCE) put("Balance-${group.id}",group.name)
            if (group.kind == CHAIN) put("Relay-${group.id}-${group.hops(node).lastIndex}",group.name)
        }
        put(GROUP, pool?.name ?: directory[exit].name)
    }
    return Preview(rules, labels, origins)
}

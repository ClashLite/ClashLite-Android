package app.clashlite.demo

// 只向规则页提供手选组的展示名和可选项。选择按名称保存，刷新时不能沿用旧下标。
data class Selector(val name: String, val members: List<String>, val chosen: String? = null)

internal fun groupMembers(group: Map<*, *>, protocols: Map<String, String>): List<String> {
    val members = (group["proxies"] as? List<*>).orEmpty().map { it as String }.toMutableList()
    if (group["include-all"] == true || group["include-all-proxies"] == true) members.addAll(protocols.keys)
    val filter = NodeFilter(group)
    return members.distinct().filter { filter.accepts(it, protocols[it]) }
        .also { require(members.isEmpty() || it.isNotEmpty()) }
}

internal fun selectors(root: Map<*, *>): List<Selector> {
    val definitions = (root["proxy-groups"] as? List<*>).orEmpty()
    if (definitions.isEmpty()) return emptyList()
    require(definitions.size <= 128)
    require(definitions.map { (it as Map<*, *>)["name"] as String }.distinct().size == definitions.size)
    val protocols = (root["proxies"] as? List<*>).orEmpty().associate {
        val item = it as Map<*, *>
        (item["name"] as String) to (item["type"] as String)
    }
    val groupNames = definitions.map { (it as Map<*, *>)["name"] as String }.toSet()
    val safeLabel: (String) -> Boolean = { label ->
        label.length in 1..256 && "://" !in label && label.none { it.isISOControl() }
    }
    require(groupNames.all { safeLabel(it) && it !in protocols })
    var remaining = 16384
    var chars = YAML_LIMIT
    return definitions.mapNotNull { item ->
        val group = item as Map<*, *>
        if ((group["type"] ?: "select") != "select") return@mapNotNull null
        val members = groupMembers(group, protocols)
        if (members.isEmpty()) return@mapNotNull null
        val name = group["name"] as String
        remaining -= members.size
        chars -= members.sumOf { it.length }
        require(remaining >= 0 && chars >= 0 && members.all { safeLabel(it) &&
            (it in protocols || it in groupNames || it in listOf("DIRECT", "REJECT", "PROXY"))
        })
        Selector(name, members)
    }
}

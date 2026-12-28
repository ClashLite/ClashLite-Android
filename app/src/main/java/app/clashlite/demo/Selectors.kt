package app.clashlite.demo

// 只向规则页提供手选组的展示名和可选项。选择按名称保存，刷新时不能沿用旧下标。
data class Selector(val name: String, val members: List<String>, val chosen: String? = null)

internal fun groupMembers(group: Map<*, *>, protocols: Map<String, String>): List<String> {
    val members = (group["proxies"]?.let { it as List<*> }).orEmpty().map { it as String }.toMutableList()
    if (group["include-all"] == true || group["include-all-proxies"] == true) members.addAll(protocols.keys)
    val filter = NodeFilter(group)
    // 地区筛选结果可为空，运行时由当前选择器接管。
    return members.distinct().filter { name ->
        // 不能把显式引用的其他组或 DIRECT、REJECT 当成地区节点过滤掉。
        name !in protocols || filter.accepts(name, protocols[name])
    }
}

internal fun selectors(root: Map<*, *>): List<Selector> {
    val definitions = root["proxy-groups"]?.let { it as List<*> }.orEmpty()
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
    val nodes = protocols.keys.withIndex().associate { it.value to it.index }
    app.clashlite.vpn.resolveGroups(definitions, nodes, protocols)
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
        require(remaining >= 0 && chars >= 0 && members.all(safeLabel))
        Selector(name, members)
    }
}

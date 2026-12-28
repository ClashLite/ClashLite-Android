package app.clashlite.vpn

import org.json.JSONArray
import app.clashlite.demo.groupMembers
import org.json.JSONObject

internal fun Policy.balanceName(id: Int, count: Int): String {
    val members = balances[id] ?: throw UnsupportedPolicy()
    if (id < 3 || members.isEmpty() || members.distinct().size != members.size ||
        members.any { it !in 0 until count }) throw UnsupportedPolicy()
    return "Balance-$id"
}

internal fun Policy.balanceExit(count: Int) = if (activeBalance == 0) null else balanceName(activeBalance, count)

// 仅保留成员结构和声明式策略。名称统一改写，禁止订阅指定探测地址、接口和额外监听器。
internal fun sourceGroups(raw: List<*>, nodes: Map<String, Int>, types: Map<String, String>,
                          output: JSONArray, choices: Map<String, String>, selections: JSONObject,
                          controls: MutableMap<String, List<String>>, healthUrl: String): Map<String, String> {
    return resolveGroups(raw, nodes, types, choices) { alias, kind, options, selected, def ->
        val value = obj("name" to alias, "type" to kind, "proxies" to JSONArray(options.distinct()))
        if (kind == "select") {
            selections.put(alias, selected)
            controls[alias] = options
        } else {
            val period = (def["interval"] as? Number)?.toInt() ?: 300
            value.put("interval", if (period == 0) 0 else period.coerceIn(60, 86400))
                .put("url", healthUrl).put("lazy", true)
        }
        if (kind == "load-balance") value.put("strategy", def["strategy"] ?: "consistent-hashing")
        output.put(value)
    }
}

// 导入校验、离线预览和内核配置共用同一条解析路径。仅内核需要构造 JSON。
internal fun resolveGroups(raw: List<*>, nodes: Map<String, Int>, types: Map<String, String>,
                           choices: Map<String, String> = emptyMap(),
                           emit: (String, String, List<String>, String, Map<*, *>) -> Unit = { _, _, _, _, _ -> }
): Map<String, String> {
    if (raw.size > 128) throw UnsupportedPolicy()
    val definitions = raw.map { it as Map<*, *> }.associateBy { it["name"] as String }
    if (definitions.size != raw.size) throw UnsupportedPolicy()
    if (definitions.keys.any { it in nodes || it in builtinTargets || it.isBlank() }) throw UnsupportedPolicy()
    val names = definitions.keys.withIndex().associate { it.value to "Source-${it.index}" }
    val visiting = mutableSetOf<String>()
    val resolved = mutableMapOf<String, String>()
    var budget = 16384
    fun visit(name: String): String {
        if (name in builtinTargets) return name
        nodes[name]?.let { return tag(it) }
        resolved[name]?.let { return it }
        val def = definitions[name] ?: return when (name) {
            "PROXY", "GLOBAL" -> GROUP
            "BLOCK" -> "REJECT"
            else -> throw UnsupportedPolicy()
        }
        if (visiting.size >= 24 || !visiting.add(name)) throw UnsupportedPolicy()
        val kind = def["type"] as? String ?: "select"
        val members = groupMembers(def, types)
        budget -= members.size
        if (budget < 0 || kind !in setOf("select","url-test","fallback","load-balance")) throw UnsupportedPolicy()
        val chosen = choices[name]
        if (chosen != null && (kind != "select" || chosen !in members)) throw UnsupportedPolicy()
        val target = if (members.isEmpty()) GROUP else {
            val children = members.map { visit(it) }
            val alias = names.getValue(name)
            val default = if (members.toSet() == nodes.keys) GROUP else children.first()
            val options = if (kind == "select") listOf(default) + children else children
            if (kind == "load-balance" && (def["strategy"] ?: "consistent-hashing") !in
                listOf("round-robin", "consistent-hashing", "sticky-sessions")) throw UnsupportedPolicy()
            emit(alias, kind, options, if (chosen == null) default else children[members.indexOf(chosen)], def)
            alias
        }
        visiting.remove(name)
        resolved[name] = target
        return target
    }
    for (name in definitions.keys) visit(name)
    return resolved
}

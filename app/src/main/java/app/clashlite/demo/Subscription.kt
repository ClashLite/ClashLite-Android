package app.clashlite.demo

import app.clashlite.R
import java.time.Instant
import java.time.ZoneId
import java.util.Base64
import java.util.Locale

data class Usage(val upload: Long, val download: Long, val total: Long, val expire: Long?) {
    val used get() = upload + minOf(download, Long.MAX_VALUE - upload)
    val fraction get() = if (total <= 0) 0f else (used.toDouble() / total).coerceAtMost(1.0).toFloat()
    val date get() = expire?.let { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() }
    val label get() = format(used) + if (total > 0) " / " + format(total) else ""
    private fun format(bytes: Long): String {
        val units = listOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
        var size = bytes.toDouble()
        var i = 0
        while (size >= 1024 && i < units.lastIndex) { size /= 1024; i++ }
        return String.format(Locale.ROOT, "%.2f", size).trimEnd('0').trimEnd('.') + " " + units[i]
    }
}

// 与桌面端一致，兼容科学计数法和小数，忽略无效字段。
fun parseUsage(header: String?): Usage? {
    val fields = mutableMapOf<String, Long>()
    header?.split(';')?.forEach {
        val key = it.substringBefore('=').trim().lowercase()
        if (key in listOf("upload", "download", "total", "expire")) {
            val n = it.substringAfter('=', "").trim().toDoubleOrNull()
            if (n != null && n.isFinite() && n >= 0) fields[key] = n.toLong()
        }
    }
    if (fields.isEmpty()) return null
    return Usage(fields["upload"] ?: 0, fields["download"] ?: 0, fields["total"] ?: 0,
        fields["expire"]?.takeIf { it in 1..253402300799L })
}

data class Subscription(val entries: List<Node>, val usage: Usage? = null, val encryptedLink: String? = null, val sealedNodes: String? = null, val grants: String? = null, val selectors: List<Selector> = emptyList()) {
    init { require(entries.isNotEmpty()) }
}

private val regions = listOf("JP|日本|东京|大阪|Japan|Tokyo|Osaka", "HK|香港|Hong Kong",
    "TW|台湾|台北|Taiwan|Taipei", "SG|新加坡|Singapore", "KR|韩国|首尔|Korea|Seoul",
    "AU|澳大利亚|澳洲|Sydney|Australia", "US|美国|洛杉矶|United States|Los Angeles|Seattle",
    "CA|加拿大|Canada|Toronto", "GB|UK|英国|London", "DE|德国|Germany|Frankfurt")
    .zip(listOf(0, 2, 3, 4, 5, 6, 7, 9, 10, 11)).map { (pattern, index) ->
        Regex(pattern.split('|').joinToString("|") { if (it.matches(Regex("[A-Z]{2}"))) "(?<![A-Za-z])$it(?![A-Za-z])" else it },
            RegexOption.IGNORE_CASE) to catalog[index]
    }
private val flagPattern = Regex("[🇦-🇿]{2}")
private val protocolPattern = Regex("[a-zA-Z0-9_-]{1,32}")

fun importedNode(name: String, type: String, udp: Boolean): Node {
    require(name.isNotBlank() && name.length <= 256 && name.none { it.isISOControl() } && "://" !in name)
    require(protocolPattern.matches(type))
    val flag = flagPattern.find(name)?.value
    val region = if (flag != null) catalog.find { it.flag == flag }
        else regions.find { it.first.containsMatchIn(name) }?.second
    return Node(flag ?: region?.flag ?: "🌐", region?.country ?: R.string.region_unknown,
        name, -1, "", type.uppercase(), udp)
}

internal fun decodeLines(text: String) = if ("://" in text) text else Base64.getDecoder().decode(
    text.filterNot(Char::isWhitespace).replace('-', '+').replace('_', '/')).decodeToString(throwOnInvalidSequence = true)

internal fun isYamlDocument(text: String): Boolean {
    val first = text.lineSequence().firstOrNull { it.isNotBlank() && !it.trimStart().startsWith("#") }
        ?.trimStart()?.removePrefix("\uFEFF") ?: return false
    if (first.startsWith("{") || first.startsWith("---")) return true
    if ("://" in first && first.substringBefore("://").all { it.isLetterOrDigit() || it in "+-." }) return false
    return text.lineSequence().any { line ->
        val key = line.substringBefore(':').trim().trim('\'', '"')
        key == "proxies" || key == "proxy-providers"
    }
}

fun parseDocument(raw: String, requireEndpoint: Boolean = false): Inspection? = runCatching {
    val text = raw.trim().removePrefix("\uFEFF")
    require(text.length in 1..YAML_LIMIT)
    if (isYamlDocument(text))
        return inspectDocument(text, 1, requireEndpoint)?.takeIf { it.count > 0 }
    val body = decodeLines(text)
    val names = mutableSetOf<String>()
    val nodes = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapIndexed { i, line ->
            require(i < 4096)
            val item = requireNotNull(inspect(line, 2)).entries.single()
            var label = item.name
            var n = 1
            while (!names.add(label)) label = item.name.take(240) + " #"+ (++n)
            item.copy(name = label)
        }.toList()
    require(nodes.isNotEmpty())
    Inspection(nodes.size, false, entries = nodes)
}.getOrNull()

// 订阅重排不能让收藏或分流组指向不同节点。无法恢复的链路拒绝整体替换。
fun Profile.refreshed(next: Subscription, now: Long): Profile? {
    // 刷新候选必须仍包含被覆盖的原始行，防止保存一份无法启动的规则。
    if (overrides.isNotEmpty() && next.sealedNodes != null) {
        val lines = runCatching { next.sourceDocument().rules }.getOrNull() ?: return null
        for (key in overrides.keys) {
            val i = key.substringBefore(':').toIntOrNull() ?: return null
            if (i !in lines.indices || app.clashlite.vpn.overrideKey(i, lines[i]) != key) return null
        }
    }
    val indices = next.entries.mapIndexed { i, n -> n.name to i }.toMap()
    fun remap(i: Int) = indices[directory[i].name]
    // 节点和订阅组都按名称迁移，引用目标消失则保留旧订阅。
    val nextGroups = next.selectors.mapIndexed { i, group -> group.name to selectorId(i) }.toMap()
    fun migrate(id: Int): Int? = when {
        id >= 0 -> id
        id <= SELECTOR_BASE -> subscription?.selectors?.getOrNull(SELECTOR_BASE - id)?.let { nextGroups[it.name] }
        else -> remap(id.inv())?.inv()
    }
    val newProxy = migrate(proxy) ?: return null
    val newRoutes = routes.mapValues { migrate(it.value) ?: return null }
    val newOverrides = overrides.mapValues { migrate(it.value) ?: return null }
    val pools = groups.map { g ->
        val members = if (g.builtin) next.entries.indices.toList() else g.members.mapNotNull(::remap)
        if (members.isEmpty() || g.kind == CHAIN && members.size != g.members.size) return null
        g.copy(members = members, selected = remap(g.selected) ?: members.first(), measured = -1)
    }
    val previous = subscription?.selectors.orEmpty().associate { it.name to it.chosen }
    val updated = copy(proxy = newProxy, routes = newRoutes, overrides = newOverrides, subscription = next.copy(selectors = next.selectors.map { selector ->
        selector.copy(chosen = previous[selector.name]?.takeIf { it in selector.members })
    }), node = remap(node) ?: 0, inventory = next.entries.indices.toList(),
        groups = pools, favorites = favorites.mapNotNull(::remap).toSet(), updated = now, detected = next.entries.size)
    return updated.takeIf { it.consistent() }
}

internal fun Inspection.toSubscription() = Subscription(entries, usage, encryptedLink, sealedNodes, grants, selectors)

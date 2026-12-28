package app.clashlite.demo

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.api.lowlevel.Parse
import org.snakeyaml.engine.v2.events.*
import java.net.URI
import java.net.URLDecoder
import java.io.InputStream

const val YAML_LIMIT = 512 * 1024
fun InputStream.bounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val block = ByteArray(8192)
    while (true) {
        val read = read(block)
        if (read < 0) break
        require(read > 0 && output.size() + read <= limit)
        output.write(block, 0, read)
    }
    return output.toByteArray()
}

private val reusableKeys = setOf("proxies", "use", "filter", "exclude-filter", "exclude-type", "payload", "rules")

internal fun yamlRoot(text: String): Map<*, *> {
    require(text.length <= YAML_LIMIT)
    val settings = LoadSettings.builder().setCodePointLimit(YAML_LIMIT)
        .setMaxAliasesForCollections(256).setAllowDuplicateKeys(false).build()
    // 仅允许模板合并和指定字段复用别名，统一检查展开后的资源占用。禁止集合键及跨文档引用。
    class Level(val mapping: Boolean, val merges: Boolean = false) {
        var key = mapping
        var merge = false
        var reusable = false
    }
    val levels = mutableListOf<Level>()
    var documents = 0
    var aliases = 0
    var hasMerge = false
    var events = 0
    for (event in Parse(settings).parseString(text)) {
        require(++events <= 120000)
        when (event) {
            is DocumentStartEvent -> require(++documents == 1)
            is SequenceEndEvent, is MappingEndEvent -> levels.removeAt(levels.lastIndex)
            is ScalarEvent, is SequenceStartEvent, is MappingStartEvent, is AliasEvent -> {
                val parent = levels.lastOrNull()
                val reusable = parent?.reusable == true
                val merging = parent?.merge == true || parent?.merges == true
                if (parent != null && parent.mapping) {
                    if (parent.key) {
                        require(event is ScalarEvent)
                        parent.reusable = event.value in reusableKeys
                        parent.merge = event.value == "<<"
                        hasMerge = hasMerge || parent.merge
                    } else {
                        parent.merge = false
                        parent.reusable = false
                    }
                    parent.key = !parent.key
                }
                when (event) {
                    is AliasEvent -> require((merging || reusable) && ++aliases <= 256)
                    is MappingStartEvent -> levels.add(Level(true))
                    is SequenceStartEvent -> levels.add(Level(false, merging))
                    else -> Unit
                }
                require(levels.size <= 32)
            }
            else -> Unit
        }
    }
    require(documents == 1 && levels.isEmpty())
    val loaded = Load(settings).loadFromString(text) as Map<*, *>
    return if (hasMerge || aliases > 0) expandTemplates(loaded) else loaded
}

data class Inspection(val count: Int, val remote: Boolean, val managed: List<String> = emptyList(),
    val entries: List<Node> = emptyList(), val usage: Usage? = null, val encryptedLink: String? = null, val sealedNodes: String? = null, val grants: String? = null, val selectors: List<Selector> = emptyList())

// 不构建任何代理连接。输入和包含原文的解析错误只在检查期间存在。
fun inspect(raw: String, source: Int, onConfig: ((Map<*, *>) -> Unit)? = null): Inspection? =
    inspectDocument(raw, source, false, onConfig)

// 节点名允许未转义的分隔符，片段中的加号不代表空格。
private fun shareName(text: String): String? =
    URLDecoder.decode(text.substringAfter('#', "").replace("+", "%2B"), "UTF-8").takeIf { it.isNotBlank() }

internal fun inspectDocument(raw: String, source: Int, requireEndpoint: Boolean,
                             onConfig: ((Map<*, *>) -> Unit)? = null): Inspection? = runCatching {
    val text = raw.trim().removePrefix("\uFEFF")
    require(text.isNotBlank() && text.length <= YAML_LIMIT)
    if (source != 1) {
        require(text.length <= 8192)
        val uri = URI(text.substringBefore('#'))
        val scheme = uri.scheme.lowercase()
        val remote = scheme == "https" && uri.userInfo == null
        if (scheme == "http" && uri.userInfo == null) {
            require(!uri.host.isNullOrBlank() && uri.port in 1..65535)
            require(uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")
        }
        if (remote) require(!uri.host.isNullOrBlank() && uri.userInfo == null && (uri.port == -1 || uri.port in 1..65535))
        else require(scheme in setOf("ss", "ssr", "vmess", "vless", "trojan", "hysteria", "hysteria2", "hy2",
            "hysteria2+realm", "hy2+realm", "tuic", "socks", "socks5", "socks5h", "anytls", "naive+https",
            "naive+quic", "mierus", "http", "https") &&
            text.startsWith("$scheme://", true) && uri.rawAuthority?.isNotBlank() == true)
        require(source != 0 || remote)
        if (remote) Inspection(0, true)
        else Inspection(1, false, entries = listOf(importedNode(
            shareName(text) ?: scheme.uppercase(), when (scheme) {
                "naive+https", "naive+quic" -> "naive"
                "hy2", "hy2+realm", "hysteria2+realm" -> "hysteria2"
                "socks", "socks5h" -> "socks5"
                "mierus" -> "mieru"
                "https" -> "http"
                else -> scheme
            }, false)))
    } else {
        val root = yamlRoot(text)
        val proxies = root["proxies"]?.let { it as List<*> }.orEmpty()
        val providers = root["proxy-providers"]?.let { it as Map<*, *> }.orEmpty()
        require(proxies.isNotEmpty() || providers.isNotEmpty())
        val seen = mutableSetOf<String>()
        require(proxies.size <= 4096)
        val entries = proxies.map { item ->
            val entry = item as Map<*, *>
            val name = entry["name"] as String
            require(name.isNotBlank() && seen.add(name) && !(entry["type"] as? String).isNullOrBlank())
            if (requireEndpoint) {
                val server = entry["server"] as String
                require(server.isNotBlank() && server.length <= 512 && server.none { it.isWhitespace() || it.isISOControl() })
                require(entry["port"].toString().toIntOrNull() in 1..65535)
                val type = (entry["type"] as String).lowercase()
                require(type in app.clashlite.vpn.supportedProxyTypes)
                // 与 Concord 的必填字段对齐，避免保存已知无法加载的节点。
                fun present(key: String) = when (val value = entry[key]) {
                    is String -> value.isNotBlank()
                    is Number -> true
                    else -> false
                }
                when (type) {
                    "hysteria" -> require(present("up") && present("down"))
                    "mieru" -> require(present("transport") && present("username") && present("password"))
                }
            }
            importedNode(name, entry["type"] as String, entry["udp"] == true)
        }
        require(providers.values.all { it is Map<*, *> && it["type"] is String })
        require(root["rules"]?.let { it is List<*> && it.all { rule -> rule is String } } != false)
        onConfig?.invoke(root)
        Inspection(proxies.size, false, listOf("tun", "allow-lan", "external-controller", "secret", "dns").filter { it in root }, entries,
            selectors = if (onConfig == null) selectors(root) else emptyList())
    }
}.getOrNull()

fun Profile.consistent(): Boolean = nodes.isNotEmpty() && node in nodes &&
    nodes.all { it in directory.indices } && groups.all { it.valid(this) } &&
    (active == 0 || pool != null) && interval in 0..10080 &&
    overrides.size <= 256 && (routes.values + overrides.values + proxy).all { id ->
        id in 0..2 || (id in -4096..-1 && id.inv() in nodes) ||
            (id <= SELECTOR_BASE && (SELECTOR_BASE - id) in subscription?.selectors.orEmpty().indices) || groups.any { it.id == id }
    }


// 显式字段优先，<< 序列里排在前面的模板优先。按展开后的总量计费，不能靠别名绕过限制。
private fun expandTemplates(root: Map<*, *>): Map<*, *> {
    var remaining = YAML_LIMIT
    var nodes = 100000
    val active = java.util.IdentityHashMap<Any, Boolean>()
    fun expand(value: Any?, depth: Int): Any? {
        require(depth <= 32 && --nodes >= 0)
        if (value !is List<*> && value !is Map<*, *>) {
            remaining -= value.toString().length
            require(remaining >= 0)
            return value
        }
        require(active.put(value, true) == null)
        val result: Any = if (value is List<*>) value.map { expand(it, depth + 1) } else {
            val map = value as Map<*, *>
            val merged = linkedMapOf<Any?, Any?>()
            if ("<<" in map) {
                val inherited = map["<<"]
                val templates = if (inherited is List<*>) inherited else listOf(inherited)
                require(templates.size in 1..64)
                for (template in templates) {
                    require(template is Map<*, *>)
                    for ((key, item) in expand(template, depth + 1) as Map<*, *>) {
                        if (key !in merged) merged[key] = item
                    }
                }
            }
            for ((key, item) in map) if (key != "<<") {
                remaining -= key.toString().length
                require(remaining >= 0)
                merged[key] = expand(item, depth + 1)
            }
            merged
        }
        active.remove(value)
        return result
    }
    return expand(root, 0) as Map<*, *>
}

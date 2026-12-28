package app.clashlite.demo

import app.clashlite.R
import app.clashlite.vpn.checkedRule
import app.clashlite.vpn.logicalKinds
import app.clashlite.vpn.logicalRule
import app.clashlite.vpn.resolveKinds
import java.net.URI
import java.util.Base64
import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings

// 跨源访问必须单独授权。本地 YAML 没有可信网络来源。
internal class ProviderConsent(val site: String) : IllegalArgumentException()

internal const val MAX_PROVIDER_REQUESTS = 32

private class ProviderReader(val origin: URI?, val allowed: Set<String>,
    val binary: (URI, Int) -> ByteArray, val download: (URI, Int) -> String) {
    private var remaining = YAML_LIMIT
    private var requests = 0

    fun read(item: Map<*, *>, key: String): List<*> {
        if (item["type"] == "inline") return item["payload"] as List<*>
        require(item["type"] == "http")
        if (++requests > MAX_PROVIDER_REQUESTS || remaining <= 0) throw InvalidProvider(R.string.provider_limit)
        val url = item["url"] as String
        require(url.length in 1..8192 && '\\' !in url)
        val uri = URI(url)
        fun port(u: URI) = if (u.port == -1) 443 else u.port
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() &&
            port(uri) in 1..65535 && uri.rawUserInfo == null && uri.rawFragment == null)
        val sameOrigin = origin?.let { uri.host.equals(it.host, true) && port(uri) == port(it) } == true
        if (!sameOrigin) {
            require(uri.host.length <= 253 && uri.host.matches(Regex("[A-Za-z0-9.-]+")))
            val site = "https://" + uri.host.lowercase() + ":" + port(uri)
            if (site !in allowed) throw ProviderConsent(site)
        }
        val format = item["format"] ?: "yaml"
        if (format == "mrs" && key == "payload") {
            val bytes = providerStep(R.string.import_rule_network) { binary(uri, remaining) }
            remaining -= bytes.size
            require(remaining >= 0 && bytes.size >= 8 && bytes[0] == 0x28.toByte() &&
                bytes[1] == 0xb5.toByte() && bytes[2] == 0x2f.toByte() && bytes[3] == 0xfd.toByte())
            return listOf(Base64.getEncoder().encodeToString(bytes))
        }
        require(format == "yaml" || (key == "payload" && format == "text"))
        val failure = if (key == "payload") R.string.import_rule_network else R.string.import_node_network
        val body = providerStep(failure) { download(uri, remaining) }.removePrefix("\uFEFF")
        remaining -= body.toByteArray().size
        require(remaining >= 0)
        if (format == "text") return body.lineSequence().map { it.trim() }
            .filterNot { it.isEmpty() || it.startsWith("#") }.take(8193).toList()
        val root = yamlRoot(body)
        require("proxy-providers" !in root && "rule-providers" !in root)
        return root[key] as List<*>
    }
}

internal fun providerRule(behavior: String, entry: String, target: String, noResolve: Boolean): String {
    val value = entry.trim()
    return when (behavior) {
        "domain" -> {
            require(!noResolve)
            if (value.startsWith("+.")) checkedRule("DOMAIN-SUFFIX", value.drop(2), target)
            else if ('*' in value || '?' in value) checkedRule("DOMAIN-WILDCARD", value, target)
            else checkedRule("DOMAIN", value, target)
        }
        "ipcidr" -> checkedRule(if (':' in value) "IP-CIDR6" else "IP-CIDR", value, target, noResolve)
        "classical" -> {
            if (value.substringBefore(',').trim().uppercase() in logicalKinds) {
                require(!noResolve)
                return logicalRule("$value,DIRECT", true) { target }
            }
            val parts = value.split(',').map { it.trim() }
            require(parts.size == 2 || parts.size == 3 && parts.last() == "no-resolve")
            val kind = parts.first().uppercase()
            checkedRule(kind, parts[1], target, parts.size == 3 ||
                noResolve && kind in resolveKinds)
        }
        else -> error("behavior")
    }
}

// 将外部引用固化在同一份加密快照。连接、恢复和测速均不再访问 Provider。
internal class InvalidProvider(val reason: Int = R.string.provider_invalid) : IllegalArgumentException()

// 丢弃可能含凭据的原异常，仅传播预定义的错误类别。站点授权仍交给用户。
private inline fun <T> providerStep(reason: Int, action: () -> T): T = try {
    action()
} catch (e: ProviderConsent) {
    throw e
} catch (e: InvalidProvider) {
    throw e
} catch (_: Exception) {
    throw InvalidProvider(reason)
}

internal fun snapshot(raw: String, origin: URI? = null, allowed: Set<String> = emptySet(),
                      binary: (URI, Int) -> ByteArray = { _, _ -> error("offline") },
                      download: (URI, Int) -> String = { _, _ -> error("offline") }): String {
    if ("proxy-providers" !in raw && "rule-providers" !in raw) return raw
    return try {
        expandProviders(raw, ProviderReader(origin, allowed, binary, download))
    } catch (e: ProviderConsent) {
        throw e
    } catch (e: InvalidProvider) {
        throw e
    } catch (_: Exception) {
        // 解析器和网络异常都可能包含密钥或地址，统一丢弃异常原文。
        throw InvalidProvider()
    }
}

private fun expandProviders(raw: String, reader: ProviderReader): String {
    val text = raw.trim().removePrefix("\uFEFF")
    if (!isYamlDocument(text)) return raw
    val root = providerStep(R.string.import_yaml_error) { yamlRoot(text) }
    if ("proxy-providers" !in root && "rule-providers" !in root) return raw
    val proxies = (root["proxies"]?.let { it as List<*> }).orEmpty().toMutableList<Any?>()
    val providers = root["proxy-providers"]?.let { it as Map<*, *> }.orEmpty()
    require(providers.size <= 64)
    val byProvider = mutableMapOf<String, List<String>>()
    for ((key, provider) in providers) {
        val item = provider as Map<*, *>
        val nodes = providerStep(R.string.import_node_source) { providerNodes(item, reader.read(item, "proxies")) }
        require(nodes.isNotEmpty() && proxies.size + nodes.size <= 4096)
        byProvider[key as String] = nodes.map { (it as Map<*, *>)["name"] as String }
        proxies.addAll(nodes)
    }
    val sets = root["rule-providers"]?.let { it as Map<*, *> }.orEmpty()
    val binaries = linkedMapOf<String, Map<String, String>>()
    val loaded = mutableMapOf<String, List<*>>()
    val rules = mutableListOf<String>()
    var budget = YAML_LIMIT
    fun append(line: String) {
        budget -= line.length + 1
        if (budget < 0 || rules.size >= 8192) throw InvalidProvider(R.string.provider_limit)
        rules.add(line)
    }
    for (line in root["rules"]?.let { it as List<*> }.orEmpty()) {
        val fields = (line as String).split(',').map { it.trim() }
        if (!fields.first().equals("RULE-SET", true)) {
            append(line)
            continue
        }
        require(fields.size == 3 || fields.size == 4 && fields.last() == "no-resolve")
        val name = fields[1]
        val item = sets[name] as? Map<*, *> ?: throw InvalidProvider(R.string.import_rule_missing)
        val values = loaded.getOrPut(name) { providerStep(R.string.import_rule_content) { reader.read(item, "payload") } }
        if (values.size > 8192) throw InvalidProvider(R.string.provider_limit)
        if (values.isEmpty() || fields[2].isEmpty()) throw InvalidProvider(R.string.import_rule_content)
        if (item["format"] == "mrs") {
            val behavior = item["behavior"] as String
            require(item["type"] == "http" && behavior in listOf("domain", "ipcidr"))
            val row = binaries.getOrPut(name) { mapOf("id" to "Mrs-${binaries.size}",
                "behavior" to behavior, "data" to (values.single() as String)) }
            append(listOf("RULE-SET", row.getValue("id"), fields[2]).joinToString(",") +
                if (fields.size == 4) ",no-resolve" else "")
            continue
        }
        providerStep(R.string.import_rule_content) {
            for (entry in values) append(providerRule(item["behavior"] as String, entry as String,
                fields[2], fields.size == 4))
        }
    }
    var groupBudget = 16384
    var nameBudget = YAML_LIMIT
    val normalized = mapOf("proxies" to proxies, "proxy-groups" to
        root["proxy-groups"]?.let { it as List<*> }.orEmpty().also { require(it.size <= 128) }.map {
            val group = it as Map<*, *>
            val names = group["proxies"]?.let { value -> value as List<*> }.orEmpty().map { name -> name as String }.toMutableList()
            for (key in group["use"]?.let { value -> value as List<*> }.orEmpty()) {
                names.addAll(byProvider.getValue(key as String))
                require(names.size <= 8192)
            }
            if (group["include-all-providers"] == true) names.addAll(byProvider.values.flatten())
            groupBudget -= names.size
            nameBudget -= names.sumOf { name -> name.length }
            require(groupBudget >= 0 && nameBudget >= 0)
            val fields = group.entries.filter { entry -> entry.key in listOf("name", "type", "interval",
                "strategy", "include-all", "include-all-proxies", "filter", "exclude-filter", "exclude-type") }
                .associate { entry -> entry.key as String to entry.value }
            // 空列表单例也会被 SnakeYAML 写成锚点，导致 lite-mrs 被意外写成别名。
            fields + ("proxies" to ArrayList(names.distinct()))
        }, "rules" to rules, "lite-mrs" to ArrayList(binaries.values))
    val names = mutableSetOf<String>()
    for (node in proxies) {
        val name = (node as Map<*, *>)["name"] as String
        if (name.isBlank() || !names.add(name)) throw InvalidProvider(R.string.import_duplicate_node)
    }
    val output = Dump(DumpSettings.builder().setExplicitStart(true).build()).dumpToString(normalized)
    if (output.toByteArray().size > YAML_LIMIT) throw InvalidProvider(R.string.provider_limit)
    require(yamlRoot(output) == normalized)
    return output
}

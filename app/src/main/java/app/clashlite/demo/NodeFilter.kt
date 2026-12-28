package app.clashlite.demo

// 订阅表达式只解析有界的字面量、首尾锚点和通配符，不执行来源提供的回溯正则。
private fun nameMatch(raw: String): (String) -> Boolean {
    require(raw.length in 1..512)
    val parts = raw.split('`')
    require(parts.size <= 32 && parts.none { it.isEmpty() })
    val tests = parts.map(::filterPart)
    return { name -> tests.any { it(name) } }
}

private fun filterPart(raw: String): (String) -> Boolean {
    val ignoreCase = raw.startsWith("(?i)")
    val body = raw.removePrefix("(?i)")
    val source = if (body.startsWith("(?")) body else body.removeSurrounding("(", ")")
    val alternatives = source.split('|')
    require(alternatives.size <= 32)
    val tests: List<(String) -> Boolean> = alternatives.map { term ->
        // 仅识别常用的英文地区代码边界，用户输入的代码部分始终按字面量处理。
        val left = "(?<![a-z])"
        val right = "(?![a-z])"
        if (term.startsWith(left) && term.endsWith(right)) {
            val code = term.removePrefix(left).removeSuffix(right)
            require(code.matches(Regex("[A-Za-z]{1,16}")))
            val boundary = Regex((if (ignoreCase) "(?i)" else "") + left + code + right)
            return@map boundary::containsMatchIn
        }
        val start = term.startsWith('^')
        val end = term.endsWith('$')
        val words = term.removePrefix("^").removeSuffix("$").split(".*")
        require(term.isNotEmpty() && words.size <= 16 &&
            words.none { part -> part.any { it in "[](){}*+?\\^$." } })
        val check: (String) -> Boolean = match@{ value ->
            var offset = 0
            for ((i, word) in words.withIndex()) {
                val index = if (end && i == words.lastIndex) {
                    if (!value.endsWith(word, ignoreCase)) return@match false
                    value.length - word.length
                } else value.indexOf(word, offset, ignoreCase)
                if (index < offset || (start && i == 0 && index != 0)) return@match false
                offset = index + word.length
            }
            true
        }
        check
    }
    return { name -> tests.any { it(name) } }
}

internal class NodeFilter(fields: Map<*, *>) {
    init {
        require(listOf("filter", "exclude-filter", "exclude-type").all { it !in fields || fields[it] is String })
    }
    private val include = (fields["filter"] as? String)?.takeIf { it.isNotEmpty() }?.let(::nameMatch)
    private val exclude = (fields["exclude-filter"] as? String)?.takeIf { it.isNotEmpty() }?.let(::nameMatch)
    private val types = (fields["exclude-type"] as? String).orEmpty().lowercase().split('|')
        .filter { it.isNotBlank() }.toSet()
    fun accepts(name: String, type: String?) = include?.invoke(name) != false &&
        exclude?.invoke(name) != true && (type == null || type.lowercase() !in types)
}

// 支持按字面量替换、前缀和后缀匹配。遇到未支持的表达式时拒绝整份刷新。
private class Rewrite(item: Map<*, *>) {
    private val raw = item["pattern"] as String
    private val target = item["target"] as String
    private val start = raw.startsWith('^')
    private val end = raw.endsWith('$')
    private val pattern = raw.removePrefix("^").removeSuffix("$")
    init {
        require(pattern.length in 1..128 && target.length <= 128 && '$' !in target &&
            pattern.none { it in """[](){}*+?|\^$.""" })
    }
    fun apply(name: String): String = when {
        start && end -> if (name == pattern) target else name
        start -> if (name.startsWith(pattern)) target + name.drop(pattern.length) else name
        end -> if (name.endsWith(pattern)) name.dropLast(pattern.length) + target else name
        else -> name.replace(pattern, target)
    }.also { require(it.length <= 256) }
}

internal fun providerNodes(item: Map<*, *>, rows: List<*>): List<Map<*, *>> {
    val filter = NodeFilter(item)
    val overrides = item["override"]?.let { it as Map<*, *> }.orEmpty()
    val flags = setOf("udp", "udp-over-tcp", "tfo", "mptcp", "skip-cert-verify")
    val limits = setOf("up", "down")
    val fields = flags + limits
    val allowed = fields + setOf("additional-prefix", "additional-suffix", "proxy-name")
    require(overrides.keys.all { it is String && it in allowed })
    val prefix = overrides["additional-prefix"]?.let { it as String }.orEmpty()
    val suffix = overrides["additional-suffix"]?.let { it as String }.orEmpty()
    val rewrites = overrides["proxy-name"]?.let { it as List<*> }.orEmpty()
        .also { require(it.size <= 16) }.map { Rewrite(it as Map<*, *>) }
    val bandwidth = Regex("""(?i)[0-9]{1,9}(?:\.[0-9]{1,3})? *(?:[kmgt]?bps)?""")
    val changes = fields.filter { it in overrides }.associateWith { key ->
        val value = overrides[key]
        if (key in flags) {
            require(value is Boolean && (key != "skip-cert-verify" || !value))
            value
        } else {
            require((value is Number || value is String) && bandwidth.matches(value.toString()))
            value.toString()
        }
    }
    require(prefix.length + suffix.length <= 128 && rows.size <= 4096)
    var remaining = YAML_LIMIT
    return rows.mapNotNull {
        val row = it as Map<*, *>
        val name = row["name"] as String
        require(name.length in 1..256)
        if (!filter.accepts(name, row["type"] as String)) null
        else row.entries.associate { field -> field.key as String to field.value }.toMutableMap().apply {
            val renamed = prefix + rewrites.fold(name) { text, rewrite -> rewrite.apply(text) } + suffix
            remaining -= renamed.length
            require(remaining >= 0 && renamed.length in 1..256)
            put("name", renamed)
            for ((key, value) in changes) {
                keys.removeAll { it.replace('_', '-').equals(key, true) }
                put(key, value)
            }
        }
    }
}

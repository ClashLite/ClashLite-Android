package app.clashlite.vpn

internal val logicalKinds = setOf("AND", "OR", "NOT")
internal val geoKinds = setOf("GEOSITE", "GEOIP", "SRC-GEOIP")
internal val resolveKinds = setOf("IP-CIDR", "IP-CIDR6", "IP-SUFFIX", "GEOIP")

internal fun ranges(value: String, maximum: Long): Boolean {
    if (value.length !in 1..512) return false
    return value.split('/').all { part ->
        val bounds = part.split('-')
        if (bounds.size !in 1..2 || bounds.any { it.isEmpty() || it.any { c -> c !in '0'..'9' } }) return@all false
        val start = bounds.first().toLongOrNull() ?: return@all false
        val end = bounds.last().toLongOrNull() ?: return@all false
        start <= end && end <= maximum
    }
}

private fun checkPolicy(condition: Boolean) {
    if (!condition) throw UnsupportedPolicy()
}

// 只在当前层拆分逗号。嵌套条件不能带目的策略，否则会改变外层规则的语义。
internal fun fields(input: String): List<String> {
    val output = mutableListOf<String>()
    var depth = 0
    var start = 0
    input.forEachIndexed { index, c ->
        when (c) {
            '(' -> checkPolicy(++depth <= 24)
            ')' -> checkPolicy(--depth >= 0)
            ',' -> if (depth == 0) {
                checkPolicy(output.size < 128)
                output.add(input.substring(start, index).trim())
                start = index + 1
            }
        }
    }
    checkPolicy(depth == 0)
    output.add(input.substring(start).trim())
    return output
}

private fun unwrap(value: String): String {
    checkPolicy(value.startsWith('(') && value.endsWith(')'))
    return value.drop(1).dropLast(1).trim()
}

internal fun logicalRule(line: String, geo: Boolean, resolve: (String) -> String): String {
    checkPolicy(line.length <= 8192 && line.none { it.isISOControl() })
    var budget = 128
    fun condition(parts: List<String>, level: Int): String {
        checkPolicy(level <= 10 && --budget >= 0 && parts.size in 2..3)
        val kind = parts[0].uppercase()
        if (kind in logicalKinds) {
            checkPolicy(parts.size == 2)
            val children = fields(unwrap(parts[1]))
            checkPolicy(if (kind == "NOT") children.size == 1 else children.size >= 2)
            return children.joinToString(",", "$kind,(", ")") {
                "(" + condition(fields(unwrap(it)), level + 1) + ")"
            }
        }
        if (!geo && kind in geoKinds) throw MissingGeo()
        val flag = parts.getOrNull(2)
        checkPolicy(flag == null || flag == "no-resolve")
        checkPolicy(parts[1].none { it == '(' || it == ')' })
        checkedRule(kind, parts[1], "DIRECT", flag != null)
        return "$kind," + parts[1] + if (flag == null) "" else ",no-resolve"
    }
    val top = fields(line)
    checkPolicy(top.size == 3 && top.first().uppercase() in logicalKinds)
    return condition(top.take(2), 0) + "," + resolve(top.last())
}

// 仅将已通过规则编译的 Android 包名加入归属查询范围。
private val packageCondition = Regex("""(?:^|\()PROCESS-NAME,([A-Za-z0-9_.]+)(?=,|\))""")
internal fun rulePackages(line: String): List<String> =
    packageCondition.findAll(line).map { it.groupValues[1] }.toList()

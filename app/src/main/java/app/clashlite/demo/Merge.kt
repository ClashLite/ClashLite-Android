package app.clashlite.demo

// 每段由节点数和 Keystore 密文组成。普通订阅仍使用原来的单段格式。
internal data class Segment(val count: Int, val encrypted: String)
private const val PREFIX = "mix1:"
private const val MAX_ENVELOPE = 720 * 1024

internal fun segments(payload: String, expected: Int): List<Segment> {
    require(payload.length in 1..MAX_ENVELOPE && expected in 1..4096)
    if (!payload.startsWith(PREFIX)) return listOf(Segment(expected, payload))
    val chunks = payload.removePrefix(PREFIX).split(':', limit = expected + 1)
    require(chunks.size in 2..expected)
    return chunks.map {
        val count = it.substringBefore('.').toInt()
        val encrypted = it.substringAfter('.', "")
        require(count in 1..4096 && encrypted.isNotBlank() && encrypted.none { c -> c == '.' || c.isWhitespace() })
        Segment(count, encrypted)
    }.also { require(it.sumOf(Segment::count) == expected) }
}

internal fun mergePayload(inputs: List<Profile>): String? {
    if (inputs.size < 2 || inputs.sumOf { it.nodes.size.toLong() } !in 2L..4096L) return null
    return runCatching {
        val output = StringBuilder(PREFIX)
        inputs.forEach { profile ->
            val data = requireNotNull(profile.subscription)
            require(profile.nodes == data.entries.indices.toList())
            for (part in segments(requireNotNull(data.sealedNodes), data.entries.size)) {
                if (output.length > PREFIX.length) output.append(':')
                output.append(part.count).append('.').append(part.encrypted)
                require(output.length <= MAX_ENVELOPE)
            }
        }
        output.toString()
    }.getOrNull()
}

internal data class NodeDocument(val yaml: List<*>?, val links: List<String>)

// 混合来源合并时只取节点，防止一份来源的 MATCH 覆盖其他来源的路由。
internal fun nodeDocument(raw: String, expected: Int, rules: (Map<*, *>) -> Unit): NodeDocument {
    val text = raw.trim().removePrefix("\uFEFF")
    if (isYamlDocument(text)) {
        var yaml: List<*>? = null
        requireNotNull(inspect(text, 1) { root ->
            yaml = root["proxies"] as? List<*>
            rules(root)
        })
        require(yaml?.size == expected)
        return NodeDocument(yaml, emptyList())
    }
    val lines = decodeLines(text).lineSequence().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
    require(lines.size == expected)
    return NodeDocument(null, lines)
}

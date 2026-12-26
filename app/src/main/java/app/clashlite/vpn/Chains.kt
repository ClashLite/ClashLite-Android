package app.clashlite.vpn

internal data class Hop(val index: Int, val name: String, val via: String)

internal fun chainExit(id: Int, path: List<Int>, count: Int): String {
    if (id < 3 || path.size !in 2..count || path.any { it !in 0 until count } ||
        path.distinct().size != path.size) throw UnsupportedPolicy()
    return "Relay-$id-${path.lastIndex}"
}

internal fun Policy.activeExit(count: Int): String? = if (activeChain == 0) null
    else chainExit(activeChain, chains[activeChain] ?: throw UnsupportedPolicy(), count)

internal fun Policy.chainHops(count: Int, mode: Int): List<Hop> = buildList {
    for ((id, path) in chains) {
        if (id != activeChain && mode != 0) continue
        chainExit(id, path, count)
        var previous = tag(path.first())
        for (i in 1..path.lastIndex) {
            if (size >= 4096) throw UnsupportedPolicy()
            val name = "Relay-$id-$i"
            add(Hop(path[i], name, previous))
            previous = name
        }
    }
}

package app.clashlite.demo

const val CHAIN = 4
const val BALANCE = 5

// 组 ID 从 3 开始，0、1、2 为直连、代理、拒绝的固定规则目标。
data class Pool(
    val id: Int, val name: String, val kind: Int, val members: List<Int>,
    val selected: Int, val entry: Boolean = false, val seconds: Int = 300, val measured: Int = -1, val periodic: Boolean = false
) {
    fun probeInterval(mode: Int): Int? =
        seconds.takeIf { periodic && kind in 1..3 && mode in 0..1 && it in 1..86400 }

    fun hops(proxy: Int) = if (entry) listOf(proxy) + members else members

    fun valid(p: Profile): Boolean {
        if (id < 3 || kind !in 0..BALANCE || members.isEmpty() || members.any { it !in p.nodes }) return false
        if (selected !in members || seconds !in 1..86400 || (entry && kind != CHAIN)) return false
        if (name.isBlank() || name.length > 40 || name.any { it in ",\n\r" } ||
            name.uppercase() in listOf("PROXY", "DIRECT", "REJECT", "GLOBAL") ||
            p.groups.any { it.id != id && it.name.equals(name, true) } ||
            p.nodes.any { p.directory[it].name.equals(name, true) }) return false
        val path = hops(p.node)
        return path.distinct().size == path.size && (kind != CHAIN || (path.size >= 2 && selected == members.last()))
    }

    fun pick(round: Int, directory: List<Node> = catalog): Int {
        val usable = members.filter { directory[it].latency > 0 }.ifEmpty { members }
        return when (kind) {
            1 -> usable.minBy { directory[it].delay(round) }
            2 -> usable.first()
            3 -> usable[round % usable.size]
            CHAIN -> members.last()
            else -> selected
        }
    }
}

// 只依据本轮完整结果选路。负数表示未测，零表示超时。
internal fun Pool.afterProbe(values: IntArray): Int {
    if (kind !in 1..3 || members.any { it !in values.indices || values[it] < 0 }) return selected
    val available = members.filter { values[it] > 0 }
    if (available.isEmpty()) return selected
    return when (kind) {
        1 -> available.minBy { values[it] }
        2 -> available.first()
        else -> {
            val start = members.indexOf(selected) + 1
            (members.drop(start) + members.take(start)).first { values[it] > 0 }
        }
    }
}

internal fun Profile.confirmSelection(index: Int): Profile {
    val group = pool ?: return if (index in nodes) choose(index) else this
    if (group.kind in listOf(CHAIN, BALANCE) || index !in group.members) return this
    return withPool(group.copy(selected = index))
}

fun <T> List<T>.move(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}

fun Profile.matchesName(others: List<Profile>) =
    name.isBlank() || name.length > 40 || others.any { it.id != id && it.name.equals(name, true) }

fun merged(id: Int, name: String, inputs: List<Profile>): Profile {
    require(inputs.map { it.id }.distinct().size >= 2)
    if (inputs.any { it.subscription != null }) {
        val names = mutableSetOf<String>()
        val entries = mutableListOf<Node>()
        val stars = mutableSetOf<Int>()
        for (p in inputs) for (i in p.nodes) {
            val n = p.directory[i]
            var name = n.name
            var suffix = 1
            while (!names.add(name)) name = n.name.take(240) + " #" + (++suffix)
            if (i in p.favorites) stars.add(entries.size)
            entries.add(n.copy(name = name, latency = -1))
        }
        return Profile(id, name, 1, inventory = entries.indices.toList(), favorites = stars,
            detected = entries.size, subscription = Subscription(entries, sealedNodes = mergePayload(inputs)))
    }
    val nodes = inputs.flatMap { it.nodes }.distinct()
    return Profile(id, name, 1, nodes.first(), inventory = nodes,
        favorites = inputs.flatMap { it.favorites }.toSet())
}

// 保留高位 ID，旧订阅在首次选择时才写入内置组，不影响原有规则引用。
const val AUTO_GROUP = 1000000000
const val BALANCED_GROUP = AUTO_GROUP + 1
val Pool.builtin get() = id == AUTO_GROUP || id == BALANCED_GROUP

fun Profile.activateGroup(id: Int, label: String): Profile {
    if (id != AUTO_GROUP && id != BALANCED_GROUP) return copy(active = id)
    if (nodes.isEmpty()) return this
    val auto = id == AUTO_GROUP
    val used = (nodes.map { directory[it].name } + groups.filter { it.id != id }.map { it.name }).toSet()
    val title = generateSequence(1) { it + 1 }.map { if (it == 1) label else "$label ($it)" }
        .first { candidate -> used.none { it.equals(candidate, true) } }
    val best = nodes.filter { directory[it].latency > 0 }.minByOrNull { directory[it].latency }
    val group = Pool(id, title, if (auto) 1 else BALANCE, nodes, if (auto) best ?: node else node, periodic = auto)
    return withPool(group).copy(active = id)
}

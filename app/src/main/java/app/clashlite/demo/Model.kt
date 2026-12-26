package app.clashlite.demo

import app.clashlite.R
import java.net.IDN

data class Node(val flag: String, val country: Int, val name: String, val latency: Int, val city: String,
                val protocol: String = "SS", val udp: Boolean = true) {
    val transport get() = protocol + if (udp) " · UDP" else ""
    fun delay(round: Int) = when {
        city.isEmpty() -> latency
        latency < 0 -> -1
        latency == 0 -> 0
        round == 0 -> latency
        else -> latency + ((round * 7 + latency) % 13) - 6
    }
}

val catalog = listOf(
    Node("🇯🇵", R.string.japan, "Tokyo 01", 24, "东京"),
    Node("🇯🇵", R.string.japan, "Osaka 02", 31, "大阪"),
    Node("🇭🇰", R.string.hk, "Hong Kong 01", 48, "香港"),
    Node("🇹🇼", R.string.tw, "Taipei 01", 56, "台北"),
    Node("🇸🇬", R.string.sg, "Singapore 01", 63, "新加坡"),
    Node("🇰🇷", R.string.kr, "Seoul 01", 75, "首尔"),
    Node("🇦🇺", R.string.au, "Sydney 01", 89, "悉尼"),
    Node("🇺🇸", R.string.us, "Los Angeles 01", 124, "洛杉矶"),
    Node("🇺🇸", R.string.us, "Seattle 02", 157, "西雅图"),
    Node("🇨🇦", R.string.ca, "Toronto 01", 184, "多伦多"),
    Node("🇬🇧", R.string.uk, "London 01", 208, "伦敦"),
    Node("🇩🇪", R.string.de, "Frankfurt 01", 232, "法兰克福"),
    Node("🇺🇸", R.string.us, "Portland 03", 0, "波特兰")
)

data class Profile(
    val id: Int, val name: String, val source: Int = 0, val node: Int = 0,
    val favorites: Set<Int> = emptySet(), val preset: Int = 0,
    val interval: Int = 0, val updated: Long = 0, val dns: String = "",
    val autoRules: Boolean = false, val routes: Map<String, Int> = emptyMap(),
    val groups: List<Pool> = emptyList(), val active: Int = 0, val proxy: Int = 1,
    val inventory: List<Int> = if (id == 2) listOf(4, 2, 3, 5, 0, 1, 12) else catalog.indices.toList(),
    val verified: Long = 0, val detected: Int = 0, val subscription: Subscription? = null,
    val preferSmart: Boolean = true, val smartApps: Boolean = true, val smartDns: Boolean = false,
    val overrides: Map<String, Int> = emptyMap(), val routeOrder: List<String> = emptyList(),
    val ruleSets: List<RuleBundle> = emptyList()
) {
    fun updateDue(now: Long) = source == 0 && subscription?.encryptedLink != null &&
        interval in 1..10080 && now - updated >= interval * 60_000L

    val directory get() = subscription?.entries ?: catalog
    val nodes get() = inventory
    val pool get() = groups.find { it.id == active }
    val exit get() = pool?.selected ?: node
    val path get() = pool?.takeIf { it.kind == CHAIN }?.hops(node) ?: listOf(exit)
    fun delay(round: Int): Int {
        if (pool?.kind == BALANCE) return -1
        if (subscription != null && pool?.kind == CHAIN) return pool!!.measured
        val times = path.map { directory[it].delay(round) }
        return if (-1 in times) -1 else if (0 in times) 0 else times.sum()
    }
    fun choose(index: Int): Profile {
        val current = pool ?: return copy(node = index)
        if (current.kind != 0 || index !in current.members) return this
        return withPool(current.copy(selected = index))
    }
    fun withPool(value: Pool): Profile = copy(groups = groups.filterNot { it.id == value.id }
        .plus(value).sortedBy { it.id })
    fun dropPool(id: Int): Profile {
        if (proxy == id || id in routes.values || id in overrides.values) return this
        return copy(groups = groups.filterNot { it.id == id }, active = if (active == id) 0 else active)
    }
    fun retest(round: Int) = copy(groups = groups.map { it.copy(selected = it.pick(round, directory)) })

    val fraction get() = subscription?.usage?.fraction ?: 0f
    val quota get() = subscription?.usage?.label ?: "—"
    val expiry get() = subscription?.usage?.date ?: "—"
}

fun validDns(value: String) = value.isEmpty() || value.split('.').let { parts ->
    parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it.toInt().toString() == it }
}

fun routeKey(input: String, app: Boolean): String? {
    val value = input.trim()
    if (app) return value.takeIf { it.length <= 255 && it.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")) }
    val host = runCatching { IDN.toASCII(value.removeSuffix("."), IDN.USE_STD3_ASCII_RULES).lowercase() }.getOrNull()
    return host?.takeIf { it.length in 1..253 && '.' in it && it.last().isLetter() && !it.startsWith('.') && ".." !in it }
}

// 离线按表中原顺序查找域名条件，动态条件留给内核。
fun matchSuffix(lines: Sequence<String>, host: String): Pair<String, Int>? {
    for (line in lines) {
        if (!line.startsWith("- DOMAIN")) continue
        val parts = line.drop(2).split(',')
        if (parts.size != 3) continue
        val value = parts[1].lowercase()
        val matched = when (parts[0]) {
            "DOMAIN" -> host == value
            "DOMAIN-SUFFIX" -> host == value || host.endsWith(".$value")
            "DOMAIN-KEYWORD" -> value in host
            else -> false
        }
        if (matched) return value to when (parts[2]) {
            "DIRECT" -> 0
            "REJECT" -> 2
            else -> 1
        }
    }
    return null
}

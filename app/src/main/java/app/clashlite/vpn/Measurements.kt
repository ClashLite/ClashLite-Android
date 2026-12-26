package app.clashlite.vpn

import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

internal data class Flow(val up: Long, val down: Long, val second: Long)
internal data class Totals(val today: Long = 0, val month: Long = 0, val days: List<Long> = List(30) { 0L }) {
    val week get() = days.take(7)
}
internal data class ExitInfo(val ip: String, val country: String, val city: String, val risk: Int, val kind: Int)
internal data class LiveConnection(val id: Long, val host: String, val network: String, val via: String,
                                   val down: Long, val up: Long, val rule: String = "",
                                   val process: String = "", val port: Int = 0, val dnsMode: String = "",
                                   val ip: String = "", val source: String = "", val inbound: String = "",
                                   val path: String = "", val chain: List<String> = emptyList(), val start: Long = 0,
                                   val downRate: Long? = null, val upRate: Long? = null)

internal fun bytesLabel(count: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
    var n = count.coerceAtLeast(0).toDouble()
    var i = 0
    while (n >= 1024 && i < units.lastIndex) { n /= 1024; i++ }
    return (if (i == 0) n.toInt().toString() else String.format(Locale.ROOT, "%.2f", n)) + " " + units[i]
}

// 使用累积字节差，前台与后台改变采样频率不会漏掉间隔内的流量。
internal class Counter(initial: Map<Long, Long> = emptyMap()) {
    val daily = initial.toMutableMap()
    private var last: Long? = null
    fun begin(total: Long) { last = total }
    fun record(day: LocalDate, total: Long) {
        require(total >= 0)
        val delta = last?.let { if (total >= it) total - it else total } ?: 0
        last = total
        val key = day.toEpochDay()
        if (delta > 0) daily[key] = daily.getOrDefault(key, 0L) + delta
        daily.keys.removeAll { it < key - 62 }
    }

    fun summary(day: LocalDate): Totals {
        val key = day.toEpochDay()
        val first = YearMonth.from(day).atDay(1).toEpochDay()
        val days = List(30) { daily[key - it] ?: 0L }
        return Totals(days.first(), daily.filterKeys { it in first..key }.values.sum(), days)
    }
}

internal fun notificationRates(flow: Flow) =
    "↑ " + bytesLabel(flow.up) + "/s    ↓ " + bytesLabel(flow.down) + "/s"

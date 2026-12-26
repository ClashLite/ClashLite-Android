package app.clashlite.vpn

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

internal const val STATS = 7
internal const val EXIT = 8
internal const val SITES = 9
internal const val CONNECTIONS = 10
internal const val DROP = 11
internal const val CANCEL_CHECK = 12
internal const val DNS_LOOKUP = 17
internal const val DNS_CLEAR = 18

internal suspend fun Concord.lookup(input: android.content.ContentValues, payload: android.content.ContentValues) {
    val name = requireNotNull(app.clashlite.demo.routeKey(input.getAsString("host"), false))
    val ipv6 = input.getAsBoolean("ipv6") == true
    val result = call("dns.query", obj("name" to name, "qtype" to if (ipv6) "AAAA" else "A"))
    require(result.getInt("rcode") == 0)
    val rows = result.getJSONArray("answers")
    val addresses = (0 until rows.length()).mapNotNull { i ->
        val row = rows.getJSONObject(i)
        if (row.optInt("rtype") != (if (ipv6) 28 else 1)) return@mapNotNull null
        row.optString("data").takeIf { it.matches(Regex("[a-fA-F0-9:.]{2,45}")) }
    }.distinct().take(12)
    payload.put("answers", addresses.joinToString("\n"))
}

internal class Monitor(context: Context, private val core: Concord) {
    private val prefs = context.getSharedPreferences("traffic", Context.MODE_PRIVATE)
    private val counter = Counter(prefs.all.mapNotNull { (key, value) ->
        key.toLongOrNull()?.let { it to (value as Long) }
    }.toMap())
    private var flushed = counter.daily.toMap()
    private var lastWrite = SystemClock.elapsedRealtime()
    private val mutex = Mutex()
    private var timer: Job? = null
    private val power = context.getSystemService(android.os.PowerManager::class.java)
    @Volatile private var lastFlow = Flow(0,0,-1)
    @Volatile private var active = false

    private fun save() {
        if (flushed == counter.daily) return
        val edit = prefs.edit()
        (flushed.keys - counter.daily.keys).forEach { edit.remove(it.toString()) }
        counter.daily.forEach { (date, bytes) -> if (flushed[date] != bytes) edit.putLong(date.toString(),bytes) }
        if (edit.commit()) flushed = counter.daily.toMap()
        lastWrite = SystemClock.elapsedRealtime()
    }

    fun rates() = lastFlow

    suspend fun start(scope: CoroutineScope, changed: () -> Boolean) {
        mutex.withLock {
            core.call("traffic.reset")
            counter.begin(0)
            lastFlow = Flow(0,0,-1)
            active = true
        }
        timer = scope.launch {
            var lastPublished = Flow(0,0,-1)
            while (isActive) {
                delay(if (power?.isInteractive == false) 10000L else 1000L)
                runCatching {
                    val old = lastPublished
                    val current = mutex.withLock {
                        if (active) sample(false)
                        lastFlow
                    }
                    if (old.up != current.up || old.down != current.down) {
                        if (changed()) lastPublished = current
                    }
                }
            }
        }
    }

    suspend fun finish() {
        timer?.cancelAndJoin()
        timer = null
        mutex.withLock {
            try { if (active) sample(true) }
            finally { active = false; save() }
        }
    }

    private suspend fun sample(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now / 1000 == lastFlow.second) return
        val snap = core.snapshot("traffic.watch")
        val total = snap.getLong("totalUp") + snap.getLong("totalDown")
        counter.record(LocalDate.now(), total)
        lastFlow = Flow(snap.getLong("up"), snap.getLong("down"), now / 1000)
        if (now - lastWrite >= 30000) save()
    }

    suspend fun snapshot(): Bundle = mutex.withLock {
        if (active) sample(false)
        val totals = counter.summary(LocalDate.now())
        Bundle().apply {
            putLong("month", totals.month)
            putLongArray("days", totals.days.toLongArray())
            if (active) {
                putLong("second",lastFlow.second)
                putLong("up", lastFlow.up)
                putLong("down",lastFlow.down)
            }
        }
    }
}

internal suspend fun Concord.measure(action: Int, direct: Boolean, args: Bundle, payload: android.content.ContentValues): Bundle {
    val proxy = if (direct) "DIRECT" else GROUP
    val result = Bundle()
    when (action) {
        DNS_CLEAR -> call("dns.clearCache")
        EXIT -> {
            val data = call("probe.outboundIp", obj("proxy" to proxy,
                "urls" to JSONArray().put(EXIT_URL),"timeout" to 7000))
            val info = parseExit(data.getString("body"))
            payload.put("ip",info.ip)
            payload.put("country",info.country)
            payload.put("city",info.city)
            result.putInt("risk",info.risk)
            result.putInt("kind",info.kind)
        }
        SITES -> coroutineScope {
            val sites = listOf("https://github.com/","https://www.youtube.com/generate_204","https://www.bilibili.com/")
            result.putIntArray("delays",sites.map { url ->
                async {
                    try { call("delay.test",obj("proxy" to proxy,"url" to url,"timeout" to 6000)).getInt("value") }
                    catch (_: Exception) { currentCoroutineContext().ensureActive(); 0 }
                }
            }.awaitAll().toIntArray())
        }
        DROP -> {
            val id = args.getLong("id",-1)
            call("connection.close",if (id == -1L) obj("all" to true) else obj("ids" to JSONArray().put(id)))
        }
        CONNECTIONS -> {
            val rows = snapshot("connection.watch").getJSONArray("connections")
            val out = JSONArray()
            result.putInt("total", rows.length())
            result.putLong("sample", SystemClock.elapsedRealtime())
            // 限制 Binder 消息体积，敏感字段仅在打开连接页期间短暂驻留。
            var budget = 160_000
            for (i in 0 until minOf(rows.length(), 512)) {
                val row = rows.getJSONObject(i)
                fun field(key: String, max: Int = 128) =
                    if (row.isNull(key)) "" else row.optString(key).take(max)
                val host = field("host",255).ifBlank { field("sniffHost",255) }.ifBlank { field("destinationIp") }.ifBlank { "—" }
                val chain = row.optJSONArray("chains") ?: JSONArray()
                val hops = List(minOf(chain.length(),32)) { chain.optString(it).take(80) }
                val src = field("sourceIp").let { if (':' in it) "[$it]" else it }
                val rule = listOf(field("rule",64),field("rulePayload",255)).filter { it.isNotBlank() }.joinToString(" · ")
                val entry = JSONArray().put(row.getLong("id")).put(host)
                    .put(field("network",10)).put(hops.firstOrNull().orEmpty())
                    .put(row.getLong("download")).put(row.getLong("upload"))
                    .put(rule).put(field("process")).put(row.optInt("destinationPort")).put(field("dnsMode",24))
                    .put(field("destinationIp")).put("$src:" + row.optInt("sourcePort"))
                    .put(listOf(field("inboundType"),field("inboundName")).filter { it.isNotBlank() }.joinToString(" · "))
                    .put(field("processPath",256)).put(JSONArray(hops.map { sourceLabels[it] ?: it })).put(row.optLong("start"))
                budget -= entry.toString().length + 1
                if (budget < 0) break
                out.put(entry)
            }
            payload.put("rows",out.toString())
        }
    }
    return result
}

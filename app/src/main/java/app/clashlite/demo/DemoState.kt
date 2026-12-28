package app.clashlite.demo

import android.content.SharedPreferences
import app.clashlite.R
import app.clashlite.vpn.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// 节点展示字段与密文分开保存。仅 VPN 进程为运行配置解密节点参数。
class DemoState(private val prefs: SharedPreferences,
                private val schedule: (List<Profile>) -> Unit = {}) {
    internal val appUpdates by lazy { AppUpdates(prefs) }
    var profiles by mutableStateOf(readProfiles(prefs.getString("samples", null)))
        private set
    private var current by mutableIntStateOf(prefs.getInt("current", 1))
    val profile get() = profiles.find { it.id == current } ?: profiles.firstOrNull()
    val node get() = profile?.let { it.directory[it.exit] }
    init { if (profiles.none { it.id == current }) current = profiles.firstOrNull()?.id ?: -1 }
    var mode by mutableIntStateOf(prefs.getInt("mode", 0))
        private set
    internal var options by mutableStateOf(NetworkOptions.read(prefs))
        private set
    internal fun updateOptions(value: NetworkOptions) {
        if (busy || running) return warn(R.string.stop_before_change)
        options = value
        value.save(prefs)
    }
    var start by mutableLongStateOf(Long.MIN_VALUE)
    internal var lanSecret by mutableStateOf<String?>(null)
    internal var lanNetwork by mutableStateOf<LanNetwork?>(null)
    internal var sharing by mutableStateOf(false)
    internal var stopSharing: () -> Unit = {}
    var synced by mutableStateOf(false)
    internal var startupFailure by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
    var toggle: () -> Unit = {}
    var chooseNode: (Int) -> Unit = {}
    internal var chooseSource: (Int, Int) -> Unit = { _, _ -> }
    internal var liveSelectors by mutableIntStateOf(0)

    internal fun confirmSources(choices: IntArray) {
        val p = profile ?: return
        val data = p.subscription ?: return
        if (choices.size != data.selectors.size) return
        val updated = data.selectors.mapIndexed { index, group ->
            val option = choices[index]
            if (option !in 0..group.members.size) return
            group.copy(chosen = group.members.getOrNull(option - 1))
        }
        if (updated != data.selectors) save(p.copy(subscription = data.copy(selectors = updated)), confirmed = true)
    }
    internal var probeNode: (Int) -> Unit = {}
    internal var probingIndex by mutableStateOf<Int?>(null)
    var probe: () -> Unit = {}
    var warn: (Int) -> Unit = {}
    val running get() = start != Long.MIN_VALUE
    var round by mutableIntStateOf(0)
    var testing by mutableStateOf(false)
    var hidden by mutableStateOf(prefs.getBoolean("hidden", false))
    internal var protection by mutableStateOf(Protection())
    data class LogEvent(val label: Int, val level: Int, val id: Long, val time: Long)
    private val appLogKey = "diagnostic.app.events"
    private val coreLogKey = "diagnostic.core.events"
    val events = mutableStateListOf<LogEvent>().apply { addAll(readLogs(prefs, appLogKey)) }
    internal var exitRequested by mutableStateOf(false)
    internal var exitInfo by mutableStateOf<ExitInfo?>(null)
    internal var totals by mutableStateOf(Totals())
    internal var flows by mutableStateOf<List<Flow>>(emptyList())
    internal var siteDelays by mutableStateOf<IntArray?>(null)
    internal var dnsResults by mutableStateOf<List<String>?>(null)
    internal var resolve: (String, Boolean) -> Unit = { _, _ -> }
    internal var checking by mutableIntStateOf(0)
    internal var measure: (Int, Long) -> Unit = { _, _ -> }
    internal var showLogs by mutableStateOf(false)
    internal var showRates by mutableStateOf(false)
    internal var showConnections by mutableStateOf(false)
    internal var connectionCount by mutableIntStateOf(0)
    internal var connectionSample = 0L
    internal var connections by mutableStateOf<List<LiveConnection>>(emptyList())
    internal fun clearSession(keepTraffic: Boolean = false) {
        exitRequested = false
        exitInfo = null
        siteDelays = null
        dnsResults = null
        if (!keepTraffic) flows = emptyList()
        checking = 0
        connections = emptyList()
        connectionCount = 0
        connectionSample = 0
    }
    val coreEvents = mutableStateListOf<LogEvent>().apply { addAll(readLogs(prefs, coreLogKey)) }
    fun toggleService() = toggle()

    fun recordDelays(p: Profile, values: IntArray) {
        val data = p.subscription ?: return
        if (values.size != data.entries.size) return
        p.pool?.takeIf { it.kind == CHAIN }?.let { group ->
            val updated = p.withPool(group.copy(measured = values[p.exit]))
            profiles = profiles.map { if (it.id == p.id) updated else it }
            return
        }
        val measured = data.entries.mapIndexed { index, node ->
            if (values[index] < 0) node else node.copy(latency = values[index])
        }
        profiles = profiles.map { if (it.id == p.id) it.copy(subscription = data.copy(entries = measured)) else it }
    }

    // 只保存预定义资源和时间，不记录用户输入、原始异常、地址或订阅名。
    private var logSerial = maxOf(events.maxOfOrNull { it.id } ?: 0L, coreEvents.maxOfOrNull { it.id } ?: 0L)
    private fun readLogs(prefs: SharedPreferences, key: String): List<LogEvent> {
        val rows = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrNull() ?: return emptyList()
        val result = ArrayList<LogEvent>(minOf(rows.length(), 500))
        for (i in 0 until minOf(rows.length(), 500)) {
            val row = rows.optJSONObject(i) ?: continue
            val label = row.optInt("label", 0)
            val level = row.optInt("level", -1)
            val id = row.optLong("id", 0L)
            val time = row.optLong("time", 0L)
            if (label > 0 && level in 0..3 && id > 0L && time > 0L) result.add(LogEvent(label, level, id, time))
        }
        return result
    }
    private fun saveLogs(prefs: SharedPreferences, key: String, list: List<LogEvent>) {
        val rows = JSONArray()
        list.take(500).forEach { row ->
            rows.put(JSONObject().apply {
                put("label", row.label); put("level", row.level); put("id", row.id); put("time", row.time)
            })
        }
        prefs.edit().putString(key, rows.toString()).apply()
    }
    fun log(label: Int, success: Boolean = true, core: Boolean = false,
            level: Int = if (success) 1 else if (label == R.string.core_error) 3 else 2,
            time: Long = System.currentTimeMillis()) {
        val list = if (core) coreEvents else events
        list.add(0, LogEvent(label, level, ++logSerial, time))
        if (list.size > 500) list.removeAt(list.lastIndex)
        // 高频内核 INFO 事件按批次落盘，警告和错误立即落盘，避免日志本身阻塞 UI。
        if (level >= 2 || logSerial % 8L == 0L) saveLogs(prefs, if (core) coreLogKey else appLogKey, list)
    }

    internal fun clearLogs(core: Boolean) {
        val list = if (core) coreEvents else events
        list.clear()
        prefs.edit().remove(if (core) coreLogKey else appLogKey).apply()
    }

    internal var changeMode: (Int) -> Unit = { warn(R.string.core_error) }
    internal var switchingMode by mutableIntStateOf(-1)

    fun setRouteMode(index: Int) {
        if (index !in 0..2 || index == mode || busy) return
        if (running) return changeMode(index)
        confirmMode(index)
    }

    internal fun confirmMode(index: Int) {
        if (index !in 0..2 || index == mode) return
        mode = index
        log(listOf(R.string.rule, R.string.global, R.string.direct)[index])
        prefs.edit().putInt("mode", index).apply()
    }

    fun mask() {
        hidden = !hidden
        prefs.edit().putBoolean("hidden", hidden).apply()
    }

    fun activate(id: Int) {
        if (busy || running) return warn(R.string.stop_before_change)
        current = id
        if (id >= 0) log(R.string.active_profile)
        prefs.edit().putInt("current", id).apply()
    }

    private var serial = maxOf(prefs.getInt("serial", 2), profiles.maxOfOrNull { it.id } ?: 0, 2)
    val nextId get() = serial + 1
    var deleted by mutableStateOf<Profile?>(null)
        private set
    private var deletedIndex = 0
    private var previousActive = false

    fun history(id: Int) = readProfiles(prefs.getString("versions.$id", "[]"))

    fun undo() {
        val value = deleted ?: return
        if (value.matchesName(profiles)) return
        profiles = profiles.toMutableList().apply { add(deletedIndex.coerceAtMost(size), value) }
        if (previousActive || profiles.size == 1) activate(value.id)
        deleted = null
        persist()
    }

    fun reorder(from: Int, to: Int) {
        profiles = profiles.move(from, to)
        persist()
    }

    private val pending = mutableSetOf<Int>()
    suspend fun updateSubscription(id: Int, mayCommit: () -> Boolean = { true },
                                   ask: (suspend (String, String) -> Boolean)? = null): Boolean {
        if ((busy || running) && id == current) return false
        val before = profiles.find { it.id == id && it.source == 0 } ?: return false
        val link = before.subscription?.encryptedLink ?: return false
        if (!pending.add(id)) return false
        try {
            val extra = mutableSetOf<String>()
            var failure = R.string.refresh_failed
            var result: Subscription?
            while (true) {
                try {
                    result = withContext(Dispatchers.IO) { refreshSubscription(link, before.subscription?.grants, extra) { failure = it } }
                    break
                } catch (e: ProviderConsent) {
                    // 只有手动刷新提供授权回调，后台任务不能扩大已记住的站点范围。
                    if (ask == null || extra.size >= MAX_PROVIDER_REQUESTS || !ask(before.name, e.site) ||
                        profiles.none { it.id == id && it.subscription === before.subscription }) {
                        log(R.string.provider_invalid, false)
                        return false
                    }
                    extra.add(e.site)
                }
            }
            if (result == null) {
                log(failure, false)
                return false
            }
            // 网络等待期间用户可能已经删除、恢复或修改该配置。
            val current = profiles.find { it.id == id && it.subscription === before.subscription } ?: return false
            if (!mayCommit() || ((busy || running) && id == this.current)) return false
            val candidate = result
            val next = withContext(Dispatchers.IO) { current.refreshed(candidate, System.currentTimeMillis()) }
            if (next == null) {
                log(R.string.refresh_failed, false)
                return false
            }
            if (!mayCommit() || profiles.none { it === current } || ((busy || running) && id == this.current)) return false
            save(next, true)
            log(R.string.updated)
            return true
        } finally {
            pending.remove(id)
        }
    }

    fun retest() {
        round++
        profile?.let { save(it.retest(round)) }
    }

    fun save(value: Profile, snapshot: Boolean = false, confirmed: Boolean = false) {
        val old = profiles.find { it.id == value.id }
        if (!confirmed && (running || busy) && old != null && old.id == current &&
            (old.active != value.active || old.exit != value.exit || old.path != value.path || old.subscription?.sealedNodes != value.subscription?.sealedNodes))
            return warn(R.string.stop_before_change)
        if (value.matchesName(profiles)) return
        val changes = prefs.edit()
        if (snapshot && old != null && old != value) {
            val revisions = (listOf(old) + history(old.id)).take(5).map { item ->
                item.copy(subscription = item.subscription?.copy(grants = null))
            }
            changes.putString("versions." + old.id, encodeProfiles(revisions))
        }
        if (old == null) log(R.string.import_title) else if (snapshot) log(R.string.saved)
        serial = maxOf(serial, value.id)
        profiles = if (profiles.any { it.id == value.id })
            profiles.map { if (it.id == value.id) value else it }
        else profiles + value
        if (profiles.size == 1 && current != value.id) activate(value.id)
        persist(changes)
    }

    fun remove(value: Profile) {
        if ((busy || running) && value.id == current) return warn(R.string.stop_before_change)
        deleted?.let { prefs.edit().remove("versions." + it.id).apply() }
        log(R.string.removed)
        deleted = value
        deletedIndex = profiles.indexOfFirst { it.id == value.id }
        previousActive = value.id == current
        profiles = profiles.filterNot { it.id == value.id }
        if (current == value.id) activate(profiles.firstOrNull()?.id ?: -1)
        persist()
    }

    internal fun restoreCopies(items: List<Profile>): Boolean {
        if (busy || running || items.isEmpty() || items.any { !it.consistent() }) return false
        val names = profiles.map { it.name.lowercase() }.toMutableSet()
        val copies = items.mapIndexed { i, p ->
            var name = p.name
            var number = 2
            while (!names.add(name.lowercase())) {
                val suffix = " (${number++})"
                name = p.name.take(40 - suffix.length) + suffix
            }
            p.copy(id = serial + i + 1,name = name)
        }
        if (profiles.isEmpty()) current = copies.first().id
        serial = copies.last().id
        profiles = profiles + copies
        persist()
        log(R.string.restore_done)
        return true
    }

    private fun persist(edit: SharedPreferences.Editor = prefs.edit()) {
        edit.putString("samples", encodeProfiles(profiles)).putInt("serial", serial).putInt("current", current).apply()
        schedule(profiles)
    }
}

internal fun encodeProfiles(profiles: List<Profile>): String {
    val array = JSONArray()
    profiles.forEach { p ->
        array.put(JSONObject().apply {
            put("id", p.id)
            put("name", p.name)
            put("source", p.source)
            put("node", p.node)
            put("stars", JSONArray(p.favorites))
            put("preset", p.preset)
            put("preferSmart", p.preferSmart)
            put("smartApps", p.smartApps)
            put("smartDns", p.smartDns)
            put("overrides", JSONObject(p.overrides))
            put("routeOrder", JSONArray(p.routeOrder))
            put("ruleSets", p.ruleSets.encodeSets())
            put("interval", p.interval)
            put("updated", p.updated)
            put("dns", p.dns)
            put("auto", p.autoRules)
            put("routes", JSONObject(p.routes))
            put("inventory", JSONArray(p.inventory))
            put("proxy", p.proxy)
            put("active", p.active)
            put("verified", p.verified)
            put("detected", p.detected)
            p.subscription?.let { data ->
                put("entries", JSONArray(data.entries.map { n ->
                    JSONArray().put(n.name).put(n.protocol).put(n.udp)
                }))
                put("sealed", data.encryptedLink)
                put("payload", data.sealedNodes)
                put("grants", data.grants)
                put("selectors", JSONArray(data.selectors.map { group ->
                    JSONObject().put("name", group.name).put("members", JSONArray(group.members))
                        .put("chosen", group.chosen)
                }))
                data.usage?.let { u ->
                    put("usage", JSONArray().put(u.upload).put(u.download).put(u.total).put(u.expire ?: 0L))
                }
            }
            put("groups", JSONArray(p.groups.map { g ->
                JSONObject().put("id", g.id).put("name", g.name).put("kind", g.kind)
                    .put("members", JSONArray(g.members)).put("selected", g.selected)
                    .put("entry", g.entry).put("seconds", g.seconds).put("periodic",g.periodic)
            }))
        })
    }
    return array.toString()
}

private fun JSONArray.ints() = List(length()) { getInt(it) }

internal fun readProfiles(raw: String?, onlyId: Int? = null): List<Profile> {
    val saved = raw ?: return emptyList()
    val data = JSONArray(saved)
    return (0 until data.length()).mapNotNull { i ->
        val obj = data.getJSONObject(i)
        if (onlyId != null && obj.getInt("id") != onlyId) return@mapNotNull null
        val stars = obj.getJSONArray("stars")
        val routes = obj.getJSONObject("routes")
        Profile(obj.getInt("id"), obj.getString("name"), obj.getInt("source"), obj.getInt("node"),
            List(stars.length()) { stars.getInt(it) }.toSet(), obj.getInt("preset"), obj.getInt("interval"),
            obj.getLong("updated"), obj.getString("dns"), obj.getBoolean("auto"),
            routes.keys().asSequence().associateWith { routes.getInt(it) },
            groups = obj.optJSONArray("groups")?.let { list ->
                List(list.length()) { index ->
                    val g = list.getJSONObject(index)
                    Pool(g.getInt("id"), g.getString("name"), g.getInt("kind"), g.getJSONArray("members").ints(),
                        g.getInt("selected"), g.getBoolean("entry"), g.getInt("seconds"), periodic = g.optBoolean("periodic",false))
                }
            }.orEmpty(), active = obj.optInt("active"), proxy = obj.optInt("proxy", 1),
            ruleSets = obj.optJSONArray("ruleSets")?.readSets().orEmpty(),
            routeOrder = obj.optJSONArray("routeOrder")?.let { keys -> List(keys.length()) { keys.getString(it) } }.orEmpty(),
            preferSmart = obj.optBoolean("preferSmart", true),
            smartApps = obj.optBoolean("smartApps", obj.optInt("preset") == 0),
            smartDns = obj.optBoolean("smartDns"),
            overrides = obj.optJSONObject("overrides")?.let { values ->
                values.keys().asSequence().associateWith { values.getInt(it) }
            }.orEmpty(),
            inventory = obj.optJSONArray("inventory")?.ints() ?: Profile(obj.getInt("id"), "").nodes,
            verified = obj.optLong("verified"), detected = obj.optInt("detected"),
            subscription = obj.optJSONArray("entries")?.let { list ->
                val entries = List(list.length()) { j ->
                    val n = list.getJSONArray(j)
                    importedNode(n.getString(0), n.getString(1), n.getBoolean(2))
                }
                val usage = obj.optJSONArray("usage")?.let {
                    Usage(it.getLong(0), it.getLong(1), it.getLong(2), it.getLong(3).takeIf { t -> t > 0 })
                }
                Subscription(entries, usage, obj.optString("sealed").takeIf { it.isNotBlank() },
                    obj.optString("payload").takeIf { it.isNotBlank() }
                        ?: obj.optString("sealed").takeIf { obj.getInt("source") in 2..3 && it.isNotBlank() },
                    obj.optString("grants").takeIf { it.isNotBlank() },
                    obj.optJSONArray("selectors")?.let { definitions ->
                        List(definitions.length()) { index ->
                            val group = definitions.getJSONObject(index)
                            val items = group.getJSONArray("members")
                            val members = List(items.length()) { items.getString(it) }
                            Selector(group.getString("name"), members, group.optString("chosen").takeIf { it in members })
                        }
                    }.orEmpty())
            })
    }.filter { it.subscription != null }
}

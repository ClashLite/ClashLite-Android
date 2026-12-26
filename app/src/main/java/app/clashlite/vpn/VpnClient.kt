package app.clashlite.vpn

import android.app.Activity
import android.content.*
import android.net.VpnService
import android.os.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.clashlite.R
import app.clashlite.demo.*
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest

internal fun Profile.runtimeId(): String {
    val payload = subscription?.sealedNodes ?: return ""
    return "$id:$active:" + android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest((when (pool?.kind) {
            CHAIN -> "$payload:$path"
            BALANCE -> "$payload:balance:" + pool?.members
            else -> payload
        }).toByteArray()), android.util.Base64.NO_WRAP)
}

@Composable
fun BindVpn(state: DemoState, active: Boolean, home: Boolean, say: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback by rememberUpdatedState(say)
    val client = remember(state) { VpnClient(context, state, scope) { feedback(context.getString(it)) } }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) client.command(CONNECT)
        else feedback(context.getString(R.string.vpn_denied))
    }
    fun connect() {
        if (state.running || state.busy) return
        runCatching {
            val intent = VpnService.prepare(context)
            if (intent == null) client.command(CONNECT) else consent.launch(intent)
        }.onFailure { state.startupFailure = R.string.vpn_denied }
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // 即使用户拒绝通知，仍可从应用中管理连接。
        connect()
    }
    LaunchedEffect(active) { if (active) client.refreshStatus() }
    LaunchedEffect(active, home, state.synced, state.running, state.showConnections, state.showRates) {
        if (!active || !state.synced) return@LaunchedEffect
        do {
            if (home || state.showRates || !state.running) client.measure(STATS, -1)
            if (state.showConnections && state.running) client.measure(CONNECTIONS, -1)
            delay(1000)
        } while (state.running && (home || state.showRates || state.showConnections))
    }
    LaunchedEffect(active, state.synced, state.running, state.showLogs) {
        if (active && state.synced && state.running && state.showLogs) {
            try {
                while (isActive) {
                    client.measure(LOGS, 1)
                    delay(1000)
                }
            } finally { client.stopLogs() }
        }
    }
    DisposableEffect(client) {
        state.measure = client::measure
        state.resolve = client::resolve
        state.toggle = {
            when {
                state.running && state.protection.managed -> openVpnSettings(context) {
                    feedback(context.getString(R.string.vpn_settings_missing))
                }
                state.running -> client.command(STOP)
                state.profile?.subscription?.sealedNodes == null -> feedback(context.getString(R.string.need_profile))
                else -> {
                    val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                    if (Build.VERSION.SDK_INT >= 33 && !prefs.getBoolean("askedNotifications", false) &&
                        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        prefs.edit().putBoolean("askedNotifications", true).apply()
                        notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else connect()
                }
            }
        }
        state.stopSharing = client::stopSharing
        state.chooseSource = client::selectSource
        state.changeMode = client::switchMode
        state.chooseNode = { index ->
            if (state.running) client.command(SWITCH,index)
            else state.profile?.let { state.save(it.choose(index)); feedback(context.getString(R.string.selected)) }
        }
        state.probeNode = { index -> client.command(if (state.testing) CANCEL else PING, index) }
        state.probe = { client.command(if (state.testing) CANCEL else PING) }
        state.warn = { feedback(context.getString(it)) }
        client.bind()
        onDispose {
            client.dispose()
            state.synced = false
            state.busy = false
            state.testing = false; state.probingIndex = null
            state.toggle = {}
            state.measure = { _, _ -> }
            state.resolve = { _, _ -> }
            state.chooseNode = {}
            state.stopSharing = {}
            state.chooseSource = { _, _ -> }
            state.changeMode = {}
            state.switchingMode = -1
            state.liveSelectors = 0
            state.probeNode = {}
            state.probe = {}
            state.warn = {}
        }
    }
}

private class VpnClient(
    val context: Context, val state: DemoState, val scope: CoroutineScope, val notify: (Int) -> Unit
): ServiceConnection {
    private var service: Messenger? = null
    private var bound = false
    private var ready = false
    private var pending = 0
    private var manualExit = false
    private var file: File? = null
    private val control = Intent(context,TunnelService::class.java).setAction(CONTROL)
    private val replies = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (!bound || msg.sendingUid != android.os.Process.myUid()) return
            val result = msg.data
            if (msg.what == CONNECT && !result.getBoolean("ok")) {
                state.startupFailure = result.getInt("failure",R.string.start_handoff)
                state.log(state.startupFailure,false,core = true,level = 3)
            }
            if (msg.what == LAN_OFF) {
                if (result.getLong("since") == state.start) {
                    state.sharing = false
                    state.lanSecret = null
                    state.lanNetwork = null
                    notify(R.string.lan_closed)
                }
                return
            }
            if (msg.what == LOGS) {
                if (state.showLogs && state.running && result.getLong("since") == state.start) {
                    val labels = listOf(R.string.log_dns, R.string.timeout, R.string.log_tls, R.string.log_tcp,
                        R.string.log_udp, R.string.log_tun, R.string.core_log)
                    val times = result.getLongArray("times")
                    result.getIntArray("items")?.forEachIndexed { index,code ->
                        val time = times?.getOrNull(index)?.takeIf { it > 0 } ?: System.currentTimeMillis()
                        labels.getOrNull(code % 10 - 1)?.let { state.log(it, core = true, level = code / 10,time = time) }
                    }
                }
                return
            }
            if (msg.what in STATS..DROP || msg.what == DNS_LOOKUP || msg.what == DNS_CLEAR) {
                measurement(msg.what,result,msg.obj as? android.content.ContentValues)
                return
            }
            val event = when (msg.what) {
                CONNECT -> R.string.start
                STOP -> R.string.stop
                PING -> R.string.ping
                HEALTH -> R.string.periodic_test
                SWITCH, NODE_CHANGED, SELECT_SOURCE -> R.string.selected
                CANCEL -> R.string.cancel
                else -> null
            }
            if (event != null) {
                val reachable = result.getIntArray("values")?.any { it > 0 } ?: true
                state.log(event, result.getBoolean("ok") && reachable, core = true)
            }
            if (msg.what == HEALTH) {
                val profile = state.profile ?: return
                if (!state.running || result.getLong("since") != state.start ||
                    profile.runtimeId() != result.getString("config")) return
                val values = result.getIntArray("values") ?: return
                state.recordDelays(profile,values)
                val selected = result.getInt("selected")
                if (selected != profile.exit) {
                    state.clearSession()
                    state.profile?.let { state.save(it.confirmSelection(selected), confirmed = true) }
                    notify(R.string.selected)
                }
                return
            }
            state.protection = Protection(
                if (result.containsKey("always")) result.getBoolean("always") else null,
                if (result.containsKey("lockdown")) result.getBoolean("lockdown") else null)
            val wasRunning = state.running
            val previousStart = state.start
            state.start = result.getLong("since", Long.MIN_VALUE)
            if (wasRunning && state.running && previousStart != state.start) state.clearSession()
            if (state.running && msg.what in listOf(STATUS, CONNECT, SET_MODE)) {
                val mode = result.getInt("mode", -1)
                if (mode in 0..2 && mode != state.mode) {
                    state.confirmMode(mode)
                    state.clearSession(keepTraffic = true)
                }
            }
            state.sharing = result.getBoolean("sharing")
            if ((state.running && !state.sharing) || (!state.running && (wasRunning || msg.what == STOP))) {
                state.lanSecret = null
                state.lanNetwork = null
            }
            if (!state.running || msg.what == SWITCH || msg.what == NODE_CHANGED || msg.what == SELECT_SOURCE) state.clearSession()
            if (!state.running) state.liveSelectors = 0
            result.getIntArray("choices")?.let { choices ->
                if (state.running && state.profile?.runtimeId() == result.getString("config")) {
                    state.liveSelectors = choices.size
                    state.confirmSources(choices)
                }
            }
            if (msg.what == STATUS) {
                ready = true
                state.synced = true
                val p = state.profile
                val exit = result.getInt("selected",-1)
                if (state.running && p != null && p.runtimeId() == result.getString("config") &&
                    exit in p.nodes && p.exit != exit) {
                    state.clearSession(keepTraffic = true)
                    state.save(p.confirmSelection(exit), confirmed = true)
                }
            }
            if (msg.what != STATUS && msg.what != NODE_CHANGED) {
                file?.delete()
                file = null
                pending = 0
                state.busy = false
                state.switchingMode = -1
                state.testing = false; state.probingIndex = null
            }
            if (msg.what == SET_MODE) {
                if (!result.getBoolean("ok")) {
                    state.log(R.string.mode_failed,false)
                    return notify(R.string.mode_failed)
                }
                return notify(listOf(R.string.mode_rule_live,R.string.mode_global_live,R.string.mode_direct_live)[state.mode])
            }
            if (!result.getBoolean("ok") && msg.what == CONNECT) return
            if (!result.getBoolean("ok")) return notify(
                if (result.getBoolean("policyError")) R.string.policy_error else R.string.core_error)
            val p = state.profile
            when (msg.what) {
                SELECT_SOURCE -> notify(R.string.selected)
                CONNECT -> notify(R.string.started)
                STOP -> notify(R.string.stopped)
                SWITCH, NODE_CHANGED -> {
                    if (p != null && p.runtimeId() == result.getString("config"))
                        state.save(p.confirmSelection(result.getInt("selected")), confirmed = true)
                    notify(R.string.selected)
                }
                PING -> {
                    val values = result.getIntArray("values") ?: return
                    if (p != null && p.runtimeId() == result.getString("tested")) {
                        state.recordDelays(p,values)
                        // 单测一个节点只写延迟，不能用不完整的测速结果触发自动切换。
                        if (result.getBoolean("single")) {
                            return notify(if (values.any { it > 0 }) R.string.tested else R.string.timeout)
                        }
                        val group = p.pool
                        val next = group?.afterProbe(values) ?: p.exit
                        when {
                            values.none { it > 0 } -> notify(R.string.no_reachable)
                            next == p.exit -> notify(R.string.tested)
                            state.running -> command(SWITCH, next)
                            else -> {
                                state.profile?.let { state.save(it.confirmSelection(next)) }
                                notify(R.string.selected)
                            }
                        }
                    }
                }
            }
        }
    })

    fun resolve(name: String, ipv6: Boolean) {
        if (!ready || !state.running) return notify(R.string.connect_first)
        val host = routeKey(name, false) ?: return notify(R.string.check_fail)
        state.checking = DNS_LOOKUP
        state.dnsResults = null
        runCatching {
            val msg = Message.obtain(null, DNS_LOOKUP)
            msg.replyTo = replies
            msg.obj = ContentValues().apply { put("host", host); put("ipv6", ipv6) }
            requireNotNull(service).send(msg)
        }.onFailure { state.checking = 0; notify(R.string.probe_failed) }
    }

    fun measure(action: Int, id: Long) {
        if (!ready || (action != STATS && !state.running)) return notify(R.string.connect_first)
        if (action == SITES || action == EXIT) {
            state.checking = action
            if (action == SITES) state.siteDelays = null else {
                manualExit = id == MANUAL_EXIT
                state.exitRequested = true
            }
        }
        if (action == CANCEL_CHECK) state.checking = 0
        runCatching { send(action, Bundle().apply { putLong("id",id); putLong("since",state.start) }) }.onFailure {
            if (state.checking == action || action == CANCEL_CHECK) state.checking = 0
            if (action == EXIT && manualExit) notify(R.string.no_exit)
            else if (action in listOf(SITES, DROP, DNS_CLEAR)) notify(R.string.probe_failed)
        }
    }

    private fun measurement(action: Int, data: Bundle, payload: android.content.ContentValues?) {
        if (data.getLong("since") != state.start) return
        if (action == SITES || action == EXIT || action == DNS_LOOKUP) {
            if (state.checking != action) return
            state.checking = 0
        }
        val event = when (action) {
            EXIT -> R.string.exit_ip
            SITES -> R.string.sites_test
            DNS_LOOKUP -> R.string.dns_query
            DNS_CLEAR -> R.string.dns_clear
            DROP -> R.string.disconnect
            else -> null
        }
        if (event != null) state.log(event, data.getBoolean("ok"), core = true)
        if (!data.getBoolean("ok")) {
            when (action) {
                EXIT -> if (manualExit) notify(R.string.no_exit)
                STATS, CONNECTIONS -> Unit
                else -> notify(R.string.probe_failed)
            }
            return
        }
        when (action) {
            STATS -> {
                val days = data.getLongArray("days")?.takeIf { it.size == 30 }?.toList() ?: return
                state.totals = Totals(days.first(),data.getLong("month"),days)
                if (state.running && data.containsKey("second")) {
                    val next = Flow(data.getLong("up"),data.getLong("down"),data.getLong("second"))
                    if (state.flows.lastOrNull()?.second != next.second)
                        state.flows = state.flows.filter { it.second > next.second - 300 } + next
                }
            }
            EXIT -> state.exitInfo = ExitInfo(payload?.getAsString("ip").orEmpty(),payload?.getAsString("country").orEmpty(),
                payload?.getAsString("city").orEmpty(),data.getInt("risk"),data.getInt("kind"))
            SITES -> state.siteDelays = data.getIntArray("delays")
            DNS_CLEAR -> { state.dnsResults = null; notify(R.string.dns_cleared) }
            DNS_LOOKUP -> {
                val answers = payload?.getAsString("answers").orEmpty().lines().filter { it.isNotBlank() }
                state.dnsResults = answers.ifEmpty { null }
                if (answers.isEmpty()) notify(R.string.no_results)
            }
            DROP -> {
                notify(R.string.flow_closed)
                if (state.showConnections) measure(CONNECTIONS,-1)
            }
            CONNECTIONS -> if (state.showConnections) {
                val sample = data.getLong("sample")
                val delta = sample - state.connectionSample
                if (delta <= 0) return
                val previous = state.connections.associateBy { it.id }
                val rows = org.json.JSONArray(payload?.getAsString("rows") ?: return)
                state.connectionCount = data.getInt("total")
                state.connectionSample = sample
                state.connections = List(rows.length()) { i ->
                    val r = rows.getJSONArray(i)
                    val id = r.getLong(0)
                    val start = r.getLong(15)
                    val old = previous[id]?.takeIf { it.start == start && delta in 100L..5000L }
                    fun rate(value: Long, last: Long?): Long? =
                        if (last == null || value < last) null else ((value - last) * 1000.0 / delta).toLong()
                    val chain = r.getJSONArray(14)
                    LiveConnection(id,r.getString(1),r.getString(2),r.getString(3),r.getLong(4),r.getLong(5),
                        r.optString(6), r.optString(7), r.optInt(8), r.optString(9), r.optString(10),
                        r.optString(11),r.optString(12),r.optString(13),List(chain.length()) { chain.getString(it) },start,
                        rate(r.getLong(4),old?.down),rate(r.getLong(5),old?.up))
                }
            }
        }
    }

    fun refreshStatus() {
        if (ready) runCatching { send(STATUS, Bundle()) }.onFailure { fail() }
    }
    fun bind() {
        bound = context.bindService(control,this,Context.BIND_AUTO_CREATE)
    }
    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        service = Messenger(binder)
        runCatching { send(STATUS,Bundle()) }.onFailure { fail() }
    }
    override fun onServiceDisconnected(name: ComponentName) {
        service = null
        ready = false
        state.synced = false
        state.protection = Protection()
        state.sharing = false
        state.lanSecret = null
        state.lanNetwork = null
        state.start = Long.MIN_VALUE
        state.clearSession()
        fail()
    }
    private fun fail(reason: Int = R.string.core_error) {
        if (pending == CONNECT) state.startupFailure = reason
        pending = 0
        file?.delete()
        state.busy = false
        state.switchingMode = -1
        state.testing = false; state.probingIndex = null
        state.log(reason, false, core = true,level = 3)
        notify(reason)
    }
    private fun send(action: Int, data: Bundle) {
        val msg = Message.obtain(null,action)
        msg.replyTo = replies
        msg.data = data
        requireNotNull(service).send(msg)
    }

    fun stopSharing() {
        runCatching { send(LAN_OFF, Bundle().apply { putLong("since", state.start) }) }
            .onFailure { notify(R.string.core_error) }
    }

    fun switchMode(index: Int) {
        val p = state.profile ?: return notify(R.string.need_profile)
        if (!ready || !state.running || pending != 0) return notify(R.string.mode_failed)
        pending = SET_MODE
        state.switchingMode = index
        state.busy = true
        state.checking = 0
        runCatching {
            send(SET_MODE, Bundle().apply {
                putString("config",p.runtimeId())
                putLong("since",state.start)
                putInt("mode",index)
            })
        }.onFailure { fail() }
    }

    fun selectSource(group: Int, member: Int) {
        val profile = state.profile ?: return
        if (!ready || !state.running || pending != 0 || group !in 0 until state.liveSelectors)
            return notify(R.string.stop_before_change)
        pending = SELECT_SOURCE
        state.busy = true
        state.checking = 0
        runCatching {
            send(SELECT_SOURCE, Bundle().apply {
                putString("config", profile.runtimeId())
                putLong("since", state.start)
                putInt("group", group)
                putInt("member", member)
            })
        }.onFailure { fail() }
    }

    fun command(action: Int, index: Int? = null) {
        if (!ready) return notify(R.string.start_service)
        if (pending != 0 && action != CANCEL && action != STOP) return
        val p = state.profile
        val sealed = p?.subscription?.sealedNodes
        if (action != STOP && action != CANCEL) {
            if (sealed == null) return notify(R.string.need_profile)
        }
        pending = action
        state.checking = 0
        state.busy = true
        state.testing = action == PING
        state.probingIndex = index.takeIf { action == PING }
        if (action == CONNECT) state.startupFailure = 0
        scope.launch {
            var reason = if (action == CONNECT) R.string.start_handoff else R.string.core_error
            try {
                val data = if (p != null && sealed != null && action != STOP && action != CANCEL) {
                    val mode = state.mode
                    val request = p.connectionData(mode, if (action == SWITCH) index ?: p.exit else p.exit)
                    state.options.write(request)
                    if (action == PING && index != null) {
                        require(index in p.nodes && (p.pool?.kind != CHAIN || index == p.exit))
                        request.putIntArray("indices", intArrayOf(index))
                        request.putBoolean("single", true)
                    }
                    if (!state.running) {
                        val lan = state.lanSecret?.takeIf { action == CONNECT }
                        val address = state.lanNetwork
                        val temp = withContext(Dispatchers.IO) {
                            val secret = lan?.let {
                                val network = requireNotNull(address)
                                LinkVault.seal(network.address + "|" + LinkVault.open(it) + "|" + network.handle)
                            }.orEmpty()
                            p.writeHandoff(context, request, action == CONNECT, secret)
                        }
                        if (pending != action) { temp.delete(); return@launch }
                        file = temp
                    }
                    request
                } else Bundle()
                if (action == CONNECT) {
                    reason = R.string.start_service
                    check(service != null)
                    context.startForegroundService(Intent(context,TunnelService::class.java).setAction(START_PROFILE).putExtras(data))
                } else send(action,data)
            } catch (_: Exception) { fail(reason) }
        }
    }
    fun stopLogs() {
        if (bound) runCatching { send(LOGS, Bundle()) }
    }
    fun dispose() {
        if (bound) {
            if (state.testing) runCatching { send(CANCEL,Bundle()) }
            context.unbindService(this)
        }
        bound = false
    }
}

internal const val MANUAL_EXIT = 1L

package app.clashlite.vpn

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.*
import app.clashlite.R
import app.clashlite.demo.LinkVault
import app.clashlite.demo.bounded
import app.clashlite.demo.afterProbe
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

internal val routeModes = listOf("rule", "global", "direct")
internal const val SET_MODE = 20
internal const val STATUS = 1
internal const val LOGS = 15
internal const val SELECT_SOURCE = 16
internal const val LAN_OFF = 19
internal const val HEALTH = 14
internal const val CONNECT = 2
internal const val STOP = 3
internal const val SWITCH = 4
internal const val PING = 5
internal const val CANCEL = 6
internal const val CONTROL = "app.clashlite.CONTROL"
internal const val DISCONNECT = "app.clashlite.DISCONNECT"

class TunnelService : VpnService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Android 可以在旧服务清理期间重新创建服务。跨实例串行交接进程内唯一的内核。
    private companion object { val lock = Mutex() }
    private val core by lazy { Concord(this) }
    private val monitor by lazy { Monitor(this, core) }
    private var checks: Job? = null
    @Volatile private var liveMode = 0
    private val direct get() = liveMode == 2
    private var options = NetworkOptions()
    private var healthSize = 0
    private var healthInterval = 0
    private var healthStrategy = 0
    @Volatile private var since = Long.MIN_VALUE
    private var systemStart = false
    private fun protection(): Protection {
        if (Build.VERSION.SDK_INT >= 29) return runCatching {
            Protection(isAlwaysOn, isLockdownEnabled)
        }.getOrDefault(Protection())
        return Protection(if (systemStart && since != Long.MIN_VALUE) true else null)
    }
    private var config = ""
    private var selected = -1
    private var chain: String? = null
    private var members = intArrayOf()
    @Volatile private var session = ""
    @Volatile private var peer: Messenger? = null
    private var probes: Job? = null
    private var unwatchLan: (() -> Unit)? = null

    private fun disableLan(expected: String) {
        if (expected != session) return
        probes?.cancel()
        roundProbe?.cancel()
        scope.launch {
            lock.withLock {
                if (session != expected || unwatchLan == null || since == Long.MIN_VALUE) return@withLock
                val ok = runCatching {
                    core.call("config.patch", obj("allowLan" to false, "mixedPort" to 0, "bindAddress" to "127.0.0.1"))
                    val general = core.call("config.general")
                    check(!general.getBoolean("allowLan") && general.getInt("mixedPort") == 0)
                }.isSuccess
                if (!ok) {
                    shutdown()
                    return@withLock
                }
                unwatchLan?.invoke()
                unwatchLan = null
                reply(peer, LAN_OFF)
            }
        }
    }
    @Volatile private var streamJob: Job? = null
    private var expireLogs: Job? = null

    // 前台每秒续期。UI 进程异常消失时也能停止内核订阅。
    private fun streamLogs(client: Messenger, enabled: Boolean) {
        expireLogs?.cancel()
        if (!enabled || since == Long.MIN_VALUE) {
            streamJob?.cancel()
            return
        }
        val started = since
        val previous = streamJob
        if (previous?.isActive != true) streamJob = scope.launch {
            previous?.join()
            if (since != started) return@launch
            try {
                core.watchLogs { items ->
                    val msg = Message.obtain(null, LOGS)
                    msg.data = Bundle().apply {
                        putLong("since", started)
                        putIntArray("items", items.items)
                        putLongArray("times", items.times)
                    }
                    client.send(msg)
                }
            } catch (_: Exception) {
                // 断开或 UI 退出后取消订阅，下一次前台续期可重建。
            }
        }
        val current = streamJob
        expireLogs = scope.launch { delay(2500); current?.cancel() }
    }
    private val binder by lazy { Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.sendingUid != android.os.Process.myUid()) return
            val client = msg.replyTo ?: return
            peer = client
            val data = msg.data
            val action = msg.what
            if (action == LAN_OFF) {
                if (since == data.getLong("since")) disableLan(session)
                return
            }
            if (action == LOGS) { streamLogs(client, data.getLong("id") == 1L); return }
            if (action == CANCEL_CHECK) { checks?.cancel(); return }
            if (action in STATS..DROP || action == DNS_LOOKUP || action == DNS_CLEAR) {
                val input = msg.obj as? android.content.ContentValues
                if (action == DNS_LOOKUP) checks?.cancel()
                val job = scope.launch {
                    val response = Message.obtain(null,action)
                    val started = since
                    response.data = try {
                        val fields = if (action == STATS) monitor.snapshot() else {
                            check(started != Long.MIN_VALUE)
                            if (action == DROP) check(data.getLong("since") == started)
                            // Ephemeral sensitive fields stay out of saved-state Bundles.
                            val payload = android.content.ContentValues()
                            val info = if (action == DNS_LOOKUP) {
                                core.lookup(requireNotNull(input), payload)
                                Bundle()
                            } else core.measure(action,direct,data,payload)
                            if (payload.size() > 0) response.obj = payload
                            info
                        }
                        fields.apply { putBoolean("ok",true) }
                    } catch (_: Exception) { Bundle() }
                    response.data.putLong("since",started)
                    if (isActive) runCatching { client.send(response) }
                }
                if (action == EXIT || action == SITES || action == DNS_LOOKUP) { checks?.cancel(); checks = job }
                return
            }
            if (action != STATUS) roundProbe?.cancel()
            if (action != STATUS) { probes?.cancel(); checks?.cancel() }
            val job = scope.launch {
                lock.withLock {
                    when (action) {
                        STATUS -> {
                            if (since != Long.MIN_VALUE && quickState.value?.managed != protection().managed)
                                refreshNotification()
                            reply(client,action)
                        }
                        SET_MODE -> switchMode(client, data)
                        SELECT_SOURCE -> {
                            val ok = runCatching {
                                check(since != Long.MIN_VALUE && since == data.getLong("since") &&
                                    config == data.getString("config"))
                                core.selectSource(data.getInt("group", -1), data.getInt("member", -1))
                            }.isSuccess
                            reply(client, action, ok)
                        }
                        CANCEL -> reply(client,action)
                        STOP -> if (since != Long.MIN_VALUE && protection().managed) {
                            refreshNotification()
                            reply(client,action,false)
                        } else shutdown()
                        CONNECT, SWITCH, PING -> execute(client, action, data)
                    }
                }
            }
            if (action == PING) probes = job
        }
    }) }

    override fun onBind(intent: Intent): IBinder? =
        if (intent.action == CONTROL) binder.binder else super.onBind(intent)

    private fun reply(client: Messenger?, action: Int, ok: Boolean = true, values: IntArray? = null, tested: String = "", policyError: Boolean = false, single: Boolean = false, failure: Int = 0) {
        val destination = client ?: peer ?: return
        val status = protection()
        val response = Message.obtain(null, action)
        response.data = Bundle().apply {
            status.always?.let { putBoolean("always", it) }
            status.lockdown?.let { putBoolean("lockdown", it) }
            putLong("since", since)
            if (since != Long.MIN_VALUE) putInt("mode", liveMode)
            putString("config", config)
            putInt("selected", selected)
            putBoolean("sharing", unwatchLan != null)
            if (since != Long.MIN_VALUE && action in listOf(STATUS, CONNECT, SELECT_SOURCE)) {
                putIntArray("choices", core.sourceControls.map { it.current }.toIntArray())
            }
            putBoolean("ok", ok)
            putIntArray("values", values)
            putString("tested",tested)
            putBoolean("single",single)
            putBoolean("policyError",policyError)
            if (failure != 0) putInt("failure", failure)
        }
        runCatching { destination.send(response) }
    }

    // 串行切换，不重新建立 TUN。无法确认回滚时停止会话，避免以未知模式继续转发。
    private suspend fun switchMode(client: Messenger, data: Bundle) {
        val target = data.getInt("mode", -1)
        if (target !in routeModes.indices || since == Long.MIN_VALUE ||
            since != data.getLong("since") || config != data.getString("config")) {
            reply(client, SET_MODE, false)
            return
        }
        val old = liveMode
        if (runCatching { core.patchMode(target) }.isFailure) {
            if (runCatching { core.patchMode(old) }.isFailure) {
                reply(client, SET_MODE, false)
                shutdown()
            } else reply(client, SET_MODE, false)
            return
        }
        liveMode = target
        if ((old == 2) != direct) {
            health?.cancel()
            health = null
            scheduleHealth(healthSize, healthInterval, healthStrategy)
        }
        refreshNotification()
        reply(client, SET_MODE)
    }

    private suspend fun execute(client: Messenger?, action: Int, data: Bundle) {
        val id = data.getString("config").orEmpty()
        val index = data.getInt("index")
        val size = data.getInt("size")
        val active = since != Long.MIN_VALUE
        var stage = R.string.start_handoff
        try {
            require(index in 0 until size && size <= 4096 && id.isNotEmpty())
            if (active) require(id == config && action != CONNECT)
            if (action == SWITCH) {
                check(active && chain == null && balance == null && index in members)
                core.select(tag(index))
                selected = index
                refreshNotification()
            } else if (!active) {
                val starting = action == CONNECT
                options = NetworkOptions.read(data)
                val token = UUID.fromString(data.getString("file")).toString()
                val file = File(cacheDir, "handoff-$token")
                val sealed = try { file.inputStream().use { it.bounded(2 * 1024 * 1024) }.decodeToString() }
                    finally { file.delete() }
                stage = R.string.start_engine
                core.init()
                stage = R.string.start_decrypt
                val parts = sealed.split('\n')
                val dns = parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.let(LinkVault::open).orEmpty()
                // 离线测速直接指定节点，无需加载分流表。
                val initial = if (starting) data.getInt("mode") else 1
                require(initial in routeModes.indices)
                // 所有在线模式共享同一份规则、策略组和 DNS，离线测速保持轻量。
                val mode = if (starting) 0 else 1
                val policy = if (mode == 0 || !parts.getOrNull(2).isNullOrEmpty())
                    decodePolicy(LinkVault.open(parts[2])) else Policy()
                balance = policy.balanceExit(size)
                chain = policy.activeExit(size)
                if (chain != null) require(policy.chains.getValue(policy.activeChain).last() == index)
                stage = R.string.start_config
                val runtime = core.buildConfig(parts.first(), size, mode, dns, policy, this, options)
                if (starting) {
                    runtime.put("mode", routeModes[initial])
                    stage = R.string.vpn_denied
                    check(prepare(this) == null)
                }
                stage = R.string.start_lan
                val lan = if (starting && !systemStart && !packageName.endsWith(".devicecheck"))
                    parts.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { configureLan(runtime, it, options.port) } else null
                if (lan != null) {
                    val expected = session
                    unwatchLan = watchLan(lan) { disableLan(expected) }
                }
                stage = R.string.start_apply
                core.apply(runtime, chain ?: balance ?: tag(index)) { stage = it }
                stage = R.string.start_lan
                if (lan != null) check(wifiNetwork() == lan)
                if (starting) {
                    stage = R.string.start_config
                    val indices = requireNotNull(data.getIntArray("indices"))
                    require(index in indices && indices.all { it in 0 until size } && indices.distinct().size == indices.size)
                    stage = R.string.vpn_denied
                    check(prepare(this) == null)
                    stage = R.string.start_interface
                    val builder = Builder().setSession("ClashLite").setMtu(1500)
                        .addAddress("172.19.0.1", 30).addRoute("0.0.0.0", 0).addDnsServer("172.19.0.2")
                    if (packageName.endsWith(".devicecheck")) {
                        builder.addAllowedApplication(packageName)
                        data.getString("allowedPackage")?.takeIf { it.isNotBlank() }?.let {
                            builder.addAllowedApplication(it)
                        }
                    }
                    else builder.addDisallowedApplication(packageName)
                    if (options.ipv6) builder.addAddress("fdfe:dcba:9876::1",126).addRoute("::",0)
                    if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
                    requireNotNull(builder.establish()).use {
                        stage = R.string.start_tunnel
                        core.tunnel(it,options.ipv6)
                    }
                    liveMode = initial
                    stage = R.string.start_monitor
                    monitor.start(scope) {
                        // 停止时会等待采样协程，避免在这里阻塞等待服务锁。
                        if (lock.tryLock()) {
                            try { if (session.isNotEmpty() && since != Long.MIN_VALUE) refreshNotification(); true }
                            finally { lock.unlock() }
                        } else false
                    }
                    since = SystemClock.elapsedRealtime()
                    config = id
                    selected = index
                    members = indices
                    refreshNotification()
                    healthSize = size
                    healthInterval = data.getInt("period")
                    healthStrategy = data.getInt("strategy")
                    scheduleHealth(size, healthInterval, healthStrategy)
                }
            }
            if (action == PING) {
                val indices = requireNotNull(data.getIntArray("indices"))
                val single = data.getBoolean("single")
                require(!single || indices.size == 1)
                val values = probe(size, indices)
                reply(client, action, values = values, tested = id, single = single)
            } else reply(client, action)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) reply(client,action,false,failure = if (action == CONNECT) stage else 0)
            else throw e
        } catch (e: Throwable) {
            if (packageName.endsWith(".devicecheck")) android.util.Log.e("LiteCheck",
                e.javaClass.simpleName + " " + e.stackTrace.filter { it.className.startsWith("app.clashlite") }.take(5))
            val failure = when {
                e is MissingGeo -> R.string.start_geo
                e is UnsupportedPolicy -> R.string.policy_error
                action == CONNECT -> stage
                else -> 0
            }
            // 调试记录仅含固定阶段、异常类型及代码行号，禁止传入异常消息或订阅内容。
            if (action == CONNECT && applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                val frames = e.stackTrace.filter { it.className.startsWith("app.clashlite.") }
                    .take(5).joinToString(" ") { "${it.fileName}:${it.lineNumber}" }
                android.util.Log.w("LiteStart", "${resources.getResourceEntryName(failure)} ${e.javaClass.simpleName} $frames")
            }
            reply(client, action, false, policyError = e is UnsupportedPolicy, failure = failure)
        } finally {
            if (!active && since == Long.MIN_VALUE) withContext(NonCancellable) {
                val stopped = runCatching { core.stop() }.isSuccess
                if (action == CONNECT) endForeground()
                if (!stopped && action == CONNECT) android.os.Process.killProcess(android.os.Process.myPid())
            }
        }
    }

    private suspend fun probe(size: Int, indices: IntArray): IntArray {
        val values = IntArray(size) { -1 }
        val url = if (packageName.endsWith(".devicecheck")) "http://192.0.2.1:8080/check"
            else probeUrls[options.target]
        for (batch in indices.toList().chunked(6)) {
            coroutineScope {
                batch.forEach { i ->
                    require(i in values.indices)
                    launch {
                        values[i] = try {
                            core.ping(chain ?: tag(i), url, options.timeout).coerceAtLeast(0)
                        } catch (e: Exception) {
                            // 单节点失败不能取消整批，用户取消时仍应立即退出。
                            currentCoroutineContext().ensureActive()
                            0
                        }
                    }
                }
            }
        }
        return values
    }

    @Volatile private var roundProbe: Deferred<IntArray>? = null
    @Volatile private var health: Job? = null
    private fun scheduleHealth(size: Int, interval: Int, strategy: Int) {
        if (direct || chain != null || interval !in 1..86400 || strategy !in 1..3) return
        val started = since
        val group = app.clashlite.demo.Pool(3, GROUP, strategy, members.toList(), selected)
        health = scope.launch {
            var first = true
            while (isActive) {
                delay(if (first && strategy == 1) 1500L else interval * 1000L)
                first = false
                // 让手动操作优先。前台正在测速或切换时跳过这一轮。
                if (!lock.tryLock()) continue
                try {
                    if (started != since) break
                    val round = async { probe(size, members) }
                    roundProbe = round
                    val values = try { round.await() } finally { roundProbe = null }
                    val next = group.copy(selected = selected).afterProbe(values)
                    if (next != selected) {
                        core.select(tag(next))
                        selected = next
                        checks?.cancel()
                        refreshNotification()
                    }
                    peer?.let { reply(it, HEALTH, values = values) }
                } catch (_: CancellationException) {
                    currentCoroutineContext().ensureActive()
                } catch (_: Exception) {
                    peer?.let { reply(it, HEALTH, false) }
                } finally { lock.unlock() }
            }
        }
    }

    private var balance: String? = null
    private fun refreshNotification(failed: Boolean = false) {
        runCatching {
            val notification = vpnNotification(session, members, selected, direct, failed, protection().managed, balance != null, monitor.rates())
            getSystemService(NotificationManager::class.java).notify(VPN_NOTIFICATION, notification)
        }
    }

    private fun endForeground() {
        clearControls()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun clearControls() {
        unwatchLan?.invoke()
        unwatchLan = null
        val state = quickState.value
        if (state?.session == session) quickState.compareAndSet(state, null)
        session = ""
        systemStart = false
        members = intArrayOf()
    }

    private suspend fun shutdown() {
        expireLogs?.cancel()
        streamJob?.cancelAndJoin()
        health?.cancel()
        health = null
        checks?.cancel()
        runCatching { monitor.finish() }
        val success = runCatching { core.stop() }.isSuccess
        since = Long.MIN_VALUE
        config = ""
        selected = -1
        chain = null
        balance = null
        peer?.let { reply(it, STOP, success) }
        endForeground()
        if (!success) android.os.Process.killProcess(android.os.Process.myPid())
    }

    private fun stopTunnel() {
        health?.cancel()
        probes?.cancel()
        scope.launch { lock.withLock { shutdown() } }
    }

    override fun onRevoke() = stopTunnel()
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == DISCONNECT || intent?.action == NEXT_NODE) {
            val requested = intent.data?.lastPathSegment
            // 旧通知不能操作重连后的隧道。
            if (session.isEmpty()) stopSelfResult(startId)
            else if (requested == session) {
                roundProbe?.cancel()
                if (intent.action == DISCONNECT) probes?.cancel()
                scope.launch {
                    lock.withLock {
                        if (session != requested || since == Long.MIN_VALUE) return@withLock
                        if (intent.action == DISCONNECT) {
                            if (protection().managed) refreshNotification() else shutdown()
                        }
                        else {
                            val next = nextMember(members, selected, direct || balance != null) ?: return@withLock
                            checks?.cancel()
                            val success = runCatching { core.select(tag(next)) }.isSuccess
                            if (success) selected = next
                            refreshNotification(!success)
                            peer?.let { reply(it, NODE_CHANGED, success) }
                        }
                    }
                }
            }
        } else {
            if (session.isNotEmpty()) return START_NOT_STICKY
            session = UUID.randomUUID().toString()
            val notification = vpnNotification(session, intArrayOf(), -1, false)
            if (Build.VERSION.SDK_INT >= 34) startForeground(VPN_NOTIFICATION,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(VPN_NOTIFICATION,notification)
            val manual = intent?.action == START_PROFILE
            val caller = if (manual) peer else null
            val requested = session
            scope.launch {
                lock.withLock {
                    if (session != requested) return@withLock
                    systemStart = !manual
                    // 系统拉起时可能没有界面或 Messenger。仅使用已授权、可解锁的当前配置。
                    val data = if (manual) intent?.extras else runCatching {
                        check(prepare(this@TunnelService) == null)
                        check(getSystemService(UserManager::class.java).isUserUnlocked)
                        contentResolver.call(android.net.Uri.parse("content://$packageName.startup"),
                            START_PROFILE, null, null)
                    }.getOrNull()
                    if (data == null) {
                        reply(caller, CONNECT, false)
                        endForeground()
                    } else execute(caller, CONNECT, data)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        health?.cancel()
        probes?.cancel()
        scope.launch {
            lock.withLock {
                since = Long.MIN_VALUE
                runCatching { monitor.finish() }
                streamJob?.cancelAndJoin()
                runCatching { core.stop() }
                core.close()
            }
            scope.cancel()
        }
        clearControls()
        super.onDestroy()
    }
}

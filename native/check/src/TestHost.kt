package app.clashlite.vpn

import android.app.*
import android.content.*
import android.os.*
import android.net.VpnService
import android.util.Log
import app.clashlite.demo.*
import java.net.*
import java.util.*
import java.io.*
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*

class TestHost : Activity(), ServiceConnection {
    val hits = listOf(AtomicInteger(),AtomicInteger())
    val listeners = List(2) { ServerSocket(0,8,InetAddress.getByName("127.0.0.1")) }
    val vpnTest by lazy {
        packageName == "app.clashlite.devicecheck" && (
            (intent.getBooleanExtra("tunnel", false) && Build.FINGERPRINT.startsWith("google/sdk_gphone64_x86_64/emu64xa:")) ||
            intent.getBooleanExtra("approvedDeviceTunnel", false))
    }
    val scope = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    lateinit var service: Messenger
    lateinit var profile: Profile
    val pipe = kotlinx.coroutines.channels.Channel<Message>(16)
    val inbox = Messenger(object: Handler(Looper.getMainLooper()) {
        override fun handleMessage(m: Message) { pipe.trySend(Message.obtain(m)) }
    })
    fun log(s:String) { Log.i("LiteCheck",s) }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        log("begin " + Build.SUPPORTED_ABIS.first() + " tunnel=" + vpnTest)
        listeners.forEachIndexed { i, s ->
            scope.launch {
                while(!s.isClosed) {
                    val socket=runCatching { s.accept() }.getOrNull() ?: break
                    launch { runCatching { socket.use {
                        it.soTimeout=8000
                        val reader=it.getInputStream().bufferedReader()
                        val req=reader.readLine() ?: return@use
                        while(!reader.readLine().isNullOrEmpty()) {}
                        if(req.startsWith("CONNECT ")) {
                            // 真实应用的 HTTPS 只需要确认 CONNECT 已经到达指定出口。
                            // 不读取后续 TLS 字节，避免把二进制内容当作 HTTP 行等待。
                            if (intent.hasExtra("realAppPackage")) {
                                if (req.startsWith("CONNECT 192.0.2.1:")) return@use
                                hits[i].incrementAndGet()
                                log("proxy " + i + " " + req.substringBefore(" "))
                                it.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                                return@use
                            }
                            it.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                            val request = reader.readLine() ?: return@use
                            check(request.startsWith("GET ") || request.startsWith("HEAD "))
                            while(!reader.readLine().isNullOrEmpty()) {}
                        }
                        if (req.startsWith("CONNECT 192.0.2.1:8081")) {
                            Thread.sleep(4000)
                            return@use
                        }
                        if (req.startsWith("CONNECT 192.0.2.1:8082 ")) {
                            it.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
                            log("health probe $i OK")
                            return@use
                        }
                        hits[i].incrementAndGet()
                        log("proxy " + i + " " + req.substringBefore(" "))
                        Thread.sleep(15L+i*20)
                        it.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
                    } } }
                }
            }
        }
        if (vpnTest && intent.getBooleanExtra("notificationTest",false) && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),8)
        } else prepareTest()
    }
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        if (code == 8 && results.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) prepareTest()
        else { log("notification permission declined"); finish() }
    }
    private fun prepareTest() {
        val prepare=if (vpnTest) VpnService.prepare(this) else null
        if(prepare!=null) startActivityForResult(prepare,5) else startCheck()
    }
    private val restore by lazy { vpnTest && intent.getBooleanExtra("restoreTest",false) }
    private fun startCheck() {
        if (!restore) return bind()
        scope.launch {
            try {
                val raw = "proxies:\n" + listeners.mapIndexed { i,s ->
                    "  - {name: Lab$i, type: http, server: 127.0.0.1, port: ${s.localPort}}"
                }.joinToString("\n") + "\nrules:\n  - MATCH,REJECT"
                val imported = requireNotNull(resolveImport(raw,1))
                profile = Profile(3,"Lab",1,node=1,inventory=listOf(0,1),routes=mapOf("app:$packageName" to 1),
                    subscription=Subscription(imported.entries,sealedNodes=imported.sealedNodes))
                val store = DemoState(getSharedPreferences("demo", MODE_PRIVATE))
                store.save(profile)
                store.activate(profile.id)
                // 未绑定控制端，也不传递订阅或节点参数，模拟系统启动服务。
                startForegroundService(Intent(this@TestHost,TunnelService::class.java).setAction(VpnService.SERVICE_INTERFACE))
                delay(2500)
                withContext(Dispatchers.Main) { bind() }
            } catch (e: Exception) {
                log("FAIL restore start " + e.javaClass.simpleName)
                runOnUiThread { finish() }
            }
        }
    }

    /**
     * 从桌面入口启动目标应用，只统计本机代理收到的连接，不转发或记录目标地址。
     */
    private fun runRealAppRouteCheck(target: String) {
        scope.launch {
            try {
                // 先用 STATUS 建立服务端 peer，随后 CONNECT 的启动结果才能回传。
                rpc(STATUS)
                require(target.matches(Regex("[A-Za-z0-9_.]{1,200}")))
                val raw = "proxies:\n" + listeners.mapIndexed { i, s ->
                    "  - {name: Lab$i, type: http, server: 127.0.0.1, port: ${s.localPort}}"
                }.joinToString("\n") + "\nrules:\n  - MATCH,REJECT"
                val imported = requireNotNull(resolveImport(raw, 1))
                profile = Profile(9, "RealApp", 1, inventory = listOf(0, 1),
                    routes = mapOf("app:$target" to 1.inv()),
                    subscription = Subscription(imported.entries, sealedNodes = imported.sealedNodes))
                DemoState(getSharedPreferences("real_app_check", MODE_PRIVATE)).save(profile)
                // 默认节点 0，应用固定节点 1，未匹配的连接拒绝。
                check(rpc(CONNECT, 0).getInt("selected") == 0)
                delay(1200)
                val baseline = hits.map { it.get() }
                log("default=0 app=1 before launch=$baseline")
                withContext(Dispatchers.Main) {
                    val launch = packageManager.getLaunchIntentForPackage(target)
                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(requireNotNull(launch) { "no launch activity" })
                }
                delay(6000)
                val delta = hits.indices.map { hits[it].get() - baseline[it] }
                log("real app package=$target hits=${delta.joinToString()}")
                check(delta[1] > 0 && delta[0] == 0)
                rpc(STOP)
                log("PASS real app route")
            } catch (e: Throwable) {
                log("FAIL real app route " + e.javaClass.simpleName)
                runCatching { rpc(STOP) }
            } finally {
                runOnUiThread { finish() }
            }
        }
    }
    fun bind(){ check(bindService(Intent(this,TunnelService::class.java).setAction(CONTROL),this,BIND_AUTO_CREATE)) }
    override fun onActivityResult(code:Int,result:Int,intent:Intent?) {
        super.onActivityResult(code,result,intent)
        if(result==RESULT_OK) startCheck() else { log("permission declined"); finish() }
    }
    override fun onServiceDisconnected(n:ComponentName) { log("service died") }
    private var lastRows = "[]"
    suspend fun rpc(action:Int,index:Int=0,dropId:Long=-1):Bundle {
        val data=Bundle().apply {
            if(action==DROP) {
                putLong("id",dropId)
                // 与正式客户端一致：关闭连接必须带上当前会话 since，否则服务会拒绝。
                putLong("since",sessionSince)
            }
            if(action==SELECT_SOURCE) {
                putLong("since",dropId)
                putString("config",profile.runtimeId())
                putInt("group",0)
                putInt("member",index)
            }
        }
        if(action in listOf(CONNECT,SWITCH,PING)) {
            val token=UUID.randomUUID().toString()
            if(action!=SWITCH) File(cacheDir,"handoff-"+token).writeText(profile.subscription!!.sealedNodes!! + "\n" + LinkVault.seal("1.1.1.1") + "\n" + LinkVault.seal(profile.policyJson()))
            data.putString("file",token)
            data.putString("config",profile.runtimeId())
            data.putInt("index",index)
            data.putInt("size",2)
            data.putIntArray("indices", intArrayOf(0,1))
            data.putInt("mode",0)
            intent.getStringExtra("realAppPackage")?.let { data.putString("allowedPackage", it) }
        }
        if(action==CONNECT) startForegroundService(Intent(this,TunnelService::class.java).setAction(START_PROFILE).putExtras(data))
        else service.send(Message.obtain(null,action).apply {replyTo=inbox; this.data=data})
        val msg=withTimeout(45000){pipe.receive()}
        val r=msg.data
        log("action="+msg.what+" ok="+r.getBoolean("ok")+" node="+r.getInt("selected")+" delays="+r.getIntArray("values")?.joinToString())
        check(msg.what==action && r.getBoolean("ok"))
        if (action == CONNECT) sessionSince = r.getLong("since")
        if (action == STOP) sessionSince = Long.MIN_VALUE
        if (action == CONNECTIONS) lastRows = (msg.obj as android.content.ContentValues).getAsString("rows")
        return r
    }
    private fun notificationAction(label: Int): PendingIntent {
        val record = getSystemService(NotificationManager::class.java).activeNotifications.single { it.id == VPN_NOTIFICATION }
        return record.notification.actions.single { it.title.toString() == getString(label) }.actionIntent
    }

    fun fetch(i:Int) {
        val before=hits[i].get()
        Socket().use {
            it.soTimeout=8000
            it.connect(InetSocketAddress("192.0.2.1",8080),6000)
            it.getOutputStream().write("GET /check HTTP/1.1\r\nHost: 192.0.2.1\r\nConnection: close\r\n\r\n".toByteArray())
            check(it.getInputStream().bufferedReader().readLine().contains("204"))
        }
        check(hits[i].get()>before)
    }
    var resuming = false
    var sessionSince = Long.MIN_VALUE
    val rebound = CompletableDeferred<Unit>()
    override fun onServiceConnected(n:ComponentName,b:IBinder) {
        service=Messenger(b)
        if (resuming) { rebound.complete(Unit); return }
        intent.getStringExtra("realAppPackage")?.let {
            runRealAppRouteCheck(it)
            return
        }
        scope.launch {
            try {
                if (restore) {
                    try {
                        val current = rpc(STATUS)
                        check(current.getLong("since") != Long.MIN_VALUE)
                        check(current.getInt("selected") == 1 && current.getString("config") == profile.runtimeId())
                        if (Build.VERSION.SDK_INT >= 29) {
                            check(current.containsKey("always") && current.containsKey("lockdown"))
                            check(!current.getBoolean("always") && !current.getBoolean("lockdown"))
                        }
                        fetch(1)
                        check(hits[0].get() == 0)
                        log("startup without UI binding and restored app rule OK")
                    } finally { rpc(STOP) }
                    check(rpc(STATUS).getLong("since")==Long.MIN_VALUE)
                    log("PASS restore")
                    return@launch
                }
                rpc(STATUS)
                val raw="proxies:\n"+listeners.mapIndexed { i,s -> "  - {name: Lab$i, type: http, server: 127.0.0.1, port: "+s.localPort+"}" }.joinToString("\n")
                // 只有应用规则命中时合成流量才能通过，其他连接全部拒绝。
                val imported=resolveImport(raw+"\nrules:\n  - MATCH,REJECT",1)!!
                profile=Profile(3,"Lab",1,routes=mapOf("app:org.example.unrelated" to 2, "app:$packageName" to 1),inventory=listOf(0,1),subscription=Subscription(imported.entries,sealedNodes=imported.sealedNodes))
                val plain = profile
                val original = requireNotNull(resolveImport(raw + """

proxy-groups:
  - {name: GroupOne, type: select, proxies: [Lab0, Lab1]}
rules:
  - AND,((NETWORK,TCP),(DST-PORT,8080)),GroupOne
  - MATCH,REJECT
""",1))
                val input = original.toSubscription()
                val line = input.sourceDocument().rules.first()
                val smart = plain.copy(preset=1, routes=emptyMap(), subscription=input,
                    proxy=0.inv(), smartDns=true, smartApps=true, preferSmart=true,
                    overrides=mapOf(overrideKey(0,line) to 1.inv()))
                val prefs = getSharedPreferences("smart_check", MODE_PRIVATE)
                DemoState(prefs).save(smart)
                profile = requireNotNull(DemoState(prefs).profile)
                val policy = decodePolicy(profile.policyJson())
                check(policy.smartApps && policy.smartDns && policy.preferSmart && policy.overrides == smart.overrides)
                check(smart.refreshed(plain.subscription!!, 1) == null)
                check(runtimeDns(policy,0,"",false).getBoolean("respect-rules"))
                check(!runtimeDns(policy,0,"1.1.1.1",false).has("respect-rules"))
                val test = PreviewInput(address=literalAddress("192.0.2.1"), port=8080, network="TCP")
                check(test.first(profile.preview(ruleTable(1),false).rules)?.second == tag(1))
                log("smart persistence, stale refresh protection, DNS config and preview OK")
                val singles = listeners.mapIndexed { i, s ->
                    val single = requireNotNull(resolveImport("proxies: [{name: Lab$i, type: http, server: 127.0.0.1, port: ${s.localPort}}]", 1))
                    Profile(i+4,"Only$i",1,inventory=listOf(0),subscription=single.toSubscription())
                }
                profile = merged(7, "Mix", singles)
                check(rpc(PING).getIntArray("values")!!.all { it > 0 })
                log("merged encrypted nodes OK")
                profile = plain
                val results=rpc(PING).getIntArray("values")!!
                check(results.all { it>0 } && hits.all { it.get()>0 })
                if(vpnTest) {
                    val before = rpc(STATS).getLong("month")
                    var observed = 0L
                    try {
                        val since = rpc(CONNECT).getLong("since")
                        delay(1200)
                        withContext(Dispatchers.Main) { resuming = true; unbindService(this@TestHost); moveTaskToBack(true) }
                        delay(1800)
                        fetch(0)
                        log("app route before MATCH REJECT OK")
                        if (intent.getBooleanExtra("notificationTest",false)) {
                            notificationAction(app.clashlite.R.string.next_node).send()
                            val changed = withTimeout(5000) { pipe.receive() }
                            check(changed.what == NODE_CHANGED && changed.data.getInt("selected")==1)
                            fetch(1)
                            log("notification next while unbound OK")
                        }
                        withContext(Dispatchers.Main) { bind() }
                        withTimeout(12000) { rebound.await() }
                        check(rpc(STATUS).getLong("since") == since)
                        if (intent.getBooleanExtra("notificationTest",false)) {
                            check(rpc(STATUS).getInt("selected")==1)
                            notificationAction(app.clashlite.R.string.next_node).send()
                            val wrap = withTimeout(5000) { pipe.receive() }
                            check(wrap.what == NODE_CHANGED && wrap.data.getInt("selected")==0)
                            fetch(0)
                            log("notification wrap OK")
                        }
                        rpc(SWITCH,1)
                        fetch(1)
                        check(rpc(STATUS).getInt("selected")==1)
                        log("rebound switch OK")
                        delay(1200)
                        observed = rpc(STATS).getLong("month")
                        log("measured bytes=" + (observed-before))
                        check(observed>before)
                        Socket().use { socket ->
                            socket.connect(InetSocketAddress("192.0.2.1",8081),5000)
                            socket.getOutputStream().write("GET /hold HTTP/1.1\r\nHost: 192.0.2.1\r\n\r\n".toByteArray())
                            delay(450)
                            rpc(CONNECTIONS)
                            val rows = org.json.JSONArray(lastRows)
                            check(rows.length() > 0)
                            val id = rows.getJSONArray(0).getLong(0)
                            rpc(DROP, dropId=id)
                            delay(350)
                            rpc(CONNECTIONS)
                            val after = org.json.JSONArray(lastRows)
                            check((0 until after.length()).none { after.getJSONArray(it).getLong(0) == id })
                            log("connection close OK")
                        }
                    } finally {
                        if (intent.getBooleanExtra("notificationTest",false)) {
                            notificationAction(app.clashlite.R.string.stop).send()
                            val stopped = withTimeout(5000) { pipe.receive() }
                            check(stopped.what == STOP && stopped.data.getBoolean("ok"))
                            log("notification disconnect OK")
                        } else rpc(STOP)
                    }
                    check(rpc(STATUS).getLong("since")==Long.MIN_VALUE)
                    check(rpc(STATS).getLong("month") >= observed)
                    log("totals after stop OK")
                    // 重连后仅保留无关包名的拒绝规则，目标网段应走指定节点 1。
                    val fallback = resolveImport(raw+"\nrules:\n  - IP-CIDR,192.0.2.0/24,Lab1,no-resolve\n  - MATCH,REJECT",1)!!
                    profile = profile.copy(routes=mapOf("app:org.example.unrelated" to 2),
                        subscription=Subscription(fallback.entries,sealedNodes=fallback.sealedNodes))
                    try {
                        check(rpc(CONNECT,0).getInt("selected")==0)
                        delay(1200)
                        val beforeFallback = hits[0].get()
                        fetch(1)
                        check(hits[0].get()==beforeFallback)
                        log("unmatched app falls through to CIDR node 1 OK")
                    } finally { rpc(STOP) }
                    check(rpc(STATUS).getLong("since")==Long.MIN_VALUE)
                    profile = plain.copy(routes=emptyMap(), subscription=original.toSubscription())
                    try {
                        val connected = rpc(CONNECT)
                        val started = connected.getLong("since")
                        check(connected.getIntArray("choices")!!.single() == 0)
                        delay(800)
                        fetch(0)
                        check(rpc(SELECT_SOURCE,2,started).getIntArray("choices")!!.single() == 2)
                        fetch(1)
                        check(rpc(SELECT_SOURCE,0,started).getIntArray("choices")!!.single() == 0)
                        fetch(0)
                        rpc(DNS_CLEAR)
                        log("logical rules, live selector, default reset, DNS clear OK")
                    } finally { rpc(STOP) }
                    // 同一目标在订阅中指向节点 0，包名覆盖必须优先走节点 1。
                    for (preset in 1..2) {
                        profile = smart.copy(preset=preset, overrides=emptyMap(),
                            routes=mapOf("app:$packageName" to 1.inv()))
                        try {
                            rpc(CONNECT,0)
                            delay(800)
                            val beforeOther = hits[0].get()
                            fetch(1)
                            check(hits[0].get()==beforeOther)
                            log("app overrides smart preset=$preset and source OK")
                        } finally { rpc(STOP) }
                    }
                    profile = smart
                    try {
                        rpc(CONNECT)
                        delay(800)
                        fetch(1)
                        log("smart overrides active in Concord OK")
                    } finally { rpc(STOP) }
                    profile = smart.copy(preset=2, preferSmart=false, smartDns=false, overrides=emptyMap())
                    try {
                        val started = rpc(CONNECT).getLong("since")
                        delay(800)
                        fetch(0)
                        rpc(SELECT_SOURCE,2,started)
                        fetch(1)
                        log("overseas preserves original selector and live switch OK")
                    } finally { rpc(STOP) }
                    for (activeGroup in listOf(true, false)) {
                        val groups = listOf(Pool(3,"Balance",BALANCE,listOf(0,1),0))
                        profile = if (activeGroup) plain.copy(active=3, groups=groups)
                            else plain.copy(routes=mapOf("app:$packageName" to 3), groups=groups)
                        try {
                            rpc(CONNECT)
                            delay(800)
                            val previous = hits.map { it.get() }
                            repeat(4) { fetch(it % 2) }
                            check(hits.indices.all { hits[it].get() - previous[it] == 2 })
                            log("round robin active=$activeGroup 0-1-0-1 OK")
                        } finally { rpc(STOP) }
                    }
                    check(rpc(STATUS).getLong("since")==Long.MIN_VALUE)
                } else {
                    rpc(PING,1)
                }
                log("PASS hits="+hits.joinToString())
            } catch(e:Throwable) {log("FAIL "+e.javaClass.simpleName+" "+e.stackTrace.firstOrNull { it.className.contains("TestHost") })}
            finally { runOnUiThread { finish() } }
        }
    }
    override fun onDestroy(){
        if (vpnTest && ::service.isInitialized) runCatching {
            service.send(Message.obtain(null,STOP).apply { replyTo=inbox })
        }
        listeners.forEach { it.close() }
        runCatching { unbindService(this) }
        scope.cancel()
        super.onDestroy()
    }
}

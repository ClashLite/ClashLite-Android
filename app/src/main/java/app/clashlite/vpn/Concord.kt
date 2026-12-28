package app.clashlite.vpn

import android.net.VpnService
import app.clashlite.R
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun obj(vararg values: Pair<String, Any>) = JSONObject().apply { values.forEach { put(it.first, it.second) } }

internal class SourceControl(val alias: String, val options: List<String>, var current: Int)

@Keep
internal class Concord(private val vpn: VpnService) {
    private external fun open(): Long
    private external fun send(session: Long, bytes: ByteArray): Boolean
    private external fun adopt(fd: Int): Long
    private external fun closeSession(session: Long)
    private val home = File(vpn.noBackupFilesDir, "engine")
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    private val seq = AtomicLong()
    private var session = 0L
    @Volatile var established = false

    fun protectSocket(fd: Int) = established && vpn.protect(fd)
    private val connectivity by lazy { vpn.getSystemService(android.net.ConnectivityManager::class.java) }

    // API 26–28 由 Concord 自行查询 UID。这里只处理系统 VPN 所属的 TCP/UDP 连接。
    fun resolveUid(protocol: Int, source: String, target: String): Int {
        if (!established || Build.VERSION.SDK_INT < 29 || (protocol != 6 && protocol != 17)) return -1
        return runCatching {
            fun socket(value: String): java.net.InetSocketAddress {
                val host = value.substringBeforeLast(':').removeSurrounding("[", "]")
                val port = value.substringAfterLast(':').toInt()
                return java.net.InetSocketAddress(android.net.InetAddresses.parseNumericAddress(host), port)
            }
            connectivity.getConnectionOwnerUid(protocol, socket(source), socket(target))
        }.getOrDefault(-1)
    }

    @Volatile private var appRules: Set<String> = emptySet()

    // 不把未配置的应用名称交给内核。共享 UID 无法唯一归属时沿用后续规则。
    fun resolvePackage(uid: Int): ByteArray? {
        if (!established || uid < 0 || appRules.isEmpty()) return null
        return uniqueApp(vpn.packageManager.getPackagesForUid(uid), appRules)?.toByteArray()
    }

    internal data class LogBatch(val items: IntArray, val times: LongArray)
    private class LogStream(val sub: Long) {
        val batches = kotlinx.coroutines.channels.Channel<LogBatch>(1)
    }
    @Volatile private var logs: LogStream? = null

    // 回调线程只保留有限类别的数字编码。原文不进入 IPC、日志文件或 UI。
    fun receive(bytes: ByteArray) {
        val reply = JSONObject(bytes.decodeToString())
        if (reply.optString("method") == "$/event") {
            val stream = logs ?: return
            val params = reply.optJSONObject("params") ?: return
            if (params.optLong("sub") != stream.sub) return
            val rows = params.optJSONArray("data") ?: return
            val count = minOf(128, rows.length())
            val times = LongArray(count)
            val items = IntArray(count) { i ->
                val row = rows.optJSONObject(i)
                times[i] = row?.optLong("time") ?: 0L
                val text = row?.optString("text").orEmpty().take(512).lowercase()
                val category = when {
                    "dns" in text -> 1
                    "timeout" in text -> 2
                    "tls" in text -> 3
                    "tcp" in text -> 4
                    "udp" in text -> 5
                    "tun" in text -> 6
                    else -> 7
                }
                val level = when (row?.optString("level")) {
                    "debug" -> 0
                    "info" -> 1
                    "warning", "warn" -> 2
                    else -> 3
                }
                // 跨进程只传时间、白名单类别和级别，不传可能包含域名、凭据的日志原文。
                level * 10 + category
            }
            stream.batches.trySend(LogBatch(items,times))
            return
        }
        pending[reply.optLong("id", -1)]?.complete(reply)
    }

    // 单次快照不发放事件额度，按原请求 ID 注销，避免留下流订阅。
    suspend fun snapshot(method: String): JSONObject =
        call(method, obj("credit" to 0), once = true).getJSONObject("snapshot")

    suspend fun watchLogs(emit: (LogBatch) -> Unit) {
        call("log.watch", obj("credit" to 0, "level" to "debug", "ignoreLogLevel" to true,
            "maxBatchMs" to 200), once = true) { opened ->
            val stream = LogStream(opened.getLong("sub"))
            logs = stream
            try {
                while (currentCoroutineContext().isActive) {
                    val credit = obj("jsonrpc" to "2.0", "method" to "$/credit",
                        "params" to obj("sub" to stream.sub, "n" to 1))
                    check(send(session, credit.toString().toByteArray()))
                    emit(stream.batches.receive())
                    delay(250)
                }
            } finally {
                logs = null
                stream.batches.close()
            }
        }
    }

    suspend fun call(method: String, params: JSONObject = JSONObject(), once: Boolean = false,
                     consume: (suspend (JSONObject) -> Unit)? = null): JSONObject {
        val id = seq.incrementAndGet()
        val result = CompletableDeferred<JSONObject>()
        pending[id] = result
        try {
            val request = obj("jsonrpc" to "2.0", "id" to id, "method" to method, "params" to params)
            check(send(session, request.toString().toByteArray()))
            val reply = withTimeout(20000) { result.await() }
            if (reply.has("error") && vpn.packageName.endsWith(".devicecheck"))
                android.util.Log.e("LiteCheck", method + " code=" + reply.getJSONObject("error").optInt("code"))
            check(!reply.has("error")) { method }
            val response = reply.getJSONObject("result")
            consume?.invoke(response)
            return response
        } finally {
            pending.remove(id)
            if (once || !result.isCompleted) {
                val cancel = obj("jsonrpc" to "2.0","method" to "$/cancel","params" to obj("id" to id))
                send(session, cancel.toString().toByteArray())
            }
        }
    }

    suspend fun init() {
        if (session != 0L) return
        System.loadLibrary("concord")
        System.loadLibrary("lite")
        home.mkdirs()
        File(home, "config.yaml").delete()
        clearSets()
        session = open()
        check(session != 0L)
        try {
            call("core.hello", obj("protocol" to obj("min" to 1,"max" to 1),
                "client" to obj("name" to "ClashLite","version" to "0.1")))
            call("core.init", obj("home" to home.absolutePath, "sdkInt" to Build.VERSION.SDK_INT))
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun clearSets() {
        for (i in 0 until app.clashlite.demo.MAX_PROVIDER_REQUESTS + 8) File(home, "lite-$i.mrs").delete()
    }

    // Concord 读取本地 MRS。仅在应用配置时物化，禁止订阅提供路径。
    private fun stageSets(config: JSONObject) {
        val rows = config.remove("lite-mrs") as? JSONArray ?: return
        if (rows.length() == 0) return
        require(rows.length() <= app.clashlite.demo.MAX_PROVIDER_REQUESTS + 8)
        val providers = JSONObject()
        repeat(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val path = "lite-$i.mrs"
            val data = java.util.Base64.getDecoder().decode(row.getString("data"))
            require(data.size in 8..app.clashlite.demo.YAML_LIMIT)
            File(home, path).writeBytes(data)
            providers.put("Mrs-$i", obj("type" to "file", "format" to "mrs",
                "behavior" to row.getString("behavior"), "path" to "./$path"))
        }
        config.put("rule-providers", providers)
    }

    suspend fun patchMode(index: Int) {
        val mode = routeModes[index]
        if (mode == "global") call("proxy.select", obj("group" to "GLOBAL", "proxy" to GROUP))
        call("config.patch", obj("mode" to mode))
        check(call("config.general").getString("mode") == mode)
    }

    suspend fun apply(config: JSONObject, selection: String, stage: (Int) -> Unit = {}) {
        val rules = config.getJSONArray("rules")
        appRules = buildSet {
            for (i in 0 until rules.length()) {
                val line = rules.getString(i)
                if (line.contains("PROCESS-NAME,")) addAll(rulePackages(line))
            }
        }
        val file = File(home,"config.yaml")
        try {
            stageSets(config)
            val selected = (config.remove("lite-selection") as? JSONObject ?: JSONObject()).put(GROUP, selection)
            if (config.optString("mode") == "global") selected.put("GLOBAL", GROUP)
            file.writeText(config.toString())
            call("config.apply", obj("selection" to selected))
            stage(R.string.start_selection)
            // 解析失败时 Concord 可能应用默认配置。必须确认选择器实际存在。
            select(selection)
            // Concord 默认 GLOBAL 的首项为 DIRECT，明确绑定到本应用的出口选择器。
            if (config.optString("mode") == "global") call("proxy.select", obj("group" to "GLOBAL", "proxy" to GROUP))
            stage(R.string.start_mode)
            check(call("config.general").getString("mode") == config.getString("mode"))
            if (config.optBoolean("allow-lan")) {
                stage(R.string.start_lan)
                val general = call("config.general")
                val auth = general.getJSONArray("authentication")
                check(general.getBoolean("allowLan") && general.getInt("mixedPort") == config.getInt("mixed-port") &&
                    general.getString("bindAddress") == config.getString("bind-address") &&
                    auth.length() == 1 && auth.getString(0) == "clashlite" &&
                    general.getJSONArray("skipAuthPrefixes").length() == 0)
            }
            stage(R.string.start_run)
            call("engine.start")
        } finally {
            file.delete()
            clearSets()
        }
    }

    var sourceControls: List<SourceControl> = emptyList()
    var sourceLabels: Map<String,String> = emptyMap()

    suspend fun selectSource(index: Int, member: Int) {
        val group = sourceControls[index]
        val target = group.options[member]
        call("proxy.select", obj("group" to group.alias, "proxy" to target))
        group.current = member
    }

    suspend fun select(selection: String) { call("proxy.select", obj("group" to GROUP, "proxy" to selection)) }
    suspend fun ping(selection: String, url: String, timeout: Int): Int =
        call("delay.test", obj("proxy" to selection, "url" to url, "timeout" to timeout)).getInt("value")

    suspend fun tunnel(fd: ParcelFileDescriptor, ipv6: Boolean) {
        // adopt 无论成功与否都消费 fd，Java 端不再负责关闭。
        established = true
        val handle = adopt(fd.detachFd())
        check(handle != 0L)
        val addresses = JSONArray().put("172.19.0.1/30")
        if (ipv6) addresses.put("fdfe:dcba:9876::1/126")
        call("tun.start", obj("source" to obj("kind" to "inherited","handle" to handle), "mtu" to 1500,
            "address" to addresses, "dns" to JSONArray().put("172.19.0.2")))
    }

    suspend fun stop() {
        if (session == 0L) return
        try {
            call(if (established) "tun.stop" else "engine.stop")
        } finally { established = false; appRules = emptySet(); sourceControls = emptyList(); sourceLabels = emptyMap() }
    }

    fun close() {
        if (session != 0L) closeSession(session)
        session = 0L
    }
}

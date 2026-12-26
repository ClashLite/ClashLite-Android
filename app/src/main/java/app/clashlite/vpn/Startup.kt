package app.clashlite.vpn

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import app.clashlite.demo.*
import java.io.File
import java.util.UUID

internal const val START_PROFILE = "app.clashlite.START_PROFILE"

internal fun Profile.connectionData(mode: Int, index: Int = exit) = Bundle().apply {
    putString("config", runtimeId())
    putInt("index", index)
    putInt("size", directory.size)
    putInt("mode", mode)
    val group = pool
    group?.probeInterval(0)?.let {
        putInt("period", it)
        putInt("strategy", group.kind)
    }
    putIntArray("indices", if (pool?.kind == CHAIN) intArrayOf(exit) else (pool?.members ?: nodes).toIntArray())
}

// UI 进程写入密文后才交出标识。系统拉起服务和用户手动连接走同一条路径。
internal fun Profile.writeHandoff(context: Context, data: Bundle, rules: Boolean, lan: String = ""): File {
    val sealed = requireNotNull(subscription?.sealedNodes)
    val encryptedDns = if (dns.isBlank()) "" else LinkVault.seal(dns)
    val encryptedRules = if (rules || pool?.kind == CHAIN || pool?.kind == BALANCE) LinkVault.seal(policyJson()) else ""
    val token = UUID.randomUUID().toString()
    val file = File(context.cacheDir, "handoff-$token")
    try {
        file.writeText(sealed + "\n" + encryptedDns + "\n" + encryptedRules + "\n" + lan)
        data.putString("file", token)
        return file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

// 仅由 :vpn 在系统启动时调用。让偏好数据始终由同一进程读取，无需创建 Activity。
class StartupProvider : ContentProvider() {
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != START_PROFILE || Binder.getCallingUid() != Process.myUid()) return null
        val app = requireNotNull(context)
        val prefs = app.getSharedPreferences("demo", Context.MODE_PRIVATE)
        return runCatching {
            val current = prefs.getInt("current", -1)
            val mode = prefs.getInt("mode", 0)
            val profile = readProfiles(prefs.getString("samples", null), current).singleOrNull()
                ?.takeIf { it.canRestore(current, mode) } ?: return null
            profile.connectionData(mode).also {
                NetworkOptions.read(prefs).write(it)
                profile.writeHandoff(app, it, true)
            }
        }.getOrNull()
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

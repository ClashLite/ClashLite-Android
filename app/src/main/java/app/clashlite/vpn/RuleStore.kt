package app.clashlite.vpn

import android.content.Context
import app.clashlite.R
import app.clashlite.demo.bounded
import org.json.JSONObject
import java.io.*
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val REPO = "https://raw.githubusercontent.com/ClashLite/ClashLite-Rules/main/"
private const val MAX_TABLE = 1024 * 1024
private val refreshLock = Mutex()
private val names = listOf("mainland", "overseas")

internal fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it) }

internal fun validateTable(bytes: ByteArray, preset: Int, count: Int, digest: String) {
    require(bytes.size in 1..MAX_TABLE && count in 1..20000 && sha256(bytes) == digest)
    val lines = bytes.decodeToString(throwOnInvalidSequence = true).lineSequence()
        .filterNot { it.isBlank() || it.startsWith("#") }.toList()
    require(lines.first() == "rules:" && lines.size == count + 1)
    val rows = lines.drop(1)
    require(rows.last() == if (preset == 1) "- MATCH,PROXY" else "- MATCH,DIRECT")
    require(rows.dropLast(1).all { line ->
        line.startsWith("- ") && line.substringAfter("- ").substringBefore(',') in
            listOf("DOMAIN-SUFFIX","DOMAIN","DOMAIN-KEYWORD","IP-CIDR","IP-CIDR6","GEOSITE","GEOIP")
    })
    compileRules(0, 1, Policy(preset), SourceRules(), rows.asSequence())
}

private fun download(path: String, limit: Int): ByteArray {
    val conn = URL(REPO + path).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.useCaches = false
        require(conn.responseCode == 200 && conn.contentLengthLong <= limit)
        return conn.inputStream.use { it.bounded(limit) }
    } finally { conn.disconnect() }
}

private fun Context.cacheTable() = File(noBackupFilesDir, "rules-v1")

// 两份表作为一个版本发布，读者只能看到完整的旧版或新版。
internal fun publishTables(target: File, tables: List<ByteArray>) {
    require(tables.size == 2)
    val tmp = File.createTempFile("rules-", ".tmp", target.parentFile)
    try {
        FileOutputStream(tmp).use { file ->
            val out = DataOutputStream(file)
            for (bytes in tables) {
                require(bytes.size in 1..MAX_TABLE)
                out.writeInt(bytes.size)
                out.writeUTF(sha256(bytes))
                out.write(bytes)
            }
            file.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally { tmp.delete() }
}

internal fun readTables(target: File): List<ByteArray> =
    DataInputStream(target.inputStream().buffered()).use { input ->
        List(2) {
            val size = input.readInt()
            require(size in 1..MAX_TABLE)
            val hash = input.readUTF()
            ByteArray(size).also { input.readFully(it); require(sha256(it) == hash) }
        }.also { require(input.read() == -1) }
    }

internal fun Context.ruleTable(preset: Int): String {
    require(preset in 1..2)
    val cached = runCatching { readTables(cacheTable())[preset - 1] }.getOrNull()
    val resource = if (preset == 1) R.raw.mainland else R.raw.overseas
    return (cached ?: resources.openRawResource(resource).use { it.bounded(MAX_TABLE) }).decodeToString()
}

internal suspend fun Context.syncRules(force: Boolean): Boolean = refreshLock.withLock {
    runCatching {
        val target = cacheTable()
        val prefs = getSharedPreferences("rule-sync", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && target.isFile && now - prefs.getLong("last", 0) in 0L until 86400000L) return@withLock true
        val manifest = JSONObject(download("manifest.json", 64 * 1024).decodeToString(throwOnInvalidSequence = true))
        require(manifest.getInt("schema") == 1)
        val previous = runCatching { readTables(target) }.getOrNull()
        val tables = names.mapIndexed { index, name ->
            val entry = manifest.getJSONObject("presets").getJSONObject(name)
            val path = "presets/$name.yaml"
            require(entry.getString("path") == path)
            val digest = entry.getString("sha256")
            val bytes = previous?.get(index)?.takeIf { sha256(it) == digest } ?: download(path, MAX_TABLE)
            validateTable(bytes, index + 1, entry.getInt("count"), digest)
            bytes
        }
        if (previous == null || tables.indices.any { !tables[it].contentEquals(previous[it]) })
            publishTables(target, tables)
        prefs.edit().putLong("last", now).apply()
        true
    }.getOrDefault(false)
}

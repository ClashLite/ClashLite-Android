package app.clashlite.vpn

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// APK 内置 MetaCubeX/meta-rules-dat ad186cc，摘要与桌面 scripts/geodata.lock 一致。
private val pinned = mapOf(
    "GeoSite.dat" to "39938593b6cbc7b143daf4ab057a3576fe01a77f0d7b140def3f9f96e182b1b2",
    "Country.mmdb" to "c03dce77031b24ae3fe1aa1c2206cedf8cbbbd0b563002f6e83f71d72a8584aa"
)
private val geoLock = Mutex()
private const val LIMIT = 100L * 1024 * 1024

private fun File.validGeo(hash: String): Boolean {
    if (!isFile || length() !in 1L..LIMIT) return false
    val md = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            md.update(buffer, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) } == hash
}

internal fun Context.geoReady(verify: Boolean = false): Boolean {
    val home = File(noBackupFilesDir, "engine")
    return pinned.all { (name, hash) ->
        val file = File(home, name)
        if (verify) file.validGeo(hash) else file.isFile
    }
}

internal suspend fun Context.installGeo() = prepareGeo(File(noBackupFilesDir, "engine")) {
    assets.open("geo/$it")
}

internal suspend fun prepareGeo(home: File, open: (String) -> java.io.InputStream) = geoLock.withLock {
    home.mkdirs()
    for ((name, hash) in pinned) {
        val dest = File(home, name)
        if (dest.validGeo(hash)) continue
        // UI 手动修复和 :vpn 自动准备可能并发，独立临时文件仅在校验后替换。
        val tmp = File.createTempFile(name, ".part", home)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            open(name).use { input ->
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        size += n
                        require(size <= LIMIT)
                        digest.update(buffer, 0, n)
                        out.write(buffer, 0, n)
                    }
                }
            }
            // 在复制过程中完成摘要计算，避免再次读取整个临时文件。
            if (digest.digest().joinToString("") { "%02x".format(it) } != hash) throw MissingGeo()
            Files.move(tmp.toPath(), dest.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            tmp.delete()
        }
    }
}

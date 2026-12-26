package app.clashlite.demo

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MAX_APK_BYTES = 128L * 1024 * 1024
private val githubHosts = setOf("github.com", "release-assets.githubusercontent.com",
    "objects.githubusercontent.com", "github-releases.githubusercontent.com")

internal fun permittedDownload(url: URL, mirror: String): Boolean =
    url.protocol == "https" && url.userInfo == null && url.port in listOf(-1,443) &&
        (url.host in githubHosts || (mirror != "direct" && mirror in downloadMirrors && url.host == mirror))

internal class DigestMismatch : Exception()

internal suspend fun Release.verifyCopy(input: InputStream, output: OutputStream, progress: (Long) -> Unit = {}) {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    var count = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        count += read
        require(read > 0 && count <= MAX_APK_BYTES && (size == 0L || count <= size))
        digest.update(buffer, 0, read)
        output.write(buffer, 0, read)
        progress(count)
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (count == 0L || size > 0 && count != size || !actual.equals(sha,true)) throw DigestMismatch()
}

// 只在私有缓存中暂存。仅向系统安装器提供已校验的内容。
internal suspend fun Release.downloadVerified(mirror: String, file: File, progress: (Long) -> Unit = {}) {
    var url = URL(downloadUrl(mirror))
    repeat(6) {
        currentCoroutineContext().ensureActive()
        require(permittedDownload(url,mirror))
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.useCaches = false
            connection.setRequestProperty("Accept-Encoding","identity")
            when (connection.responseCode) {
                301,302,303,307,308 -> url = URL(url, requireNotNull(connection.getHeaderField("Location")))
                200 -> {
                    require(connection.contentLengthLong <= MAX_APK_BYTES)
                    connection.inputStream.use { input -> file.outputStream().use { verifyCopy(input,it,progress) } }
                    return
                }
                else -> error("Download failed")
            }
        } finally { connection.disconnect() }
    }
    error("Too many redirects")
}

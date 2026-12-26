package app.clashlite.demo

import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray

internal data class Release(val version: String, val url: String, val sha: String, val size: Long = 0, val notes: String = "")

internal val downloadMirrors = listOf("gh-proxy.org", "hk.gh-proxy.org", "cdn.gh-proxy.org",
    "edgeone.gh-proxy.org", "v6.gh-proxy.org", "gh-proxy.com", "wget.la", "ghproxy.net", "direct")

private val versionPattern = Regex("""(?:0|[1-9]\d{0,5})(?:\.(?:0|[1-9]\d{0,5})){2}(?:-[0-9a-zA-Z-]+(?:\.[0-9a-zA-Z-]+)*)?""")
private val asset = Regex("""https://github\.com/ClashLite/ClashLite-Android/releases/download/v?([^/]+)/[a-zA-Z0-9_-][a-zA-Z0-9._-]*\.apk""")
private fun numeric(part: String) = part.all { it in '0'..'9' }
private fun validVersion(value: String): Boolean {
    if (value.length > 80 || !versionPattern.matches(value)) return false
    return value.substringAfter('-', "").split('.').none { it.length > 1 && it.startsWith('0') && numeric(it) }
}

// 预发布数字标识按数值比较，例如 rc.10 晚于 rc.2。相同主版本的正式版优先。
internal fun compareVersions(a: String, b: String): Int {
    require(validVersion(a) && validVersion(b))
    val x = a.substringBefore('-').split('.')
    val y = b.substringBefore('-').split('.')
    for (i in x.indices) {
        val diff = x[i].toInt().compareTo(y[i].toInt())
        if (diff != 0) return diff
    }
    if ('-' !in a || '-' !in b) return ('-' in b).compareTo('-' in a)
    val left = a.substringAfter('-').split('.')
    val right = b.substringAfter('-').split('.')
    for (i in 0 until minOf(left.size, right.size)) {
        val first = left[i]
        val second = right[i]
        if (first == second) continue
        if (numeric(first) != numeric(second)) return if (numeric(first)) -1 else 1
        if (numeric(first) && first.length != second.length) return first.length.compareTo(second.length)
        return first.compareTo(second)
    }
    return left.size.compareTo(right.size)
}

internal fun Release.newerThan(version: String) = compareVersions(this.version, version) > 0

internal fun Release.downloadUrl(mirror: String): String {
    require(mirror in downloadMirrors && validVersion(version))
    require(asset.matchEntire(url)?.groupValues?.get(1) == version && sha.matches(Regex("[a-fA-F0-9]{64}")))
    require(size in 0..MAX_APK_BYTES)
    return if (mirror == "direct") url else "https://$mirror/$url"
}

internal fun acceptsChannel(version: String, channels: Set<String>?, beta: Boolean): Boolean {
    if (!validVersion(version) || !beta && '-' in version) return false
    if (channels == null) return true
    return (if (beta) "beta" else "stable") in channels
}

internal fun androidAsset(tag: String, preview: Boolean, beta: Boolean, url: String, digest: String, size: Long): Release? {
    val version = tag.removePrefix("v")
    if (preview != ('-' in version) || !acceptsChannel(version, null, beta)) return null
    if (size !in 1..MAX_APK_BYTES || !digest.startsWith("sha256:")) return null
    if (url != "https://github.com/ClashLite/ClashLite-Android/releases/download/$tag/ClashLite-$version-android-arm64-v8a.apk") return null
    val release = Release(version, url, digest.removePrefix("sha256:"), size)
    return runCatching { release.downloadUrl("direct"); release }.getOrNull()
}

// 摘要取自 GitHub Releases 或官网清单，镜像只能用于传输 APK。
internal fun latestRelease(beta: Boolean): Release? {
    // 官网清单含桌面端完整日志，体积较大，仅在 GitHub 不可用或没有匹配项时读取。
    val github = runCatching { githubRelease(beta) }
    github.getOrNull()?.let { return it }
    val rows = readReleases("https://clashlite.github.io/ClashLite-web/update.json")
    val candidates = mutableListOf<Release>()
    for (i in 0 until rows.length()) {
        val item = rows.optJSONObject(i) ?: continue
        if (item.optString("platform") != "android") continue
        fun contains(key: String, value: String): Boolean {
            val values = item.optJSONArray(key) ?: return false
            return (0 until values.length()).any { values.optString(it) == value }
        }
        if (!contains("abis", "arm64-v8a") || !contains("version_channel", if (beta) "beta" else "stable")) continue
        val version = item.optString("version")
        androidAsset("v$version", '-' in version, beta, item.optString("url"),
            "sha256:" + item.optString("sha256"), item.optLong("size", 0L))
            ?.let { candidates.add(it.copy(notes = item.optString("notes").take(8192))) }
    }
    return candidates.maxWithOrNull { a, b -> compareVersions(a.version, b.version) } ?: github.getOrThrow()
}

private fun readReleases(url: String): JSONArray {
    val connection = URL(url).openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 10000
        connection.readTimeout = 12000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "ClashLite-Android")
        require(connection.responseCode == 200)
        JSONArray(connection.inputStream.use { it.bounded(2 * 1024 * 1024) }.decodeToString(throwOnInvalidSequence = true))
    } finally { connection.disconnect() }
}

private fun githubRelease(beta: Boolean): Release? {
    val rows = readReleases("https://api.github.com/repos/ClashLite/ClashLite-Android/releases?per_page=30")
    val candidates = mutableListOf<Release>()
    for (i in 0 until rows.length()) {
        val row = rows.getJSONObject(i)
        if (row.optBoolean("draft", true)) continue
        val files = row.optJSONArray("assets") ?: continue
        for (j in 0 until files.length()) {
            val file = files.getJSONObject(j)
            if (file.optString("state") != "uploaded") continue
            androidAsset(row.optString("tag_name"), row.optBoolean("prerelease"), beta,
                file.optString("browser_download_url"), file.optString("digest"), file.optLong("size", 0L))
                ?.let { candidates.add(it.copy(notes = row.optString("body", "").take(8192))) }
        }
    }
    return candidates.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
}

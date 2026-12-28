package app.clashlite.demo

import app.clashlite.R
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.net.URI
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

// 仅保存刷新所需的密文。网络异常包含 URL，不允许上抛至日志或界面。
internal object LinkVault {
    private const val alias = "ClashLite.subscription.v1"
    @Synchronized private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        require(create)
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generator.generateKey()
    }

    fun seal(url: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        require(cipher.iv.size == 12)
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(url.toByteArray()))
    }

    fun open(value: String): String {
        val bytes = Base64.getDecoder().decode(value)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString(throwOnInvalidSequence = true)
    }
}

private class ImportFailure(val reason: Int) : IllegalArgumentException()

private fun sealImport(value: String) = try {
    LinkVault.seal(value)
} catch (_: Exception) {
    throw ImportFailure(R.string.import_storage_error)
}

internal fun requestSubscription(url: String, keepNodes: Boolean = false, allowed: Set<String> = emptySet(), connect: (URI) -> HttpsURLConnection =
    { it.toURL().openConnection() as HttpsURLConnection }): Inspection {
    // 片段（如 #机场名）不会发给服务器。先去掉再解析，未编码的备注也不会导致整条链接被拒。
    val uri = URI(url.substringBefore('#'))
    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null &&
        uri.port != 0 && uri.port <= 65535 && '\\' !in url && url.length <= 8192)
    val (body, usage) = try {
        fetchDocument(connect(uri), YAML_LIMIT)
    } catch (_: Exception) {
        throw ImportFailure(R.string.import_network_error)
    }
    val document = snapshot(body.decodeToString(throwOnInvalidSequence = true), uri, allowed,
        binary = { child, limit -> fetchDocument(connect(child), limit).first }) { child, limit ->
            fetchDocument(connect(child), limit).first.decodeToString(throwOnInvalidSequence = true)
        }
    val parsed = parseDocument(document, requireEndpoint = keepNodes) ?: throw ImportFailure(R.string.import_profile_error)
    return parsed.copy(remote = true, usage = usage,
        grants = if (keepNodes && allowed.isNotEmpty()) sealImport(allowed.joinToString("\n")) else null,
        sealedNodes = if (keepNodes) sealImport(document) else null)
}

internal fun fetchDocument(connection: HttpsURLConnection, limit: Int): Pair<ByteArray, Usage?> {
    try {
        connection.apply {
            connectTimeout = 10000
            readTimeout = 15000
            useCaches = false
            instanceFollowRedirects = false
            // 携带 clash.meta 兼容标识，避免面板按旧版 Clash 过滤 anytls、vless、hysteria2 等协议。
            setRequestProperty("User-Agent", "ClashLite/Android clash.meta")
        }
        require(connection.responseCode == 200 && connection.contentLengthLong <= limit)
        val usage = parseUsage(connection.getHeaderField("subscription-userinfo"))
        val body = connection.inputStream.use { it.bounded(limit) }
        return body to usage
    } finally {
        connection.disconnect()
    }
}

fun resolveImport(raw: String, source: Int, allowed: Set<String> = emptySet(),
                  ask: (String) -> Unit = {}, failure: (Int) -> Unit = {}): Inspection? = try {
    val text = raw.trim()
    when {
        source == 1 -> snapshot(text, null, allowed,
            binary = { child, limit -> fetchDocument(child.toURL().openConnection() as HttpsURLConnection, limit).first },
            download = { child, limit -> fetchDocument(child.toURL().openConnection() as HttpsURLConnection, limit)
                .first.decodeToString(throwOnInvalidSequence = true) }).let { document ->
            inspectDocument(document, 1, requireEndpoint = true)?.takeIf { it.count > 0 }?.copy(sealedNodes = sealImport(document))
        }
        text.startsWith("https://", true) && (source == 0 ||
            (text.none { it == '\n' || it == '\r' } && URI(text.substringBefore('#')).userInfo == null)) -> requestSubscription(text, true, allowed).copy(encryptedLink = sealImport(text))
        source == 0 -> null
        else -> parseDocument(text, requireEndpoint = true)?.let { parsed ->
            if (text.length <= 8192) sealImport(text).let { parsed.copy(encryptedLink = it, sealedNodes = it) } else null
        }
    }
} catch (e: ProviderConsent) {
    ask(e.site)
    null
} catch (e: InvalidProvider) {
    failure(e.reason)
    null
} catch (e: ImportFailure) {
    failure(e.reason)
    null
} catch (_: Exception) { null }

internal fun refreshSubscription(link: String, grants: String?, extra: Set<String>,
                                 failure: (Int) -> Unit = {}): Subscription? = try {
    val url = LinkVault.open(link)
    val allowed = grants?.let { LinkVault.open(it).lines().toSet() }.orEmpty() + extra
    require(allowed.size <= 32)
    val result = requestSubscription(url, true, allowed)
    result.copy(encryptedLink = link).toSubscription()
} catch (e: ProviderConsent) {
    throw e
} catch (e: InvalidProvider) {
    failure(e.reason)
    null
} catch (e: ImportFailure) {
    failure(e.reason)
    null
} catch (_: Exception) { null }

fun revealLink(ciphertext: String): String? = try {
    LinkVault.open(ciphertext)
} catch (_: Exception) { null }

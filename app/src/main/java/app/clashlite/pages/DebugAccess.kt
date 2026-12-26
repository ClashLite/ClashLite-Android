package app.clashlite.pages

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

// 单调时钟在重启后归零，过期或超出冷却范围的旧时间戳不再有效。
internal fun remainingWait(until: Long, now: Long): Int {
    val ms = until - now
    return if (ms in 1..30000L) ((ms + 999) / 1000).toInt() else 0
}

internal fun verifyDebugAccess(input: CharArray, verifier: String): Boolean {
    if (input.isEmpty() || verifier.isEmpty()) return false
    return runCatching {
        val decoder = Base64.getDecoder()
        val salt = decoder.decode(verifier.substringBefore('.'))
        val expected = decoder.decode(verifier.substringAfter('.'))
        require(salt.size == 16 && expected.size == 32)
        val spec = PBEKeySpec(input, salt, 600000, 256)
        try {
            val actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { MessageDigest.isEqual(expected, actual) } finally { actual.fill(0) }
        } finally { spec.clearPassword() }
    }.getOrDefault(false)
}

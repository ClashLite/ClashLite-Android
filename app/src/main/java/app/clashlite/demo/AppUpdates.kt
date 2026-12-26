package app.clashlite.demo

import android.content.SharedPreferences
import androidx.compose.runtime.*
import app.clashlite.R
import app.clashlite.BuildConfig
import kotlinx.coroutines.*

internal class AppUpdates(private val prefs: SharedPreferences) {
    var automatic by mutableStateOf(prefs.getBoolean("app.auto", true))
        private set
    var beta by mutableStateOf(prefs.getBoolean("app.beta", BuildConfig.VERSION_NAME.contains('-')))
        private set
    var mirror by mutableStateOf(prefs.getString("app.mirror",null)?.takeIf { it in downloadMirrors }
        ?: downloadMirrors.first())
        private set
    var status by mutableIntStateOf(0)
        private set
    var release by mutableStateOf<Release?>(null)
        private set
    var manual by mutableStateOf(false)
        private set
    var transferring by mutableStateOf(false)
    private var next = 0L

    fun enable(value: Boolean) {
        automatic = value
        prefs.edit().putBoolean("app.auto",value).apply()
    }

    fun channel(preview: Boolean) {
        if (transferring || beta == preview) return
        beta = preview
        prefs.edit().putBoolean("app.beta", preview).apply()
        status = 0
        release = null
        manual = false
        next = 0
    }

    fun selectMirror(index: Int) {
        if (transferring) return
        mirror = downloadMirrors[index]
        prefs.edit().putString("app.mirror",mirror).apply()
    }

    fun checkNow() {
        if (!transferring && status != R.string.testing) manual = true
    }

    // 与前台生命周期绑定。与桌面相同，首次延迟 15 秒，成功间隔 3 小时，错误后 10 分钟再试。
    suspend fun monitor(version: String, announce: (String) -> Unit) {
        if (!manual) {
            if (!automatic) return
            delay(15000)
            delay((next - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
        while (manual || automatic) {
            if (transferring) { delay(15000); continue }
            val preview = beta
            val previous = release
            val oldStatus = status
            status = R.string.testing
            try {
                val candidate = withContext(Dispatchers.IO) { latestRelease(preview) }
                currentCoroutineContext().ensureActive()
                if (preview != beta) return
                release = candidate?.takeIf { it.newerThan(version) }
                status = when {
                    candidate == null -> R.string.no_android
                    release == null -> R.string.up_to_date
                    else -> R.string.release_available
                }
                release?.takeIf { !manual && it != previous }?.let { announce(it.version) }
            } catch (e: CancellationException) {
                if (preview == beta && status == R.string.testing) status = oldStatus
                throw e
            } catch (_: Exception) {
                status = R.string.release_error
                release = null
            }
            val interval = if (status == R.string.release_error) 600000L else 10800000L
            next = android.os.SystemClock.elapsedRealtime() + interval
            if (manual) { manual = false; return }
            delay(interval)
        }
    }
}

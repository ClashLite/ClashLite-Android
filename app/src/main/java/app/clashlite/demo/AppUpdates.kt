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
    var checking by mutableStateOf(false)
        private set
    var release by mutableStateOf<Release?>(null)
        private set
    var manual by mutableStateOf(false)
        private set
    var showRelease by mutableStateOf(false)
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
        checking = false
        release = null
        showRelease = false
        manual = false
        next = 0
    }

    fun selectMirror(index: Int) {
        if (transferring) return
        mirror = downloadMirrors[index]
        prefs.edit().putString("app.mirror",mirror).apply()
    }

    fun checkNow() {
        if (!transferring && !checking) manual = true
    }

    // 与前台生命周期绑定。每次冷启动立即检查，成功间隔 3 小时，错误后 10 分钟再试。
    suspend fun monitor(version: String, announce: (Int) -> Unit) {
        if (!manual) {
            if (!automatic) return
            delay((next - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }
        while (manual || automatic) {
            if (transferring || showRelease) { delay(15000); continue }
            val preview = beta
            val previous = release
            val requested = manual
            checking = true
            val result = try {
                val candidate = withContext(Dispatchers.IO) { latestRelease(preview) }
                currentCoroutineContext().ensureActive()
                if (preview != beta) return
                release = candidate?.takeIf { it.newerThan(version) }
                when {
                    candidate == null -> R.string.no_android
                    release == null -> R.string.up_to_date
                    else -> R.string.release_available
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                R.string.release_error
            } finally {
                checking = false
            }
            // 手动检查总是反馈，自动检查只提醒首次发现的可用版本。
            if (shouldNotifyUpdate(requested, result, previous, release)) {
                if (result == R.string.release_available) showRelease = true else announce(result)
            }
            val interval = if (result == R.string.release_error) 600000L else 10800000L
            next = android.os.SystemClock.elapsedRealtime() + interval
            if (requested) { manual = false; return }
            delay(interval)
        }
    }
}

internal fun shouldNotifyUpdate(manual: Boolean, result: Int, previous: Release?, current: Release?) =
    manual || result == R.string.release_available && current != null && previous?.version != current.version

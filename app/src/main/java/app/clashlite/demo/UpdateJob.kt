package app.clashlite.demo

import android.app.ActivityManager
import android.app.job.*
import android.content.ComponentName
import android.content.Context
import app.clashlite.vpn.TunnelService
import app.clashlite.vpn.syncRules
import java.lang.ref.WeakReference
import kotlinx.coroutines.*

internal fun Profile.scheduled() = autoRules || ruleSets.isNotEmpty() ||
    (source == 0 && interval in 1..10080 && !subscription?.encryptedLink.isNullOrBlank())

// JobService 与 MainActivity 同进程。只弱引用状态，UI 退出后任务不会常驻。
internal object Updates {
    private const val ID = 2107
    private var current = WeakReference<DemoState>(null)
    fun state(context: Context): DemoState {
        val app = context.applicationContext
        return current.get() ?: DemoState(app.getSharedPreferences("demo", Context.MODE_PRIVATE)) {
            schedule(app, it)
        }.also {
            current = WeakReference(it)
            schedule(app, it.profiles)
        }
    }

    private fun schedule(context: Context, profiles: List<Profile>) {
        val manager = context.getSystemService(JobScheduler::class.java)
        val needed = profiles.any { it.scheduled() }
        if (needed == (manager.getPendingJob(ID) != null)) return
        if (!needed) manager.cancel(ID)
        else manager.schedule(JobInfo.Builder(ID, ComponentName(context, UpdateJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(15 * 60_000L).setPersisted(true).build())
    }
}

class UpdateJob : JobService() {
    private var task: Job? = null

    // 只查询本应用的服务，避免 UI 不在时覆盖正在使用的节点配置。
    @Suppress("DEPRECATION")
    private fun idle(): Boolean = runCatching {
        getSystemService(ActivityManager::class.java).getRunningServices(Int.MAX_VALUE)
            .none { it.service.className == TunnelService::class.java.name && (it.started || it.foreground) }
    }.getOrDefault(false)

    override fun onStartJob(params: JobParameters): Boolean {
        task?.cancel()
        task = CoroutineScope(Dispatchers.Main).launch {
            try {
                val state = Updates.state(this@UpdateJob)
                if (state.profiles.any { it.autoRules }) {
                    val ok = withContext(Dispatchers.IO) { applicationContext.syncRules(false) }
                    if (!ok) state.log(app.clashlite.R.string.verify_fail, false)
                }
                for (profile in state.profiles) {
                    val dueSets = profile.ruleSets.filter { System.currentTimeMillis() - it.updated >= 86400000L }
                    if (dueSets.isEmpty()) continue
                    if (!idle() || state.busy || state.running) break
                    val next = withContext(Dispatchers.IO) {
                        runCatching {
                            dueSets.fold(profile) { current, item ->
                                ensureActive()
                                val fresh = fetchSet(item.name, LinkVault.open(item.link), item.format, item.behavior)
                                current.withSet(fresh, current.routes.getValue("set:" + item.name))
                            }
                        }.getOrNull()
                    }
                    ensureActive()
                    if (next == null) state.log(app.clashlite.R.string.verify_fail, false)
                    else if (idle() && !state.busy && !state.running && state.profiles.any { it === profile })
                        state.save(next)
                }
                val due = state.profiles.filter { it.updateDue(System.currentTimeMillis()) }
                for (profile in due) {
                    ensureActive()
                    if (state.busy || state.running || !idle()) break
                    if (state.profiles.any { it.id == profile.id && it.updateDue(System.currentTimeMillis()) })
                        state.updateSubscription(profile.id, ::idle)
                }
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        return false
    }
    override fun onDestroy() {
        task?.cancel()
        super.onDestroy()
    }
}

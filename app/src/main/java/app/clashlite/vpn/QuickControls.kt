package app.clashlite.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.Context
import android.provider.Settings
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.clashlite.MainActivity
import app.clashlite.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

internal const val NEXT_NODE = "app.clashlite.NEXT_NODE"
internal const val NODE_CHANGED = 13
internal const val TILE_ENTRY = "app.clashlite.TileEntry"
internal const val VPN_NOTIFICATION = 10

// 磁贴与服务同在 :vpn。仅在下拉面板可见时订阅，不创建内核或绑定 UI。
internal fun openVpnSettings(context: Context, unavailable: () -> Unit) {
    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .recoverCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { unavailable() }
}

internal data class QuickState(val session: String, val stop: PendingIntent?, val managed: Boolean)
internal val quickState = MutableStateFlow<QuickState?>(null)

internal fun tileAction(running: Boolean, starting: Boolean, managed: Boolean) = when {
    starting -> R.string.vpn_connecting
    !running -> R.string.start
    managed -> R.string.vpn_settings
    else -> R.string.stop
}

class VpnTile : TileService() {
    private var listener: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listener?.cancel()
        listener = CoroutineScope(Dispatchers.Main.immediate).launch {
            quickState.collect { current ->
                qsTile?.apply {
                    state = when {
                        current == null -> Tile.STATE_INACTIVE
                        current.stop == null -> Tile.STATE_UNAVAILABLE
                        else -> Tile.STATE_ACTIVE
                    }
                    label = "ClashLite"
                    val description = getString(tileAction(current != null,
                        current != null && current.stop == null, current?.managed == true))
                    contentDescription = "ClashLite · $description"
                    if (Build.VERSION.SDK_INT >= 29) subtitle = description
                    updateTile()
                }
            }
        }
    }

    override fun onStopListening() {
        listener?.cancel()
        listener = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val current = quickState.value
        val action = Runnable {
            if (quickState.value != current) return@Runnable
            if (current == null || current.managed) launchControl(current?.managed == true)
            else try { current.stop?.send() } catch (_: PendingIntent.CanceledException) { }
        }
        if (isLocked) unlockAndRun(action) else action.run()
    }

    // API 26–33 只有 Intent 重载，34 起走 PendingIntent。
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchControl(managed: Boolean) {
        val intent = if (managed) Intent(Settings.ACTION_VPN_SETTINGS) else Intent().setClassName(this, TILE_ENTRY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, intent, PendingIntent.FLAG_IMMUTABLE))
        } else startActivityAndCollapse(intent)
    }
}

internal fun TunnelService.vpnNotification(session: String, members: IntArray, selected: Int,
                                           direct: Boolean, failed: Boolean = false, managed: Boolean = false, balanced: Boolean = false, flow: Flow = Flow(0, 0, -1)): Notification {
    val manager = getSystemService(NotificationManager::class.java)
    val channel = "vpn"
    if (manager.getNotificationChannel(channel) == null)
        manager.createNotificationChannel(NotificationChannel(channel,"ClashLite VPN", NotificationManager.IMPORTANCE_LOW))
    val open = PendingIntent.getActivity(this,2,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
    fun control(action: String) = PendingIntent.getService(this, 1,
        Intent(this, TunnelService::class.java).setAction(action).setData(Uri.parse("clashlite://control/$session")),
        PendingIntent.FLAG_IMMUTABLE)
    val position = members.indexOf(selected)
    val body = when {
        failed -> getString(R.string.node_change_failed)
        position < 0 -> getString(R.string.vpn_connecting)
        else -> notificationRates(flow)
    }
    val builder = Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_server_stack_01)
        .setContentTitle("ClashLite VPN").setContentText(body).setContentIntent(open)
        .setShowWhen(false).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
    val stop = when {
        position < 0 -> null
        managed -> PendingIntent.getActivity(this,4,Intent(Settings.ACTION_VPN_SETTINGS),PendingIntent.FLAG_IMMUTABLE)
        else -> control(DISCONNECT)
    }
    if (stop != null) {
        if (!direct && !balanced && members.size > 1)
            builder.addAction(Notification.Action.Builder(null,getString(R.string.next_node),control(NEXT_NODE)).build())
        builder.addAction(Notification.Action.Builder(null,getString(if (managed) R.string.vpn_settings else R.string.stop),stop).build())
    }
    quickState.value = QuickState(session, stop, managed)
    return builder.build()
}

package com.moyu.dlna.dlna

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.moyu.dlna.MoyuApp
import com.moyu.dlna.R
import com.moyu.dlna.Settings
import com.moyu.dlna.download.DownloadEngine
import com.moyu.dlna.state.AppState
import com.moyu.dlna.ui.MainActivity
import com.moyu.dlna.util.NetworkUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DlnaForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.moyu.dlna.action.START"
        const val ACTION_STOP = "com.moyu.dlna.action.STOP"
        private const val NOTIFICATION_ID = 20241201

        fun start(context: Context) {
            val intent = Intent(context, DlnaForegroundService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                @Suppress("DEPRECATION")
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, DlnaForegroundService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var httpServer: DlnaHttpServer? = null
    private var ssdp: SsdpResponder? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var lastCastTitle: String? = null

    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        DownloadEngine.init(this)
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdown()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> if (httpServer == null) startReceiver()
        }
        return START_STICKY
    }

    private fun startReceiver() {
        val ip = NetworkUtils.getLocalIp(this)
        if (ip.isNullOrBlank()) {
            AppState.postMessage("未获取到局域网 IP，请确认已连接 WiFi")
            return
        }

        acquireMulticastLock()
        scope.launch {
            val server = DlnaHttpServer(this@DlnaForegroundService, ip, Settings.uuid) { media ->
                lastCastTitle = media.title
                if (Settings.autoDownload) {
                    DownloadEngine.enqueue(media, auto = true)
                    AppState.postMessage("自动下载已开始：${media.title}")
                } else {
                    AppState.postMessage("已收到投屏：${media.title}")
                }
                updateNotification()
            }
            val port = server.start()
            httpServer = server

            val responder = SsdpResponder(this@DlnaForegroundService, ip, port, Settings.uuid)
            responder.start()
            ssdp = responder

            withContext(Dispatchers.Main) {
                AppState.setRunning(true)
                AppState.setAddress("http://$ip:$port/desc.xml")
                AppState.postMessage("DLNA 接收端已启动，等待投屏")
                updateNotification()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun acquireMulticastLock() {
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("moyu_dlna")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, DlnaForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val subtitle = lastCastTitle?.let { "最近投屏：$it" }
            ?: "${NetworkUtils.getLocalIp(this) ?: "未连接 WiFi"} · 等待投屏"

        val builder = Notification.Builder(this, MoyuApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(getString(R.string.service_running))
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_stat_notify),
                    getString(R.string.action_stop), stopIntent
                ).build()
            )
        return builder.build()
    }

    private fun updateNotification() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Exception) {
        }
    }

    private fun shutdown() {
        ssdp?.stop()
        httpServer?.stop()
        ssdp = null
        httpServer = null
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {
        }
        multicastLock = null
        AppState.setRunning(false)
        AppState.setAddress("")
        AppState.postMessage(getString(R.string.service_stopped))
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

package com.moyu.dlna.dlna

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DlnaForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.moyu.dlna.action.START"
        const val ACTION_STOP = "com.moyu.dlna.action.STOP"
        const val ACTION_RESTART = "com.moyu.dlna.action.RESTART"
        private const val NOTIFICATION_ID = 20241201

        fun start(context: Context) {
            dispatch(context, ACTION_START)
        }

        fun stop(context: Context) {
            dispatch(context, ACTION_STOP)
        }

        /** 彻底关闭旧的 HTTP / SSDP 后重新读取 IP 并初始化，用于首次启动失败或网络切换。 */
        fun restart(context: Context) {
            dispatch(context, ACTION_RESTART)
        }

        private fun dispatch(context: Context, action: String) {
            val intent = Intent(context, DlnaForegroundService::class.java).setAction(action)
            if (action == ACTION_STOP) {
                try {
                    @Suppress("DEPRECATION")
                    context.startService(intent)
                } catch (_: Exception) {
                }
                return
            }
            val startOnce = {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        ContextCompat.startForegroundService(context, intent)
                    } else {
                        @Suppress("DEPRECATION")
                        context.startService(intent)
                    }
                    true
                } catch (_: Exception) {
                    false
                }
            }
            if (!startOnce()) {
                // 某些 ROM 在 Activity 刚进入前台时仍会短暂拒绝，延迟到主线程下一轮再试。
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!startOnce()) {
                        AppState.postMessage("系统延迟了服务启动，请稍候或点击重启接收端")
                    }
                }, 1000)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var httpServer: DlnaHttpServer? = null
    private var ssdp: SsdpResponder? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var lastCastTitle: String? = null
    private var currentIp: String? = null
    private var retryJob: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        DownloadEngine.init(this)
        startForeground(NOTIFICATION_ID, buildNotification())
        registerNetworkCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                retryJob?.cancel()
                teardown()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> restartReceiver()
            else -> if (httpServer == null) startReceiver()
        }
        return START_STICKY
    }

    private fun registerNetworkCallback() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        connectivityManager = manager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                handleNetworkChange()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                handleNetworkChange()
            }

            override fun onLost(network: Network) {
                handleNetworkChange()
            }
        }
        networkCallback = callback
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: Exception) {
        }
    }

    /** WiFi 刚连上或 IP 变化时重建接收端，避免首次启动时拿不到 IP 就永久失效。 */
    private fun handleNetworkChange() {
        scope.launch {
            delay(1500)
            val ip = NetworkUtils.getLocalIp(this@DlnaForegroundService)
            when {
                ip.isNullOrBlank() -> Unit
                currentIp == null -> startReceiver()
                ip != currentIp -> {
                    withContext(Dispatchers.Main) {
                        AppState.postMessage("网络已变化，正在重新初始化接收端")
                    }
                    restartReceiver()
                }
            }
        }
    }

    private fun startReceiver() {
        retryJob?.cancel()
        val ip = NetworkUtils.getLocalIp(this)
        if (ip.isNullOrBlank()) {
            AppState.postMessage("未获取到局域网 IP，正在等待网络就绪…")
            retryJob = scope.launch {
                repeat(20) {
                    delay(1500)
                    val retryIp = NetworkUtils.getLocalIp(this@DlnaForegroundService)
                    if (!retryIp.isNullOrBlank()) {
                        startReceiver()
                        return@launch
                    }
                }
                AppState.postMessage("仍未获取到局域网 IP，请连接 WiFi 后点击重启接收端")
            }
            return
        }
        if (httpServer != null && currentIp == ip) return
        if (httpServer != null) teardown()

        currentIp = ip
        acquireMulticastLock()
        scope.launch {
            try {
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
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    teardown()
                    AppState.postMessage("接收端启动失败：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    private fun restartReceiver() {
        retryJob?.cancel()
        teardown()
        startReceiver()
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

    /** 只释放资源，不改变对外状态；供重启与销毁共用。 */
    private fun teardown() {
        ssdp?.stop()
        httpServer?.stop()
        ssdp = null
        httpServer = null
        currentIp = null
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    private fun shutdown() {
        teardown()
        AppState.setRunning(false)
        AppState.setAddress("")
        AppState.postMessage(getString(R.string.service_stopped))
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
        val restartIntent = PendingIntent.getService(
            this, 2, Intent(this, DlnaForegroundService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val subtitle = lastCastTitle?.let { "最近投屏：$it" }
            ?: "${currentIp ?: NetworkUtils.getLocalIp(this) ?: "未连接 WiFi"} · 等待投屏"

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
                    "重启接收端", restartIntent
                ).build()
            )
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

    override fun onDestroy() {
        retryJob?.cancel()
        try {
            networkCallback?.let { connectivityManager?.unregisterNetworkCallback(it) }
        } catch (_: Exception) {
        }
        shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

package com.nonvioce.cal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.nonvioce.cal.tools.McpPortPolicy

/**
 * 托管 MCP HTTP 服务器的前台服务（批次 7），对照 Flutter 侧 `McpService.java`。
 *
 * 行为：
 *  · 只在用户点「启动」时由 ACTION_START 拉起，不随 App 启动自启；
 *  · START_NOT_STICKY + onTaskRemoved 停服：进程/任务被清掉时不自动复活、
 *    停止时释放监听端口（与 Flutter 版 START_STICKY 的差异见 PROGRESS 记录）；
 *  · 已在跑且端口未变不重复启动；端口改了先停后起（否则新端口静默不生效）；
 *  · 端口非法 / 被占用 / 启动异常写入 [lastError]，设置页状态区与 Toast 显示；
 *  · 通知渠道固定 id + IMPORTANCE_LOW + 不显示角标，小图标用单色 vector，
 *    强调色从 MD3 主题 colorPrimary / colorError 解析。
 */
class McpService : Service() {

    private var server: McpServer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == null) {
            // 系统重启服务（null intent）不自动拉起，遵守「只在用户点击时启动」。
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }

        if (ACTION_STOP == intent.action) {
            lastError = null
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }

        val port = intent.getIntExtra(EXTRA_PORT, AppSettings.DEFAULT_MCP_PORT)
        val validation = McpPortPolicy.validate(port)
        if (validation != null) {
            // 已经有服务在跑时，先停掉旧实例再报错，避免旧监听端口泄漏。
            stopServer()
            failStart(port, validation)
            return START_NOT_STICKY
        }

        if (!running) {
            startServer(port)
        } else if (port != currentPort) {
            // 改端口：先停后起；stopServer 刻意不 stopSelf（见 stopServer 注释）。
            stopServer()
            startServer(port)
        } else {
            // 每次 startForegroundService() 都会重新置位 5 秒内必须 startForeground 的义务，
            // 重复触发（快速双击 / 端口未变）也必须再发一次前台通知。
            startForeground(NOTIFICATION_ID, buildNotification(port, failed = false))
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        lastError = null
        stopServer()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    /** Android 15+ 对 dataSync 前台服务有 6 小时运行上限，到点系统回调 onTimeout。 */
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleFgsTimeout()
    }

    override fun onTimeout(startId: Int) {
        handleFgsTimeout()
    }

    private fun handleFgsTimeout() {
        lastError = "MCP 服务已达到系统前台运行时长上限（6 小时），已自动停止"
        Log.w(TAG, "MCP 服务已达到系统前台运行时长上限（6 小时），已自动停止")
        stopServer()
        stopSelf()
    }

    // ── Server lifecycle ──────────────────────────────────────────

    private fun startServer(port: Int) {
        lastError = null
        var candidate: McpServer? = null
        try {
            val s = McpServer(port)
            candidate = s
            // NanoHTTPD.start() 在调用线程完成 socket bind，端口冲突会在这里抛
            // BindException，可以直接给出明确文案而不是静默 running=false。
            s.start()
            server = s
            running = true
            currentPort = port
            startForeground(NOTIFICATION_ID, buildNotification(port, failed = false))
            Log.i(TAG, "MCP server started on port $port")
        } catch (e: Exception) {
            cleanupFailed(candidate)
            failStart(port, McpPortPolicy.startFailureMessage(port, e))
        }
    }

    private fun cleanupFailed(candidate: McpServer?) {
        try {
            candidate?.stopServer()
        } catch (_: Throwable) {
            // 绑定失败时 close 可能再抛，忽略即可。
        }
    }

    private fun failStart(port: Int, message: String) {
        running = false
        server = null
        lastError = message
        Log.e(TAG, "MCP 启动失败：$message")
        // 由 startForegroundService 拉起时，5 秒内必须先 startForeground 再退出，
        // 否则系统会抛 ForegroundServiceDidNotStartInTime 类异常把进程带崩。
        try {
            startForeground(NOTIFICATION_ID, buildNotification(port, failed = true))
        } catch (_: Throwable) {
            // 渠道不可用等异常时也要保证能干净退出（未授通知权限本身不会抛异常，只是通知不显示）。
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * 纯拆除：停 HTTP 服务器并撤前台通知；**刻意不 stopSelf()**。
     * 改端口重启走的是 `stopServer(); startServer(port);`，若这里 stopSelf()，
     * 系统回调 onDestroy() 会再次 stopServer() 把刚起的新服务器拆掉。
     * stopSelf() 只在 ACTION_STOP / 失败 / onTaskRemoved 分支调用。
     */
    private fun stopServer() {
        running = false
        val s = server
        server = null
        if (s != null) {
            try {
                s.stopServer()
            } catch (e: Exception) {
                Log.w(TAG, "停止 MCP server 异常", e)
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        Log.i(TAG, "MCP server stopped")
    }

    // ── Notification ──────────────────────────────────────────────

    // 最小权限（批次 34）：清单不声明 POST_NOTIFICATIONS，也不在运行时申请。
    // Android 13+ 未授通知权限时，创建渠道与 startForeground 都合法（不抛异常），
    // 系统只是不展示前台通知；服务本体与 HTTP 监听不受影响。
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.mcp_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            )
            channel.description = getString(R.string.mcp_channel_description)
            channel.setShowBadge(false)
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(port: Int, failed: Boolean): Notification {
        val launchIntent = Intent(this, CalculatorActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, McpService::class.java).setAction(ACTION_STOP)
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        val colorAttr = if (failed) {
            com.google.android.material.R.attr.colorError
        } else {
            com.google.android.material.R.attr.colorPrimary
        }
        val fallbackColor = if (failed) 0xFFB00020.toInt() else 0xFF6750A4.toInt()

        val title = getString(
            if (failed) R.string.mcp_notification_failed_title
            else R.string.mcp_notification_title,
        )
        val text = if (failed) {
            lastError ?: getString(R.string.mcp_notification_failed_text)
        } else {
            getString(R.string.mcp_notification_text, port)
        }

        builder
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_mcp)
            .setColor(resolveThemeColor(colorAttr, fallbackColor))
            .setOngoing(!failed)
            .setContentIntent(pendingIntent)

        if (!failed) {
            builder.addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.mcp_action_stop),
                stopPendingIntent,
            )
        }
        return builder.build()
    }

    private fun resolveThemeColor(attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        if (!theme.resolveAttribute(attr, tv, true)) return fallback
        return if (tv.resourceId != 0) {
            ContextCompat.getColor(this, tv.resourceId)
        } else {
            tv.data
        }
    }

    companion object {
        private const val TAG = "McpService"
        private const val CHANNEL_ID = "mcp_server_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.nonvioce.cal.action.MCP_START"
        const val ACTION_STOP = "com.nonvioce.cal.action.MCP_STOP"
        const val EXTRA_PORT = "com.nonvioce.cal.extra.MCP_PORT"

        @Volatile
        private var running = false

        @Volatile
        private var currentPort = AppSettings.DEFAULT_MCP_PORT

        @Volatile
        private var lastError: String? = null

        fun isRunning(): Boolean = running

        fun getPort(): Int = currentPort

        fun getLastError(): String? = lastError

        fun clearError() {
            lastError = null
        }
    }
}

package com.nonvioce.cal;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import java.io.IOException;

/**
 * Android foreground Service that hosts the MCP HTTP server.
 * Survives Activity lifecycle changes and shows a persistent notification
 * while the server is running.
 *
 * 本工程已剥离插件能力，所以这里不再依赖 AppSession / PluginManager，
 * 而是直接把 McpServer 构造出来——计算全部由 SymjaBridge 单例承担。
 */
public class McpService extends Service {

    private static final String TAG = "McpService";
    private static final String CHANNEL_ID = "mcp_server_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final int DEFAULT_PORT = 8734;

    public static final String ACTION_START = "com.nonvioce.cal.action.MCP_START";
    public static final String ACTION_STOP  = "com.nonvioce.cal.action.MCP_STOP";
    public static final String EXTRA_PORT   = "com.nonvioce.cal.extra.MCP_PORT";

    private static volatile boolean running = false;
    private static volatile int currentPort = DEFAULT_PORT;

    private McpServer server;
    private Thread serverThread;

    /** Check whether the MCP server is currently running. */
    public static boolean isRunning() {
        return running;
    }

    /** Get the port the server is listening on (or last known port). */
    public static int getPort() {
        return currentPort;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopServer();
            // 只有「真的要把服务停掉」这条分支才 stopSelf()。
            // 它不能放在 stopServer() 里：改端口重启时 onStartCommand 会先
            // stopServer() 再 startServer()，而 stopSelf() 触发的 onDestroy()
            // 又会回头 stopServer() 把刚起的服务器拆掉。
            stopSelf();
            return START_NOT_STICKY;
        }

        int port = (intent != null) ? intent.getIntExtra(EXTRA_PORT, DEFAULT_PORT) : DEFAULT_PORT;

        if (!running) {
            startServer(port);
        } else if (port != currentPort) {
            // 端口改了：原来"已经在跑就不动"会让新端口静默不生效
            // （设置页改了端口却还连在旧端口上，最难查的那种）
            stopServer();
            startServer(port);
        }

        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null; // Not a bound service
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    // ── Server lifecycle ──────────────────────────────────────────

    private void startServer(int port) {
        try {
            server = new McpServer(port);
            serverThread = new Thread(() -> {
                try {
                    server.start();
                } catch (IOException e) {
                    Log.e(TAG, "Failed to start MCP server", e);
                    running = false;
                }
            }, "McpServerThread");
            serverThread.setDaemon(true);
            serverThread.start();

            running = true;
            currentPort = port;
            Log.i(TAG, "MCP server started on port " + port);

            startForeground(NOTIFICATION_ID, buildNotification(port));

        } catch (Exception e) {
            Log.e(TAG, "Error starting MCP server", e);
            running = false;
        }
    }

    /**
     * 纯拆除：停掉 HTTP 服务器并撤掉前台通知。
     *
     * **刻意不调 stopSelf()**：改端口重启走的是 onStartCommand 里的
     * `stopServer(); startServer(port);`，一旦这里 stopSelf()，系统随后回调的
     * onDestroy() 会再进一次 stopServer()，把刚起的新服务器拆掉 —— 端口改了却
     * 连不上，最难查的那种。stopSelf() 只在 ACTION_STOP 分支调（见 onStartCommand）。
     *
     * 也正因为不 stopSelf()，紧接着的 startForeground() 仍然合法：
     * Android 12+ 上「先 stopSelf 再 startForeground」会抛
     * ForegroundServiceDidNotStartInTimeException 之类的异常。
     */
    private void stopServer() {
        running = false;
        if (server != null) {
            server.stopServer();
            server = null;
        }
        serverThread = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        Log.i(TAG, "MCP server stopped");
    }

    // ── Notification ──────────────────────────────────────────────

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "MCP 服务器",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("MCP 服务器运行状态通知");
            channel.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(int port) {
        Intent launchIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, McpService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
                .setContentTitle("MCP 服务器运行中")
                .setContentText("端口: " + port + " — 点击打开应用")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setOngoing(true)
                .setContentIntent(pendingIntent)
                .addAction(android.R.drawable.ic_media_pause, "停止",
                        stopPendingIntent)
                .build();
    }
}

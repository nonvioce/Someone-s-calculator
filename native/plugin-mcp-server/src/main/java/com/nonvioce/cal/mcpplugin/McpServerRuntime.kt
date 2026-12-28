package com.nonvioce.cal.mcpplugin

import android.content.Context
import com.nonvioce.cal.plugin.PluginHost
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.BindException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * MCP 服务器运行时控制器（纯插件，不改宿主）。
 *
 * 宿主每次打开插件管理 / 已注册工具 / 工具宿主页都会重新加载插件（新的类加载器），
 * 旧实例里跑着的 HTTP 服务器线程不会随之消失。为了让「重载后的新实例」能看见并
 * 停掉旧实例的服务，运行状态跨实例放在 SharedPreferences（`run_port` / `run_token`），
 * 并通过回环 HTTP 探测与 `POST /__control/stop`（随机 token 鉴权）协调：
 *  · 探测：GET /health 返回的 `instance` 等于保存的 token 才认定「运行中」；
 *  · 停止：向旧实例发控制请求，等端口上的健康检查失败后再返回；
 *  · 自愈：进程重启后残留的旧记录探测失败会自动清掉；
 *  · 看门狗：每 2 秒检查宿主「plugins」偏好里的 enabled.<id> 与插件目录，插件被
 *    禁用 / 卸载后自动停服（纯插件没有宿主生命周期回调，只能自己看）。
 *
 * 注意：纯插件拿不到宿主前台服务，App 进程被系统回收或强行停止后服务会中断。
 */
object McpServerRuntime {

    const val DEFAULT_PORT = 8734
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val PLUGIN_ID = "mcp-server"

    data class Status(val running: Boolean, val port: Int, val error: String?)

    private const val PREFS = "mcp_server_plugin"
    private const val KEY_PORT = "port"
    private const val KEY_RUN_PORT = "run_port"
    private const val KEY_RUN_TOKEN = "run_token"
    private const val HOST_PREFS = "plugins"
    // 宿主 PluginManager 的启用状态键：enabled.<pluginId>（插件被禁用时由看门狗自停）。
    private const val KEY_ENABLED = "enabled.mcp-server"

    private val lock = Any()
    private var host: PluginHost? = null
    private var server: McpHttpServer? = null
    private var runningPort = 0
    private var runningToken = ""
    private var watchdog: Thread? = null
    private var lastError: String? = null
    private val io: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mcp-plugin-io").apply { isDaemon = true }
    }

    fun attach(pluginHost: PluginHost) {
        host = pluginHost
    }

    fun attachedHost(): PluginHost? = host

    // ── 用户端口设置的读写（插件自己的 SharedPreferences） ─────────

    fun savedPort(context: Context): Int {
        val value = prefs(context).getInt(KEY_PORT, DEFAULT_PORT)
        return if (value in MIN_PORT..MAX_PORT) value else DEFAULT_PORT
    }

    fun savePort(context: Context, port: Int) {
        if (port in MIN_PORT..MAX_PORT) prefs(context).edit().putInt(KEY_PORT, port).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hostPrefs(context: Context) =
        context.getSharedPreferences(HOST_PREFS, Context.MODE_PRIVATE)

    private fun appContext(host: PluginHost): Context {
        val raw = host.context
        return raw.applicationContext ?: raw
    }

    // ── 给 UI 用的异步入口（网络探测/停止等待禁止在主线程做） ─────

    fun refreshStatusAsync(host: PluginHost, callback: (Status) -> Unit) {
        io.execute {
            val status = try {
                probeStatus(host)
            } catch (_: Throwable) {
                Status(false, 0, lastError)
            }
            callback(status)
        }
    }

    fun startAsync(host: PluginHost, port: Int, callback: (String?) -> Unit) {
        io.execute {
            val err = try {
                start(host, port)
            } catch (t: Throwable) {
                describe(t)
            }
            callback(err)
        }
    }

    fun stopAsync(host: PluginHost, callback: (String?) -> Unit) {
        io.execute {
            val err = try {
                stop(host)
            } catch (t: Throwable) {
                describe(t)
            }
            callback(err)
        }
    }

    /** 同步探测当前状态（不要在 UI 主线程调用：会做回环 HTTP 探测）。 */
    fun probeStatus(host: PluginHost): Status {
        val ctx = appContext(host)
        synchronized(lock) {
            if (server != null && runningPort > 0) return Status(true, runningPort, lastError)
        }
        val ctxPrefs = prefs(ctx)
        val port = ctxPrefs.getInt(KEY_RUN_PORT, 0)
        val token = ctxPrefs.getString(KEY_RUN_TOKEN, "").orEmpty()
        if (port > 0 && token.isNotEmpty()) {
            if (probeHealth(port, token)) return Status(true, port, lastError)
            synchronized(lock) {
                if (ctxPrefs.getString(KEY_RUN_TOKEN, "") == token) {
                    ctxPrefs.edit().remove(KEY_RUN_PORT).remove(KEY_RUN_TOKEN).commit()
                }
            }
        }
        return Status(false, 0, lastError)
    }

    /** 启动服务器；成功返回 null，失败返回错误文案。 */
    fun start(host: PluginHost, port: Int): String? {
        val ctx = appContext(host)
        if (port !in MIN_PORT..MAX_PORT) return "端口需在 $MIN_PORT..$MAX_PORT 之间"
        synchronized(lock) {
            if (server != null) {
                if (runningPort == port) return null
                stopOwnLocked(ctx)
            }
        }
        // 旧插件实例（宿主重载前）可能仍在监听：先请它退出，避免端口冲突/双实例
        val remote = existingRemote(ctx)
        if (remote != null) {
            requestRemoteStop(remote.first, remote.second)
            if (!waitUntilGone(remote.first, remote.second, 3000)) {
                val err = "端口 ${remote.first} 上的旧 MCP 服务没有响应停止请求"
                synchronized(lock) { lastError = err }
                return err
            }
        }
        val token = UUID.randomUUID().toString()
        val api = McpApi(host, token) {
            io.execute { stopOwnFromControl(host, token) }
        }
        val newServer = McpHttpServer(port, api)
        val failure = try {
            newServer.start()
            null
        } catch (t: Throwable) {
            runCatching { newServer.stop() }
            describeBind(port, t)
        }
        if (failure != null) {
            synchronized(lock) { lastError = failure }
            return failure
        }
        synchronized(lock) {
            server = newServer
            runningPort = port
            runningToken = token
            lastError = null
        }
        prefs(ctx).edit()
            .putInt(KEY_RUN_PORT, port)
            .putString(KEY_RUN_TOKEN, token)
            .commit()
        startWatchdog(ctx, token)
        return null
    }

    /** 停止服务器（自己实例或旧实例）；成功返回 null，失败返回错误文案。 */
    fun stop(host: PluginHost): String? {
        val ctx = appContext(host)
        synchronized(lock) {
            if (server != null) {
                stopOwnLocked(ctx)
                return null
            }
        }
        val remote = existingRemote(ctx) ?: return null
        requestRemoteStop(remote.first, remote.second)
        if (!waitUntilGone(remote.first, remote.second, 3000)) {
            return "已发送停止请求，但端口 ${remote.first} 上的服务仍未退出"
        }
        val ctxPrefs = prefs(ctx)
        synchronized(lock) {
            if (ctxPrefs.getString(KEY_RUN_TOKEN, "") == remote.second) {
                ctxPrefs.edit().remove(KEY_RUN_PORT).remove(KEY_RUN_TOKEN).commit()
            }
        }
        return null
    }

    /** 给控制台 `mcp` 命令用的纯文本状态（可在后台线程调用）。 */
    fun statusText(host: PluginHost): String {
        val status = probeStatus(host)
        if (status.running) {
            val sb = StringBuilder()
            sb.append("MCP 服务器运行中，端口 ").append(status.port).append('\n')
            for (endpoint in McpNetwork.endpoints(status.port)) sb.append(endpoint).append('\n')
            sb.append("工具（").append(McpApi.TOOL_NAMES.size).append("）：")
                .append(McpApi.TOOL_NAMES.joinToString(", ")).append('\n')
            sb.append("在「插件工具 → MCP 服务器」里可停止或改端口。")
            return sb.toString()
        }
        val err = status.error
        return buildString {
            append("MCP 服务器未运行")
            if (!err.isNullOrBlank()) append("（上次启动失败：").append(err).append("）")
            append("。到「插件工具 → MCP 服务器」里启动。")
        }
    }

    // ── 内部：自停、跨实例协调、看门狗 ─────────────────────────────

    private fun stopOwnFromControl(host: PluginHost, token: String) {
        val ctx = appContext(host)
        synchronized(lock) {
            if (runningToken == token) stopOwnLocked(ctx)
        }
    }

    /** 必须在持有 [lock] 时调用。 */
    private fun stopOwnLocked(ctx: Context) {
        val current = server
        val token = runningToken
        server = null
        runningPort = 0
        runningToken = ""
        watchdog?.interrupt()
        watchdog = null
        if (current != null) runCatching { current.stop() }
        if (token.isNotEmpty()) {
            val ctxPrefs = prefs(ctx)
            if (ctxPrefs.getString(KEY_RUN_TOKEN, "") == token) {
                ctxPrefs.edit().remove(KEY_RUN_PORT).remove(KEY_RUN_TOKEN).commit()
            }
        }
    }

    private fun existingRemote(ctx: Context): Pair<Int, String>? {
        val ctxPrefs = prefs(ctx)
        val port = ctxPrefs.getInt(KEY_RUN_PORT, 0)
        val token = ctxPrefs.getString(KEY_RUN_TOKEN, "").orEmpty()
        if (port <= 0 || token.isEmpty()) return null
        if (probeHealth(port, token)) return port to token
        synchronized(lock) {
            if (ctxPrefs.getString(KEY_RUN_TOKEN, "") == token) {
                ctxPrefs.edit().remove(KEY_RUN_PORT).remove(KEY_RUN_TOKEN).commit()
            }
        }
        return null
    }

    private fun startWatchdog(ctx: Context, token: String) {
        val dir = File(ctx.filesDir, "plugins/$PLUGIN_ID")
        val watchDir = dir.isDirectory
        val thread = Thread({
            try {
                while (!Thread.currentThread().isInterrupted) {
                    Thread.sleep(2000)
                    val alive = synchronized(lock) { server != null && runningToken == token }
                    if (!alive) break
                    val disabled = !hostPrefs(ctx).getBoolean(KEY_ENABLED, true)
                    val uninstalled = watchDir && !dir.isDirectory
                    if (disabled || uninstalled) {
                        synchronized(lock) {
                            if (runningToken == token) stopOwnLocked(ctx)
                        }
                        break
                    }
                }
            } catch (_: InterruptedException) {
                // 正常停止时由 stopOwnLocked 中断
            }
        }, "mcp-plugin-watchdog")
        thread.isDaemon = true
        synchronized(lock) { watchdog = thread }
        thread.start()
    }

    private fun probeHealth(
        port: Int,
        token: String,
        connectMs: Int = 300,
        readMs: Int = 500,
    ): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), connectMs)
                socket.soTimeout = readMs
                val request = "GET /health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().apply {
                    write(request.toByteArray(StandardCharsets.US_ASCII))
                    flush()
                }
                val text = readAll(socket)
                val body = text.substringAfter("\r\n\r\n", "")
                if (body.isEmpty()) return false
                val json = JSONObject(body)
                json.optString("server") == McpApi.SERVER_NAME && json.optString("instance") == token
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun requestRemoteStop(port: Int, token: String) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 300)
                socket.soTimeout = 600
                val request = "POST ${McpApi.CONTROL_STOP_PATH} HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "X-Mcp-Control-Token: $token\r\n" +
                    "Content-Length: 0\r\n" +
                    "Connection: close\r\n\r\n"
                socket.getOutputStream().apply {
                    write(request.toByteArray(StandardCharsets.US_ASCII))
                    flush()
                }
                readAll(socket)
            }
        } catch (_: Throwable) {
            // 旧实例已经退出 / 端口不可达：交给 waitUntilGone 判定
        }
    }

    private fun waitUntilGone(port: Int, token: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!probeHealth(port, token, connectMs = 150, readMs = 250)) return true
            try {
                Thread.sleep(80)
            } catch (_: InterruptedException) {
                return !probeHealth(port, token, connectMs = 150, readMs = 250)
            }
        }
        return !probeHealth(port, token, connectMs = 150, readMs = 250)
    }

    private fun readAll(socket: Socket): String {
        val input = socket.getInputStream()
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(2048)
        while (buffer.size() < 64 * 1024) {
            val n = try {
                input.read(chunk)
            } catch (_: Throwable) {
                -1
            }
            if (n < 0) break
            buffer.write(chunk, 0, n)
        }
        return String(buffer.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun describeBind(port: Int, t: Throwable): String = when (t) {
        is BindException -> "端口 $port 已被占用"
        else -> "启动失败：" + describe(t)
    }

    private fun describe(t: Throwable): String {
        val message = t.message?.takeIf { it.isNotBlank() }
        return if (message != null) t.javaClass.simpleName + "：" + message else t.javaClass.simpleName
    }
}

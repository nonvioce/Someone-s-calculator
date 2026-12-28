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
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * 单线程后台执行器 + 关闭标志。
 *
 * 停止服务时调用 [close]（shutdown + 限时 awaitTermination，超时 shutdownNow），
 * 避免宿主重载插件后旧 ClassLoader 被常驻线程钉住；关闭后 [submit] 安全返回 false
 * 而不是抛 RejectedExecutionException。用户在同一次插件加载内再次启动服务时用
 * [reopen] 重新打开。
 */
internal class McpIoRunner(private val threadName: String = "mcp-plugin-io") {

    private val stateLock = Any()
    private var executor: ExecutorService? = null
    @Volatile private var workerThread: Thread? = null
    @Volatile
    var isClosed: Boolean = false
        private set

    /** 提交任务；已关闭或执行器拒绝时返回 false（不抛异常）。 */
    fun submit(task: () -> Unit): Boolean {
        var chosen: ExecutorService? = null
        synchronized(stateLock) {
            if (isClosed) return false
            val current = executor
            if (current != null && !current.isShutdown) {
                chosen = current
            } else {
                val created = Executors.newSingleThreadExecutor { r ->
                    val t = Thread(r, threadName)
                    t.isDaemon = true
                    workerThread = t
                    t
                }
                executor = created
                chosen = created
            }
        }
        val ex = chosen ?: return false
        return try {
            ex.execute {
                try {
                    task()
                } catch (_: Throwable) {
                    // 后台任务异常不再向外抛
                }
            }
            true
        } catch (_: RejectedExecutionException) {
            false
        }
    }

    /** 重新打开（同一次插件加载内用户停止后再次点「启动」）。 */
    fun reopen() {
        synchronized(stateLock) {
            if (isClosed) {
                isClosed = false
                workerThread = null
            }
        }
    }

    /**
     * 关闭执行器。若在自身工作线程内调用（例如 stopAsync 的任务里），只 shutdown：
     * 当前任务（含回调）结束后线程自然退出，避免自锁等待。
     */
    fun close(waitMs: Long = 1500) {
        var closing: ExecutorService? = null
        var onWorker = false
        synchronized(stateLock) {
            val current = executor
            if (isClosed && current == null) return
            isClosed = true
            executor = null
            closing = current
            onWorker = Thread.currentThread() === workerThread
        }
        val ex = closing ?: return
        ex.shutdown()
        if (onWorker) return
        try {
            if (!ex.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) ex.shutdownNow()
        } catch (_: InterruptedException) {
            ex.shutdownNow()
            Thread.currentThread().interrupt()
        }
    }

    internal fun executorOrNull(): ExecutorService? = synchronized(stateLock) { executor }
}

/** 运行状态存储抽象（Android 侧为 SharedPreferences，JVM 单测用内存实现）。 */
internal interface RunStateStore {
    fun getRunPort(): Int
    fun getRunToken(): String
    fun putRun(port: Int, token: String)
    fun clearRunIfToken(token: String)
    fun isAllowLan(): Boolean
    fun setAllowLan(enabled: Boolean)
}

/**
 * 远端实例探测门控：单次探测失败只算「暂时不可达」，连续失败达到 [failureThreshold]
 * 次才判定远端已死并清理 run_port / run_token，避免服务繁忙时误删活着的服务记录。
 */
internal class RemoteProbeGate(
    private val store: RunStateStore,
    private val probe: (port: Int, token: String) -> Boolean,
    private val failureThreshold: Int = McpServerRuntime.HEALTH_FAILURE_THRESHOLD,
) {
    private var trackedToken: String = ""
    private var consecutiveFailures: Int = 0

    @Synchronized
    fun detect(): Pair<Int, String>? {
        val port = store.getRunPort()
        val token = store.getRunToken()
        if (port <= 0 || token.isEmpty()) {
            trackedToken = ""
            consecutiveFailures = 0
            return null
        }
        if (probe(port, token)) {
            trackedToken = token
            consecutiveFailures = 0
            return port to token
        }
        if (trackedToken != token) {
            trackedToken = token
            consecutiveFailures = 0
        }
        consecutiveFailures++
        if (consecutiveFailures >= failureThreshold) {
            store.clearRunIfToken(token)
            trackedToken = ""
            consecutiveFailures = 0
        }
        return null
    }

    internal fun consecutiveFailures(): Int = consecutiveFailures
}

/**
 * MCP 服务器运行时控制器（纯插件，不改宿主）。
 *
 * 宿主每次打开插件管理 / 已注册工具 / 工具宿主页都会重新加载插件（新的类加载器），
 * 旧实例里跑着的 HTTP 服务器线程不会随之消失。为了让「重载后的新实例」能看见并
 * 停掉旧实例的服务，运行状态跨实例放在 SharedPreferences（`run_port` / `run_token`），
 * 并通过回环 HTTP 探测与 `POST /__control/stop`（token 鉴权）协调：
 *  · 绑定：默认只绑回环 127.0.0.1；插件页显式打开「允许局域网访问」才绑 0.0.0.0，
 *    且两种模式都强制要求随机 token 鉴权；
 *  · 探测：GET /health 返回的 `instance`（token 的 SHA-256 指纹）与本地 token 匹配才认定
 *    「运行中」；单次失败只记「暂时不可达」，连续失败 3 次才清理记录；
 *  · 停止：向旧实例发控制请求，等端口上连续多次健康检查不可达后再返回；
 *  · 自愈：进程重启后残留的旧记录探测失败会自动清掉；
 *  · 看门狗：每 2 秒检查宿主「plugins」偏好里的 enabled.<id> 与插件目录，插件被
 *    禁用 / 卸载后自动停服（纯插件没有宿主生命周期回调，只能自己看）；
 *  · 生命周期：停止服务时关闭后台单线程执行器与看门狗，避免旧 ClassLoader 泄漏。
 *
 * 注意：纯插件拿不到宿主前台服务，App 进程被系统回收或强行停止后服务会中断。
 */
object McpServerRuntime {

    const val DEFAULT_PORT = 8734
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val PLUGIN_ID = "mcp-server"

    /** 连续探测失败多少次才认定远端实例已死并清理运行状态。 */
    internal const val HEALTH_FAILURE_THRESHOLD = 3
    private const val PROBE_CONNECT_TIMEOUT_MS = 400
    private const val PROBE_READ_TIMEOUT_MS = 1500
    private const val REMOTE_STOP_TIMEOUT_MS = 5000L
    private const val REMOTE_GONE_CONFIRMATIONS = 2

    data class Status(
        val running: Boolean,
        val port: Int,
        val error: String?,
        val token: String = "",
        val allowLan: Boolean = false,
    )

    private const val PREFS = "mcp_server_plugin"
    private const val KEY_PORT = "port"
    private const val KEY_RUN_PORT = "run_port"
    private const val KEY_RUN_TOKEN = "run_token"
    private const val KEY_ALLOW_LAN = "allow_lan"
    private const val HOST_PREFS = "plugins"
    // 宿主 PluginManager 的启用状态键：enabled.<pluginId>（插件被禁用时由看门狗自停）。
    private const val KEY_ENABLED = "enabled.mcp-server"

    private val lock = Any()
    @Volatile private var host: PluginHost? = null
    private var server: McpHttpServer? = null
    private var runningPort = 0
    private var runningToken = ""
    private var watchdog: Thread? = null
    private var shutdownHook: Thread? = null
    private var lastError: String? = null
    private var probeGate: RemoteProbeGate? = null
    private var probeGateContext: Context? = null
    private val secureRandom = SecureRandom()

    /** 后台单线程执行器；停止服务时关闭，避免旧 ClassLoader 被线程钉住。 */
    internal val io: McpIoRunner = McpIoRunner("mcp-plugin-io")

    fun attach(pluginHost: PluginHost) {
        host = pluginHost
    }

    fun attachedHost(): PluginHost? = host

    // ── 用户端口 / 局域网开关设置的读写（插件自己的 SharedPreferences） ─────────

    fun savedPort(context: Context): Int {
        val value = prefs(context).getInt(KEY_PORT, DEFAULT_PORT)
        return if (value in MIN_PORT..MAX_PORT) value else DEFAULT_PORT
    }

    fun savePort(context: Context, port: Int) {
        if (port in MIN_PORT..MAX_PORT) prefs(context).edit().putInt(KEY_PORT, port).apply()
    }

    /** 「允许局域网访问」开关，默认关闭（只绑回环）。 */
    fun allowLan(context: Context): Boolean = prefs(context).getBoolean(KEY_ALLOW_LAN, false)

    fun saveAllowLan(context: Context, allowLan: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALLOW_LAN, allowLan).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hostPrefs(context: Context) =
        context.getSharedPreferences(HOST_PREFS, Context.MODE_PRIVATE)

    private fun appContext(host: PluginHost): Context {
        val raw = host.context
        return raw.applicationContext ?: raw
    }

    /** 跨插件重载共享的运行状态存储：run_port / run_token 与插件偏好同一套协调机制。 */
    private fun runStore(context: Context): RunStateStore {
        val p = prefs(context)
        return object : RunStateStore {
            override fun getRunPort(): Int = p.getInt(KEY_RUN_PORT, 0)

            override fun getRunToken(): String = p.getString(KEY_RUN_TOKEN, "").orEmpty()

            override fun putRun(port: Int, token: String) {
                p.edit()
                    .putInt(KEY_RUN_PORT, port)
                    .putString(KEY_RUN_TOKEN, token)
                    .commit()
            }

            override fun clearRunIfToken(token: String) {
                synchronized(lock) {
                    if (p.getString(KEY_RUN_TOKEN, "") == token) {
                        p.edit().remove(KEY_RUN_PORT).remove(KEY_RUN_TOKEN).commit()
                    }
                }
            }

            override fun isAllowLan(): Boolean = p.getBoolean(KEY_ALLOW_LAN, false)

            override fun setAllowLan(enabled: Boolean) {
                p.edit().putBoolean(KEY_ALLOW_LAN, enabled).apply()
            }
        }
    }

    // ── 给 UI 用的异步入口（网络探测/停止等待禁止在主线程做） ─────

    fun refreshStatusAsync(host: PluginHost, callback: (Status) -> Unit) {
        val submitted = io.submit {
            val status = try {
                probeStatus(host)
            } catch (_: Throwable) {
                Status(false, 0, lastError)
            }
            callback(status)
        }
        if (!submitted) {
            // 运行时已关闭：安全返回「已停止」，不抛异常、不重建线程
            callback(Status(false, 0, lastError))
        }
    }

    fun startAsync(host: PluginHost, port: Int, callback: (String?) -> Unit) {
        // 用户停止后在同一次插件加载内再次启动：重新打开后台执行器
        io.reopen()
        val submitted = io.submit {
            val err = try {
                start(host, port)
            } catch (t: Throwable) {
                describe(t)
            }
            callback(err)
        }
        if (!submitted) callback("MCP 运行时已关闭")
    }

    fun stopAsync(host: PluginHost, callback: (String?) -> Unit) {
        val submitted = io.submit {
            val err = try {
                stop(host)
            } catch (t: Throwable) {
                describe(t)
            }
            callback(err)
        }
        if (!submitted) callback(null)
    }

    // ── 纯策略 / 令牌生成（便于 JVM 单测） ─────────────────────────

    /** 绑定地址策略：默认只绑回环；只有显式允许局域网时才绑 0.0.0.0。 */
    internal fun bindHostFor(allowLan: Boolean): String =
        if (allowLan) McpHttpServer.WILDCARD_HOST else McpHttpServer.LOOPBACK_HOST

    /** 用 SecureRandom 生成 24 字节随机令牌（48 位十六进制）。 */
    internal fun generateToken(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val hex = "0123456789abcdef"
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(hex[v ushr 4]).append(hex[v and 0x0F])
        }
        return sb.toString()
    }

    // ── 状态探测 / 启停 ─────────────────────────────────────────

    /** 同步探测当前状态（不要在 UI 主线程调用：会做回环 HTTP 探测）。 */
    fun probeStatus(host: PluginHost): Status {
        val ctx = appContext(host)
        val lanEnabled = allowLan(ctx)
        synchronized(lock) {
            if (server != null && runningPort > 0) {
                return Status(true, runningPort, lastError, runningToken, lanEnabled)
            }
        }
        val remote = detectRemote(ctx)
        if (remote != null) return Status(true, remote.first, lastError, remote.second, lanEnabled)
        return Status(false, 0, lastError, "", lanEnabled)
    }

    /** 启动服务器；成功返回 null，失败返回错误文案。 */
    fun start(host: PluginHost, port: Int): String? {
        // 同一实例停止后再次启动时，保证后台执行器可用
        io.reopen()
        val ctx = appContext(host)
        if (port !in MIN_PORT..MAX_PORT) return "端口需在 $MIN_PORT..$MAX_PORT 之间"
        val lanEnabled = allowLan(ctx)
        synchronized(lock) {
            if (server != null) {
                if (runningPort == port) return null
                // 端口变更：先停自己的旧服务，但后台执行器继续服务本次启动
                stopOwnLocked(ctx, closeRunner = false)
            }
        }
        // 旧插件实例（宿主重载前）可能仍在监听：先请它退出，避免端口冲突/双实例
        val remote = existingRemote(ctx)
        if (remote != null) {
            requestRemoteStop(remote.first, remote.second)
            if (!waitUntilGone(remote.first, remote.second, REMOTE_STOP_TIMEOUT_MS)) {
                val err = "端口 ${remote.first} 上的旧 MCP 服务没有响应停止请求"
                synchronized(lock) { lastError = err }
                return err
            }
        }
        // 无论是否允许局域网都生成随机 token 并强制鉴权：局域网模式绝不能无鉴权
        val token = generateToken()
        val api = McpApi(host, token) {
            val scheduled = io.submit { stopOwnFromControl(host, token) }
            if (!scheduled) {
                Thread({ stopOwnFromControl(host, token) }, "mcp-plugin-control-stop").apply {
                    isDaemon = true
                }.start()
            }
        }
        val bindHost = bindHostFor(lanEnabled)
        val newServer = McpHttpServer(port, api, bindHost)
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
        runStore(ctx).putRun(port, token)
        installShutdownHook()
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
        val store = runStore(ctx)
        val port = store.getRunPort()
        val token = store.getRunToken()
        if (port <= 0 || token.isEmpty()) return null
        requestRemoteStop(port, token)
        if (!waitUntilGone(port, token, REMOTE_STOP_TIMEOUT_MS)) {
            return "已发送停止请求，但端口 $port 上的服务仍未退出"
        }
        store.clearRunIfToken(token)
        return null
    }

    /** 给控制台 `mcp` 命令用的纯文本状态（可在后台线程调用）。 */
    fun statusText(host: PluginHost): String {
        val status = probeStatus(host)
        if (status.running) {
            val sb = StringBuilder()
            sb.append("MCP 服务器运行中，端口 ").append(status.port).append('\n')
            for (endpoint in McpNetwork.endpoints(status.port, status.allowLan)) sb.append(endpoint).append('\n')
            if (status.token.isNotEmpty()) {
                sb.append("访问令牌（Authorization: Bearer）：").append(status.token).append('\n')
            }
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
    private fun stopOwnLocked(ctx: Context?, closeRunner: Boolean = true) {
        val current = server
        val token = runningToken
        server = null
        runningPort = 0
        runningToken = ""
        val wd = watchdog
        watchdog = null
        if (wd != null && wd !== Thread.currentThread()) wd.interrupt()
        val hook = shutdownHook
        shutdownHook = null
        if (hook != null && hook !== Thread.currentThread()) {
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
        }
        if (current != null) runCatching { current.stop() }
        if (token.isNotEmpty() && ctx != null) {
            runStore(ctx).clearRunIfToken(token)
        }
        if (closeRunner) io.close()
    }

    /** 仅供 JVM 单测：走一遍本实例停止服务时的资源收尾（不依赖 Android Context）。 */
    internal fun stopOwnForTest() {
        synchronized(lock) { stopOwnLocked(null, closeRunner = true) }
    }

    private fun detectRemote(ctx: Context): Pair<Int, String>? = gateFor(ctx).detect()

    private fun gateFor(ctx: Context): RemoteProbeGate {
        synchronized(lock) {
            val existing = probeGate
            if (existing != null && probeGateContext === ctx) return existing
        }
        val created = RemoteProbeGate(runStore(ctx), { port, token -> probeHealth(port, token) })
        synchronized(lock) {
            probeGate = created
            probeGateContext = ctx
        }
        return created
    }

    private fun existingRemote(ctx: Context): Pair<Int, String>? = detectRemote(ctx)

    /** 进程退出前也关闭服务与执行器；停止服务时移除钩子，避免反过来钉住旧 ClassLoader。 */
    private fun installShutdownHook() {
        val hook = Thread({
            synchronized(lock) {
                if (server != null) stopOwnLocked(null, closeRunner = true) else io.close()
            }
        }, "mcp-plugin-shutdown")
        try {
            val previous = shutdownHook
            if (previous != null) runCatching { Runtime.getRuntime().removeShutdownHook(previous) }
            Runtime.getRuntime().addShutdownHook(hook)
            shutdownHook = hook
        } catch (_: Throwable) {
            // JVM 正在关闭或安全策略拒绝：忽略，守护线程随进程退出
        }
    }

    private fun startWatchdog(ctx: Context, token: String) {
        val dir = File(ctx.filesDir, "plugins/$PLUGIN_ID")
        val watchDir = dir.isDirectory
        val thread = Thread({
            try {
                while (!Thread.currentThread().isInterrupted) {
                    Thread.sleep(2000)
                    val alive = synchronized(lock) { server != null && runningToken == token && !io.isClosed }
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
        synchronized(lock) {
            watchdog?.interrupt()
            watchdog = thread
        }
        thread.start()
    }

    /** 回环健康探测：读超时放宽到 1500ms，按 token 的实例指纹校验（/health 不返回明文 token）。 */
    private fun probeHealth(
        port: Int,
        token: String,
        connectMs: Int = PROBE_CONNECT_TIMEOUT_MS,
        readMs: Int = PROBE_READ_TIMEOUT_MS,
    ): Boolean {
        if (token.isEmpty()) return false
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), connectMs)
                socket.soTimeout = readMs
                val request = "GET /health HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Connection: close\r\n\r\n"
                socket.getOutputStream().apply {
                    write(request.toByteArray(StandardCharsets.US_ASCII))
                    flush()
                }
                val text = readAll(socket)
                val headersEnd = text.indexOf("\r\n\r\n")
                if (headersEnd < 0) return false
                if (!text.substring(0, headersEnd).startsWith("HTTP/1.1 200")) return false
                val body = text.substring(headersEnd + 4)
                if (body.isEmpty()) return false
                val json = JSONObject(body)
                val wanted = McpApi.SERVER_NAME + ":" + McpApi.instanceFingerprint(token)
                val actual = json.optString("server") + ":" + json.optString("instance")
                MessageDigest.isEqual(
                    wanted.toByteArray(StandardCharsets.UTF_8),
                    actual.toByteArray(StandardCharsets.UTF_8),
                )
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun requestRemoteStop(port: Int, token: String) {
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 400)
                socket.soTimeout = 1000
                val request = "POST ${McpApi.CONTROL_STOP_PATH} HTTP/1.1\r\n" +
                    "Host: 127.0.0.1\r\n" +
                    "Authorization: Bearer $token\r\n" +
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

    /**
     * 等旧实例退出：读超时放宽到 1500ms，连续 [REMOTE_GONE_CONFIRMATIONS] 次探测
     * 失败才判定「已退出」（单次失败可能是服务繁忙导致的暂时不可达）。
     */
    private fun waitUntilGone(port: Int, token: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        var deadStreak = 0
        while (true) {
            val alive = probeHealth(port, token, connectMs = 500, readMs = PROBE_READ_TIMEOUT_MS)
            if (!alive) {
                deadStreak++
                if (deadStreak >= REMOTE_GONE_CONFIRMATIONS) return true
            } else {
                deadStreak = 0
            }
            if (System.currentTimeMillis() >= deadline) return false
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return deadStreak >= REMOTE_GONE_CONFIRMATIONS
            }
        }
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

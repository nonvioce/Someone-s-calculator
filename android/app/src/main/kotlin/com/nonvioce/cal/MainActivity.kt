package com.nonvioce.cal

import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                // taskId 由 Dart 侧生成并传入，这样"取消"和"结果"用同一个 id，
                // 绕开 MethodChannel「一次调用只能有一个返回值」的限制。
                val taskId = call.argument<Number>("taskId")?.toLong() ?: 0L

                when (call.method) {
                    "evaluate" -> SymjaBridge.evaluate(
                        taskId = taskId,
                        expr = call.argument<String>("expr").orEmpty(),
                        timeoutMs = call.argument<Number>("timeoutMs")?.toLong() ?: 15_000L,
                        wantTeX = call.argument<Boolean>("wantTeX") ?: true,
                        preview = call.argument<Boolean>("preview") ?: false,
                    ) { result.success(it) }

                    "sample" -> SymjaBridge.sample(
                        taskId = taskId,
                        expr = call.argument<String>("expr").orEmpty(),
                        variable = call.argument<String>("variable") ?: "x",
                        from = call.argument<Number>("from")?.toDouble() ?: 0.0,
                        to = call.argument<Number>("to")?.toDouble() ?: 1.0,
                        count = call.argument<Number>("count")?.toInt() ?: 200,
                        timeoutMs = call.argument<Number>("timeoutMs")?.toLong() ?: 20_000L,
                    ) { result.success(it) }

                    "variables" -> SymjaBridge.variables(taskId) { result.success(it) }

                    "clearVariable" -> SymjaBridge.clearVariable(
                        taskId, call.argument<String>("name").orEmpty()
                    ) { result.success(it) }

                    "clearAll" -> SymjaBridge.clearAll(taskId) { result.success(it) }

                    "exportSession" ->
                        SymjaBridge.exportSession(taskId) { result.success(it) }

                    "importSession" -> SymjaBridge.importSession(
                        taskId,
                        call.argument<List<String>>("defs").orEmpty(),
                    ) { result.success(it) }

                    "cancel" -> {
                        SymjaBridge.cancel(taskId)
                        result.success(null)
                    }

                    else -> result.notImplemented()
                }
            }

        // ------------------------------------------------------------------ MCP 服务器
        // 真正的服务器在 McpService（前台服务，保证退到后台也能被调用）。
        // 通道只负责开关和状态查询。
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, MCP_CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "status" -> result.success(mcpStatus())

                    "start" -> {
                        // 端口来自设置页；没传就用服务里的默认值
                        val port = call.argument<Int>("port")
                        try {
                            // 用 ContextCompat 而不是直接调 startForegroundService：
                            // minSdk 是 24，而这个 API 要 26 才有。
                            ContextCompat.startForegroundService(
                                this,
                                Intent(this, McpService::class.java)
                                    .setAction(McpService.ACTION_START)
                                    .apply { if (port != null) putExtra(McpService.EXTRA_PORT, port) },
                            )
                            result.success(
                                mcpStatus().toMutableMap().apply { put("running", true) }
                            )
                        } catch (e: Exception) {
                            // App 在后台时起前台服务，Android 12+ 会抛
                            // ForegroundServiceStartNotAllowedException（IllegalStateException
                            // 的子类，API 31 才有，所以这里按 Exception 兜而不是直接点名那个类）；
                            // 缺权限则是 SecurityException。异常一旦穿透方法通道，
                            // Dart 侧的 invokeMethod 只会拿到一个笼统的 PlatformException，
                            // 面板上看不出是"系统不让起"还是"端口被占"。这里回一个明确的错误。
                            result.error(
                                "mcp_start_failed",
                                "启动 MCP 服务失败：${e.javaClass.simpleName}: ${e.message}",
                                null,
                            )
                        }
                    }

                    "stop" -> {
                        try {
                            startService(
                                Intent(this, McpService::class.java)
                                    .setAction(McpService.ACTION_STOP),
                            )
                            result.success(null)
                        } catch (e: Exception) {
                            // 同上：后台起普通服务同样可能抛 IllegalStateException。
                            result.error(
                                "mcp_stop_failed",
                                "停止 MCP 服务失败：${e.javaClass.simpleName}: ${e.message}",
                                null,
                            )
                        }
                    }

                    else -> result.notImplemented()
                }
            }

        // ------------------------------------------------------------------ 更新检查
        // 只提供两个被动能力：告诉 Dart 当前版本号、把下载链接交给系统浏览器。
        // **不在这里发起任何网络请求** —— 检查动作完全由用户在设置里手动触发。
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, UPDATE_CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "appVersion" -> result.success(currentVersionName())

                    "openUrl" -> {
                        val url = call.argument<String>("url")
                        if (url.isNullOrBlank()) {
                            result.success(false)
                        } else {
                            result.success(openInBrowser(url))
                        }
                    }

                    else -> result.notImplemented()
                }
            }
    }

    @Suppress("DEPRECATION")
    private fun currentVersionName(): String? =
        packageManager.getPackageInfo(packageName, 0).versionName

    private fun openInBrowser(url: String): Boolean = try {
        startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (_: Exception) {
        false
    }

    private fun mcpStatus(): Map<String, Any?> = mapOf(
        "running" to McpService.isRunning(),
        "port" to McpService.getPort(),
        // 与 McpServer.handleToolsList() 注册的工具保持一致（只读 + 求值）。
        // 写死是无奈之举：那张表在 Java 侧是内联构造的，没有导出成常量。
        "tools" to MCP_TOOLS,
    )

    companion object {
        const val CHANNEL = "com.nonvioce.cal/symja"
        const val MCP_CHANNEL = "com.nonvioce.cal/mcp"
        const val UPDATE_CHANNEL = "com.nonvioce.cal/update"

        private val MCP_TOOLS = listOf(
            "evaluate", "differentiate", "integrate", "solve", "simplify",
            "numeric", "to_latex", "session_variables",
            "plot", "parametric_plot", "list_plot",
        )
    }
}

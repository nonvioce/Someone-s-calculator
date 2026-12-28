package com.nonvioce.cal.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 87：MCP 服务器插件（纯插件实现，不改宿主 / 不升插件 API）。
 *
 * 覆盖：模块 / manifest / 打包版本契约、只依赖插件 API 3 已有能力、
 * MCP 协议与 HTTP 层关键实现点、运行时跨实例协调与看门狗契约、
 * CI / 发布工作流 / 文档接入。
 */
class Batch87McpPluginTest {

    private fun repoFile(relative: String): String {
        val candidates = listOf(
            File(relative),
            File("../$relative"),
            File("../../$relative"),
            File("../../../$relative"),
        )
        return candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到仓库文件 $relative（cwd=${File(".").absolutePath}）")
    }

    private fun pluginFile(relative: String): String =
        repoFile("native/plugin-mcp-server/src/main/java/com/nonvioce/cal/mcpplugin/$relative")

    // ---------------------------------------------------------------- 模块与清单

    @Test
    fun mcpPluginModuleManifestAndPackagingContracts() {
        val manifestText = repoFile("native/plugin-mcp-server/src/main/assets/manifest.json")
        val manifest = PluginManifest.parse(manifestText)
        assertEquals("mcp-server", manifest.id)
        assertEquals("MCP 服务器", manifest.name)
        assertEquals("1.0.1", manifest.version)
        assertEquals("插件是纯插件：仍按 API 3 编译", 3, manifest.apiVersion)
        assertEquals("2.1.0", manifest.minAppVersion)
        assertEquals("com.nonvioce.cal.mcpplugin.McpServerPlugin", manifest.entry)
        assertTrue(manifest.description.isNotBlank())
        assertTrue(manifest.toString().isNotBlank())
        assertTrue(
            "插件打包版本号与 manifest 同步",
            repoFile("native/plugin-mcp-server/build.gradle.kts").contains("val pluginVersion = \"1.0.1\""),
        )
        val gradle = repoFile("native/plugin-mcp-server/build.gradle.kts")
        assertTrue("产物 mcp-server-<version>.zip", gradle.contains("mcp-server-\$pluginVersion.zip"))
        assertTrue("只编译期依赖 plugin-api", gradle.contains("compileOnly(project(\":plugin-api\"))"))
        assertTrue("JVM 单测使用真实 org.json", gradle.contains("testImplementation(\"org.json:json:20240303\")"))
        assertTrue(
            "Gradle settings 纳入 MCP 插件模块",
            repoFile("native/settings.gradle.kts").contains("\":plugin-mcp-server\""),
        )
        assertTrue(
            "发布工作流存在",
            repoFile(".github/workflows/mcp-server-release.yml").contains("plugin-mcp-server-v*"),
        )
    }

    @Test
    fun hostStaysUntouchedAndPluginApiStaysAtThree() {
        val api = repoFile("native/plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt")
        assertTrue("宿主 API 版本不变", api.contains("const val PLUGIN_API_VERSION = 3"))
        assertFalse(api.contains("startForegroundTask"))
        assertFalse(api.contains("sessionVariables"))
        assertFalse(api.contains("fun toTex("))

        val manifest = repoFile("native/app/src/main/AndroidManifest.xml")
        assertFalse("宿主不新增前台服务", manifest.contains("PluginForegroundService"))
        assertFalse("宿主不恢复内置 MCP 服务", manifest.contains("McpService"))
        assertFalse("宿主不新增前台服务权限", manifest.contains("FOREGROUND_SERVICE"))

        // 纯插件只用 API 2/3 已存在的能力：注册工具页 / 控制台命令 / 求值 / 主题灰阶判断
        val sources = listOf(
            "McpServerPlugin.kt",
            "McpServerRuntime.kt",
            "McpApi.kt",
            "McpHttp.kt",
            "McpNetwork.kt",
            "McpServerPageView.kt",
        ).joinToString("\n") { pluginFile(it) }
        assertTrue(sources.contains("host.registerToolPage("))
        assertTrue(sources.contains("host.registerConsoleCommand("))
        assertTrue(sources.contains("host.evaluate("))
        assertTrue(sources.contains("isEInk()"))
        for (banned in listOf(
            "sessionVariables",
            "toTex(",
            "startForegroundTask",
            "updateForegroundTask",
            "PluginLifecycle",
            "onDestroy()",
            "com.nonvioce.cal.plugin.PluginManager",
            "com.nonvioce.cal.SymjaEngine",
            "com.nonvioce.cal.AppSettings",
        )) {
            assertFalse("纯插件不得依赖宿主内部/API 4 能力：$banned", sources.contains(banned))
        }
    }

    @Test
    fun entryRegistersToolPageConsoleCommandAndNoThemes() {
        val plugin = pluginFile("McpServerPlugin.kt")
        assertTrue(plugin.contains("class McpServerPlugin : PluginEntry"))
        assertTrue(plugin.contains("const val TOOL_PAGE_ID = \"mcp-server\""))
        assertTrue(plugin.contains("host.registerToolPage("))
        assertTrue(plugin.contains("\"MCP 服务器\""))
        assertTrue(plugin.contains("host.registerConsoleCommand(\"mcp\""))
        assertTrue(plugin.contains("McpServerRuntime.attach(host)"))
        assertFalse("MCP 插件不注册主题", plugin.contains("registerTheme"))
        assertFalse("不重复依赖前台服务", plugin.contains("Service"))
    }

    // ---------------------------------------------------------------- 协议与 HTTP

    @Test
    fun mcpProtocolLayerContracts() {
        val api = pluginFile("McpApi.kt")
        assertTrue(api.contains("const val SERVER_NAME = \"cal-mcp\""))
        assertTrue(api.contains("const val SERVER_VERSION = \"1.0.1\""))
        assertTrue(api.contains("const val DEFAULT_PROTOCOL_VERSION = \"2025-03-26\""))
        assertTrue(api.contains("\"2024-11-05\", \"2025-03-26\", \"2025-06-18\""))
        for (method in listOf("initialize", "ping", "tools/list", "tools/call", "resources/list", "resources/read")) {
            assertTrue("缺少 MCP 方法 $method", api.contains("\"$method\""))
        }
        for (tool in listOf("evaluate", "differentiate", "integrate", "solve", "simplify", "numeric")) {
            assertTrue("缺少工具 $tool", api.contains("\"$tool\""))
        }
        for (banned in listOf("session_variables", "to_latex", "variables://current", "plot")) {
            assertFalse("纯插件不提供 $banned 工具/资源", api.contains("\"$banned\""))
        }
        assertTrue("求导走 Giac diff", api.contains("\"diff(\$expr, \$variable)\""))
        assertTrue("积分走 Giac integrate（含定积分四参）", api.contains("integrate(\$expr, \$variable, \$lower, \$upper)"))
        assertTrue("解方程走 Giac solve", api.contains("\"solve(\$equation, \$variable)\""))
        assertTrue("化简走 Giac simplify", api.contains("\"simplify(\$expr)\""))
        assertTrue("数值近似走 Giac evalf 并限制精度", api.contains("\"evalf(\$expr, \$precision)\""))
        assertTrue("精度钳制 1..100", api.contains("coerceIn(1, 100)"))
        assertTrue("evaluate 记录历史", api.contains("history://recent") && api.contains("HISTORY_LIMIT"))
        assertTrue("工具执行错误转 isError", api.contains("isError"))
        assertTrue("通知返回 202", api.contains("HttpResponse.empty(202"))
        assertTrue("批量请求支持", api.contains("handleBatch"))
        assertTrue("控制停止端点", api.contains("CONTROL_STOP_PATH = \"/__control/stop\""))
        assertTrue("控制 token 校验", api.contains("x-mcp-control-token"))
        assertTrue("健康检查带实例 token", api.contains("\"instance\"") && api.contains("healthJson"))
        assertFalse("批次 89：不再放行跨域", api.contains("Access-Control-Allow-Origin"))
        assertTrue("请求必须带令牌", api.contains("Authorization") && api.contains("MessageDigest.isEqual"))
        assertTrue("健康检查只回令牌指纹", api.contains("instanceFingerprint"))
        assertTrue("会话头", api.contains("Mcp-Session-Id"))
    }

    @Test
    fun httpTransportLayerContracts() {
        val http = pluginFile("McpHttp.kt")
        assertTrue("只支持 Content-Length 请求体上限 1 MiB", http.contains("MAX_BODY_BYTES = 1024 * 1024"))
        assertTrue("拒绝 chunked", http.contains("chunked transfer encoding is not supported"))
        assertTrue("请求行/头解析", http.contains("fun readRequest(input: InputStream): HttpRequest?"))
        assertTrue("短连接响应", http.contains("Connection: close"))
        assertTrue("默认只绑回环", http.contains("InetSocketAddress(bindHost, port)"))
        assertTrue("回环地址常量", http.contains("LOOPBACK_HOST"))
        assertTrue("端口复用", http.contains("reuseAddress = true"))
        assertTrue("守护线程池", http.contains("isDaemon = true"))
        assertTrue("固定 4 线程", http.contains("Executors.newFixedThreadPool(4"))
        assertTrue("先回包再回调", http.contains("afterSend"))
        // 协议 / HTTP / 地址枚举层保持纯 JVM，插件模块的 JVM 单测可直接跑；
        // 运行时层只允许 android.content.Context（SharedPreferences / filesDir）。
        val pureSources = pluginFile("McpApi.kt") + pluginFile("McpHttp.kt") + pluginFile("McpNetwork.kt")
        for (banned in listOf("import android.", "import androidx.", "import com.google.")) {
            assertFalse("协议/HTTP 层保持纯 JVM（便于 JVM 单测）：$banned", pureSources.contains(banned))
        }
        assertFalse("McpNetwork 不依赖 Android", pluginFile("McpNetwork.kt").contains("import android."))
        val runtime = pluginFile("McpServerRuntime.kt")
        for (banned in listOf("import androidx.", "import com.google.", "import com.nonvioce.cal.SymjaEngine")) {
            assertFalse("运行时层只依赖插件 API 与 Android Context：$banned", runtime.contains(banned))
        }
    }

    @Test
    fun runtimeCoordinatorAndWatchdogContracts() {
        val runtime = pluginFile("McpServerRuntime.kt")
        assertTrue(runtime.contains("const val DEFAULT_PORT = 8734"))
        assertTrue(runtime.contains("const val MIN_PORT = 1024") && runtime.contains("const val MAX_PORT = 65535"))
        assertTrue("运行状态写进插件私有偏好，跨插件重载可见", runtime.contains("KEY_RUN_PORT") && runtime.contains("KEY_RUN_TOKEN"))
        assertTrue("改用 commit 让跨实例立即可见", runtime.contains(".commit()"))
        assertTrue("健康探测按实例 token 校验", runtime.contains("probeHealth(") && runtime.contains("\"instance\""))
        assertTrue("控制端点停止旧实例", runtime.contains("X-Mcp-Control-Token") && runtime.contains("McpApi.CONTROL_STOP_PATH"))
        assertTrue("等待旧实例退出", runtime.contains("waitUntilGone(") && runtime.contains("REMOTE_STOP_TIMEOUT_MS"))
        assertTrue("探测连续失败才清理运行状态", runtime.contains("RemoteProbeGate"))
        assertTrue("停止时关闭执行器", runtime.contains("McpIoRunner"))
        assertTrue("局域网开关决定绑定地址", runtime.contains("bindHostFor"))
        assertTrue("回环探测/控制不走主线程", runtime.contains("refreshStatusAsync") && runtime.contains("startAsync") && runtime.contains("stopAsync"))
        assertTrue("使用后台单线程 IO", runtime.contains("newSingleThreadExecutor") && runtime.contains("mcp-plugin-io"))
        assertTrue("端口占用错误文案", runtime.contains("端口 \$port 已被占用"))
        assertTrue(
            "看门狗读取宿主 plugins 偏好的 enabled.mcp-server 与插件目录",
            runtime.contains("HOST_PREFS = \"plugins\"") &&
                runtime.contains("KEY_ENABLED = \"enabled.mcp-server\"") &&
                runtime.contains("File(ctx.filesDir, \"plugins/\$PLUGIN_ID\")") &&
                runtime.contains("mcp-plugin-watchdog"),
        )
        assertFalse("纯插件不请求宿主前台服务", runtime.contains("startForeground"))
        assertTrue("控制台状态文本由运行时提供", runtime.contains("fun statusText(host: PluginHost): String"))
    }

    @Test
    fun toolPageUiContracts() {
        val page = pluginFile("McpServerPageView.kt")
        assertTrue(page.contains("class McpServerPageView(private val hostContext: Context) : ScrollView(hostContext)"))
        assertTrue(page.contains("McpServerRuntime.refreshStatusAsync("))
        assertTrue(page.contains("McpServerRuntime.startAsync("))
        assertTrue(page.contains("McpServerRuntime.stopAsync("))
        assertTrue("数字键盘端口输入", page.contains("InputType.TYPE_CLASS_NUMBER") && page.contains("InputFilter.LengthFilter(5)"))
        assertTrue(page.contains("McpServerRuntime.savedPort(appContext)") && page.contains("McpServerRuntime.savePort(appContext, port)"))
        assertTrue("展示本机连接地址", page.contains("McpNetwork.endpoints("))
        assertTrue("复制地址", page.contains("ClipData.newPlainText("))
        assertTrue("E-Ink 用灰阶配色", page.contains("isEInk() == true") && page.contains("Color.BLACK"))
        assertTrue("内置主题取 MD3 语义色", page.contains("R.attr.colorOnSurface") && page.contains("R.attr.colorPrimary"))
        assertTrue("无前台服务限制说明", page.contains("没有前台服务") && page.contains("进程"))
        assertTrue("局域网开关默认关闭", page.contains("允许局域网访问"))
        assertTrue("令牌安全提示", page.contains("可信网络") && page.contains("访问令牌"))
        assertTrue("展示 6 个工具", page.contains("evaluate / differentiate / integrate / solve / simplify / numeric"))
        assertTrue("启动失败用 Toast", page.contains("Toast.makeText"))
    }

    // ---------------------------------------------------------------- CI / 文档

    @Test
    fun ciAndDocsWireMcpPlugin() {
        val ci = repoFile(".github/workflows/native-ci.yml")
        assertTrue(ci.contains(":plugin-mcp-server:testDebugUnitTest"))
        assertTrue(ci.contains(":plugin-mcp-server:packagePluginZip"))
        assertTrue(ci.contains("native/plugin-mcp-server/build/dist/mcp-server-1.0.1.zip"))
        assertTrue(ci.contains("native-plugin-mcp-server-"))
        assertTrue(ci.contains("native/plugin-mcp-server/build/reports/tests/testDebugUnitTest/**"))
        assertTrue("androidTest 也要装入 mcp-server-1.0.1.zip", ci.contains("native/app/src/androidTest/assets/mcp-server-1.0.1.zip"))
        val release = repoFile(".github/workflows/mcp-server-release.yml")
        assertTrue(release.contains("plugin-mcp-server-v*"))
        assertTrue(release.contains(":plugin-mcp-server:testDebugUnitTest") && release.contains(":plugin-mcp-server:packagePluginZip"))
        assertTrue(release.contains("mcp-server-\$tag_version.zip"))
        assertTrue(release.contains("plugins/index.json") && release.contains("contents: write"))
        // 仓库根 README（测试工作目录是 native/app，`../README.md` 是 native/README.md）
        val readme = repoFile("../../README.md")
        assertTrue(readme.contains("plugin-mcp-server"))
        assertTrue(readme.contains("MCP 服务器"))
        val doc = repoFile("native/docs/PLUGIN-API.md")
        assertTrue(doc.contains("plugin-mcp-server"))
    }
}

package com.nonvioce.cal.plugin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * 批次 77：真 ART 上加载官方插件 zip 的端到端测试。
 *
 *  · androidTest assets 里的 `math-tools-1.1.3.zip` 由 CI 用
 *    `:plugin-math-tools:packagePluginZip` 现场生成并拷入；
 *  · 走真实 `PluginInstaller.install`（文件只读化）→ `PluginLoader.load`
 *    （API 26+ InMemoryDexClassLoader）→ `MathToolsPlugin.onCreate` 注册 17 个工具页；
 *  · 求值用测试注入的 lambda（不触发 Giac JNI，x86_64 模拟器无需 arm64 .so）。
 */
@RunWith(AndroidJUnit4::class)
class PluginLoaderInstrumentedTest {

    private class MemoryStateStore : PluginStateStore {
        private val enabled = mutableMapOf<String, Boolean>()
        private val errors = mutableMapOf<String, String>()
        override fun isEnabled(id: String): Boolean = enabled[id] ?: true
        override fun setEnabled(id: String, enabled: Boolean) {
            this.enabled[id] = enabled
        }
        override fun getError(id: String): String? = errors[id]
        override fun setError(id: String, error: String?) {
            if (error == null) errors.remove(id) else errors[id] = error
        }
        override fun remove(id: String) {
            enabled.remove(id)
            errors.remove(id)
        }
    }

    private fun copyPluginZip(targetContext: Context, workDir: File): File =
        copyAssetZip(workDir, "math-tools-1.1.3.zip")

    private fun copyAssetZip(workDir: File, assetName: String): File {
        val testContext = InstrumentationRegistry.getInstrumentation().context
        val zip = File(workDir, assetName)
        val stream = testContext.assets.open(assetName)
        stream.use { input -> zip.outputStream().use { output -> input.copyTo(output) } }
        assertTrue("androidTest assets 的插件 zip 不应为空：$assetName", zip.length() > 1000)
        return zip
    }

    @Test
    fun installsAndLoadsRealMathToolsPluginOnArt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workDir = File(context.cacheDir, "plugin-e2e-${System.nanoTime()}").apply { mkdirs() }
        try {
            val zip = copyPluginZip(context, workDir)
            val pluginsDir = File(workDir, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())

            val installed = manager.install(zip)
            assertEquals("math-tools", installed.manifest.id)
            assertEquals("1.1.3", installed.manifest.version)
            assertEquals("apiVersion 2（批次 79 公式渲染 API）", 2, installed.manifest.apiVersion)
            assertEquals("com.nonvioce.cal.mathplugin.MathToolsPlugin", installed.manifest.entry)
            val dexFile = File(installed.dir, "classes.dex")
            assertTrue("安装后应存在 classes.dex", dexFile.isFile && dexFile.length() > 0)
            assertFalse("安装后 classes.dex 必须只读（Android 14+）", dexFile.canWrite())

            val dexCache = File(workDir, "dex-cache")
            val evaluator: (String) -> String = { expr -> "host-eval:$expr" }
            manager.loadEnabledPlugins(context, dexCache, evaluator)
            val item = manager.listInstalled().single()
            assertNull("加载错误应为空，实际：${item.error}", item.error)
            assertTrue("插件应已加载", manager.isLoaded("math-tools"))
            assertTrue("启用状态", item.enabled)

            val pages = manager.toolPages()
            assertEquals("应注册 17 个工具页", 17, pages.size)
            assertEquals("工具页 id 唯一", 17, pages.map { it.id }.toSet().size)
            assertEquals("工具页名称唯一", 17, pages.map { it.name }.toSet().size)
            assertEquals("tool-01-cuowei", pages.first().id)
            assertEquals("错位相减法", pages.first().name)
            assertEquals("tool-17-parametric-plot", pages.last().id)
            assertEquals("参数方程绘图", pages.last().name)
            assertTrue(pages.all { it.pluginId == "math-tools" && it.description.isNotBlank() })
            assertTrue("插件未注册控制台命令", manager.consoleCommands().isEmpty())
            assertTrue(manager.findToolPage("math-tools", "tool-01-cuowei") != null)
            assertNull(manager.findToolPage("math-tools", "missing"))
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun installsAndLoadsRealEinkThemePluginOnArt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workDir = File(context.cacheDir, "theme-e2e-${System.nanoTime()}").apply { mkdirs() }
        try {
            val zip = copyAssetZip(workDir, "eink-theme-1.0.0.zip")
            val pluginsDir = File(workDir, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())

            val installed = manager.install(zip)
            assertEquals("eink-theme", installed.manifest.id)
            assertEquals("1.0.0", installed.manifest.version)
            assertEquals("apiVersion 3（批次 86 主题注册 API）", 3, installed.manifest.apiVersion)
            assertEquals("com.nonvioce.cal.einkplugin.EInkThemePlugin", installed.manifest.entry)

            manager.loadEnabledPlugins(context, File(workDir, "dex-cache")) { expr -> "host-eval:$expr" }
            val item = manager.listInstalled().single()
            assertNull("加载错误应为空，实际：${item.error}", item.error)
            assertTrue("插件应已加载", manager.isLoaded("eink-theme"))

            val themes = manager.themes()
            assertEquals("应注册 1 个主题", 1, themes.size)
            val registered = themes.single()
            assertEquals("eink-theme", registered.pluginId)
            assertEquals("plugin:eink-theme:eink", registered.storageValue)
            assertEquals("eink", registered.theme.id)
            assertEquals("E-Ink", registered.theme.name)
            val palette = registered.theme.palette
            assertTrue("E-Ink 为灰阶主题（host.isEInk() 兼容）", palette.monochrome)
            assertTrue("E-Ink 为浅底主题", palette.lightSystemBars)
            assertEquals(1, palette.outlineWidthDp)
            assertEquals(0xFFFFFFFF.toInt(), palette.background)
            assertEquals(0xFFFFFFFF.toInt(), palette.surface)
            assertEquals(0xFF000000.toInt(), palette.onSurface)
            assertEquals(0xFF000000.toInt(), palette.primary)
            assertNotNull("按 pluginId + themeId 可查到", manager.findTheme("eink-theme", "eink"))
            assertNotNull("按主题 id 可查到（旧版 eink 迁移路径）", manager.findThemeById("eink"))
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun installsAndLoadsRealMcpServerPluginOnArt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workDir = File(context.cacheDir, "mcp-e2e-${System.nanoTime()}").apply { mkdirs() }
        try {
            val zip = copyAssetZip(workDir, "mcp-server-1.0.0.zip")
            val pluginsDir = File(workDir, "plugins")
            val manager = PluginManager(pluginsDir, MemoryStateStore())

            val installed = manager.install(zip)
            assertEquals("mcp-server", installed.manifest.id)
            assertEquals("MCP 服务器", installed.manifest.name)
            assertEquals("1.0.0", installed.manifest.version)
            assertEquals("apiVersion 3（插件 API 3）", 3, installed.manifest.apiVersion)
            assertEquals("2.1.0", installed.manifest.minAppVersion)
            assertEquals("com.nonvioce.cal.mcpplugin.McpServerPlugin", installed.manifest.entry)

            manager.loadEnabledPlugins(context, File(workDir, "dex-cache")) { expr -> "host-eval:$expr" }
            val item = manager.listInstalled().single()
            assertNull("加载错误应为空，实际：${item.error}", item.error)
            assertTrue("插件应已加载", manager.isLoaded("mcp-server"))

            val pages = manager.toolPages()
            assertEquals("应注册 1 个工具页", 1, pages.size)
            val page = pages.single()
            assertEquals("mcp-server", page.pluginId)
            assertEquals("mcp-server", page.id)
            assertEquals("MCP 服务器", page.name)
            assertTrue(page.description.isNotBlank())
            assertNotNull(manager.findToolPage("mcp-server", "mcp-server"))
            assertNull(manager.findToolPage("mcp-server", "missing"))

            val commands = manager.consoleCommands()
            assertEquals("应注册 1 个控制台命令", 1, commands.size)
            assertEquals("mcp", commands.single().name)
            assertEquals("mcp-server", commands.single().pluginId)
            assertNotNull(manager.findConsoleCommand("mcp"))
            assertTrue("MCP 服务器插件不注册主题", manager.themes().isEmpty())
        } finally {
            workDir.deleteRecursively()
        }
    }

    @Test
    fun directLoaderReturnsOkWithHostBridgeAndRejectsBadApiVersion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val workDir = File(context.cacheDir, "plugin-e2e-direct-${System.nanoTime()}").apply { mkdirs() }
        try {
            val zip = copyPluginZip(context, workDir)
            val pluginsDir = File(workDir, "plugins")
            val manifest = PluginInstaller.install(zip, pluginsDir)
            val pluginDir = File(pluginsDir, manifest.id)
            val dexCache = File(workDir, "dex-cache-direct")

            val result = PluginLoader.load(pluginDir, manifest, context, dexCache) { expr -> "host-eval:$expr" }
            assertTrue("应加载成功，实际：$result", result is PluginLoadResult.Ok)
            result as PluginLoadResult.Ok
            assertEquals(17, result.host.toolPages().size)
            assertTrue("插件未注册控制台命令", result.host.consoleCommands().isEmpty())
            assertEquals("host-eval:1+1", result.host.evaluate("1+1"))
            assertEquals("host-eval:x^2", result.host.evaluate("x^2"))

            // 批次 79/86：apiVersion=1 的旧插件 manifest 仍被宿主 API 3 接受（向后兼容）。
            val oldApi = PluginLoader.load(
                pluginDir,
                manifest.copy(apiVersion = 1),
                context,
                dexCache,
            ) { expr -> "host-eval:$expr" }
            assertTrue("apiVersion=1 旧插件仍应加载成功，实际：$oldApi", oldApi is PluginLoadResult.Ok)
            assertEquals("宿主 API 3（批次 86 主题注册），旧插件 apiVersion 1/2 仍兼容", 3, PLUGIN_API_VERSION)

            val badApi = PluginLoader.load(
                pluginDir,
                manifest.copy(apiVersion = PLUGIN_API_VERSION + 1),
                context,
                dexCache,
            ) { expr -> "host-eval:$expr" }
            assertTrue(badApi is PluginLoadResult.Failed)
            val message = (badApi as PluginLoadResult.Failed).message
            assertTrue(
                "API 过高文案应可读：$message",
                message.contains("插件需要 API ${PLUGIN_API_VERSION + 1}") &&
                    message.contains("当前宿主仅支持 $PLUGIN_API_VERSION"),
            )

            val missing = PluginLoader.load(
                File(workDir, "missing-plugin-dir"),
                manifest,
                context,
                dexCache,
            ) { expr -> "host-eval:$expr" }
            assertTrue(missing is PluginLoadResult.Failed)
            assertEquals("插件缺少 classes.dex", (missing as PluginLoadResult.Failed).message)
        } finally {
            workDir.deleteRecursively()
        }
    }
}

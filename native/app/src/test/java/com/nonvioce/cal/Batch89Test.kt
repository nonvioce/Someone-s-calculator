package com.nonvioce.cal

import com.nonvioce.cal.tools.SymjaEvalPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 89：压缩打包 + review 缺陷修复（宿主侧）的回归契约。
 *
 * 纯逻辑/行为项走真跑（Giac 宿主库），UI 与生命周期项锁源码契约。
 */
class Batch89Test {

    private fun read(vararg candidates: String): String =
        candidates.map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到文件：${candidates.joinToString()}（cwd=${File(".").absolutePath}）")

    private fun mainSource(name: String): String = read(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    )

    private fun versionProps(): String = read(
        "version.properties",
        "../version.properties",
        "native/version.properties",
        "../../native/version.properties",
    )

    // ---------------------------------------------------------------- 打包

    @Test
    fun nativeLibsAreCompressedInsideApk() {
        val gradle = read(
            "build.gradle.kts",
            "app/build.gradle.kts",
            "native/app/build.gradle.kts",
        )
        assertTrue("必须声明 jniLibs 块", gradle.contains("jniLibs"))
        assertTrue(".so 必须在 APK 内压缩", gradle.contains("useLegacyPackaging = true"))
    }

    @Test
    fun versionIsFormalRelease() {
        val props = versionProps()
        assertTrue("正式版 versionName", props.contains("versionName=2.1.0"))
        assertTrue("正式版 buildNumber", props.contains("buildNumber=42"))
    }

    // ---------------------------------------------------------------- 缺陷 1：':=' 进会话定义

    @Test
    fun colonAssignmentIsRememberedAndExported() {
        try {
            assertEquals("42", SymjaEvalPool.evaluate("zzb89colon := 42").trim())
            val defs = SymjaEngine.exportDefsSync() ?: error("导出会话定义不应为 null")
            assertTrue(
                "':=' 赋值必须进会话定义：$defs",
                defs.any { it.trim().startsWith("zzb89colon :=") },
            )
            assertEquals("42", SymjaEvalPool.evaluate("zzb89colon").trim())
        } finally {
            runCatching { SymjaEvalPool.evaluate("Clear[zzb89colon]") }
        }
    }

    @Test
    fun purgeAlsoDropsSessionDefs() {
        try {
            SymjaEvalPool.evaluate("zzb89purge := 7")
            assertTrue(
                "定义应先进会话表",
                SymjaEngine.exportDefsSync().orEmpty().any { it.trim().startsWith("zzb89purge :=") },
            )
            SymjaEvalPool.evaluate("purge(zzb89purge)")
            assertFalse(
                "purge 后不得再残留在会话定义里",
                SymjaEngine.exportDefsSync().orEmpty().any { it.trim().startsWith("zzb89purge :=") },
            )
        } finally {
            runCatching { SymjaEvalPool.evaluate("purge(zzb89purge)") }
        }
    }

    @Test
    fun exportDefsFailureNeverOverwritesDiskDefs() {
        val engine = mainSource("SymjaEngine.kt")
        assertTrue(
            "导出失败必须返回 null 而不是空列表",
            engine.contains("fun exportDefsSync(): List<String>?"),
        )
        for (name in listOf("CalculatorActivity.kt", "ui/ConsoleActivity.kt")) {
            val src = mainSource(name)
            assertTrue("$name 必须按 null 跳过保存", src.contains("exportDefsSync() }.getOrNull()"))
            assertFalse(
                "$name 不得用空列表兜底覆盖磁盘 defs",
                src.contains("exportDefsSync() }.getOrDefault(emptyList())"),
            )
        }
    }

    // ---------------------------------------------------------------- 缺陷 2：超时看门狗

    @Test
    fun engineTimeoutUsesWatchdogAndPoisonFlag() {
        val engine = mainSource("SymjaEngine.kt")
        assertTrue("必须有独立看门狗线程", engine.contains("giac-watchdog"))
        assertTrue("求值必须提交到共享内核", engine.contains("SymjaEvalPool.submitKernel"))
        assertTrue("超时必须标记内核卡死", engine.contains("SymjaEvalPool.markStuckIfRunning("))
        assertFalse("不得再自建求值 worker", engine.contains("Executors.newSingleThreadExecutor"))

        val pool = mainSource("tools/SymjaEvalPool.kt")
        assertTrue("内核卡死标记", pool.contains("kernelStuck"))
        assertTrue("超时置位", pool.contains("markStuck()"))
        assertTrue("任务结束自动恢复", pool.contains("if (kernelStuck) kernelStuck = false"))
        assertTrue("排队中取消的任务不算卡死", pool.contains("task.started.get()"))
    }

    // ---------------------------------------------------------------- 缺陷 5 / 6 / 8：插件加载

    @Test
    fun pluginInstallLoadsImmediatelyAndLoadIsIdempotent() {
        val manager = mainSource("plugin/PluginManager.kt")
        assertTrue("安装后立即加载", manager.contains("loadPluginLocked(fresh, context)"))
        assertTrue("幂等加载入口", manager.contains("fun ensureLoadedBlocking("))
        assertTrue(
            "loadOnStartup 不再每次全量重载",
            manager.contains("manager.ensureLoadedBlocking(appContext)"),
        )
        assertFalse(
            "loadOnStartup 不得再直接全量重载",
            manager.contains("manager.loadEnabledPlugins(appContext"),
        )
        val app = mainSource("CalApplication.kt")
        assertTrue("冷启动仍在后台线程加载", app.contains("PluginManager.loadOnStartup"))
    }

    // ---------------------------------------------------------------- 缺陷 12：同名命令

    @Test
    fun pluginCommandsKeepAllCandidatesAndRestoreAfterUninstall() {
        val manager = mainSource("plugin/PluginManager.kt")
        assertTrue(
            "同名命令保留全部候选",
            manager.contains("MutableList<PluginConsoleCommand>"),
        )
        assertTrue("按插件 id 排序，行为与加载顺序无关", manager.contains("sortBy { it.pluginId }"))
        assertTrue("查询取排序最靠前的一个", manager.contains("?.firstOrNull()"))
        assertFalse(
            "不得再让先注册者独吞",
            manager.contains("if (!commands.containsKey(command.name))"),
        )
        assertTrue(
            "卸载后其余插件的注册要恢复",
            manager.contains("entry.value.removeAll { it.pluginId == pluginId }"),
        )
    }

    // ---------------------------------------------------------------- 缺陷 11：升级替换原子化

    @Test
    fun pluginUpgradeReplaceIsAtomicWithRollback() {
        val installer = mainSource("plugin/PluginInstaller.kt")
        assertTrue("旧目录先挪到备份", installer.contains(".backup-"))
        assertTrue("失败必须回滚", installer.contains("backup.renameTo(target)"))
        assertFalse(
            "不得再先删后改名",
            installer.contains("if (target.exists() && !target.deleteRecursively())"),
        )
    }

    // ---------------------------------------------------------------- 缺陷 10：历史对话框

    @Test
    fun historyDialogIsDismissedOnDestroy() {
        val calc = mainSource("CalculatorActivity.kt")
        assertTrue("必须持有对话框引用", calc.contains("private var historyDialog:"))
        assertTrue("onDestroy 必须 dismiss", calc.contains("historyDialog?.dismiss()"))
    }
}

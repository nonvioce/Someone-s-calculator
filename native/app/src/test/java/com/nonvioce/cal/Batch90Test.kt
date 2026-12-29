package com.nonvioce.cal

import com.nonvioce.cal.plugin.PluginInstaller
import com.nonvioce.cal.tools.SymjaEvalPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 批次 90：review 第 1 轮缺陷修复的回归契约。
 *
 * 覆盖：卡死标记竞态、排队/执行分开计时、恢复路径解除卡死、内核旁路补超时、
 * MCP 连接闸门、绘图宿主错误不再退化逐点、安装器备份回滚与启动恢复、插件锁外加载。
 */
class Batch90Test {

    private fun read(vararg candidates: String): String =
        candidates.map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到文件：${candidates.joinToString()}（cwd=${File(".").absolutePath}）")

    private fun mainSource(name: String): String = read(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    )

    private fun moduleSource(module: String, name: String): String = read(
        "../$module/src/main/java/com/nonvioce/cal/$name",
        "$module/src/main/java/com/nonvioce/cal/$name",
        "native/$module/src/main/java/com/nonvioce/cal/$name",
    )

    // ---------------------------------------------------------------- 缺陷 1：卡死标记竞态

    @Test
    fun stuckMarkingOnlyAppliesToRunningTasks() {
        val pool = mainSource("tools/SymjaEvalPool.kt")
        assertTrue("必须按任务状态判定", pool.contains("markStuckIfRunning"))
        assertTrue("必须检查任务是否已结束", pool.contains("!task.finished.get()"))
        assertTrue("置位与任务 finally 共用同一把锁", pool.contains("synchronized(task)"))
        assertTrue("任务结束要置 finished", pool.contains("task.finished.set(true)"))
        assertTrue("任务结束自动清标记", pool.contains("if (kernelStuck) kernelStuck = false"))
    }

    @Test
    fun normalEvaluationLeavesKernelHealthy() {
        assertEquals("2", SymjaEvalPool.evaluate("1+1").trim())
        assertFalse("正常求值不应留下卡死标记", SymjaEvalPool.kernelStuck)
        assertEquals("2", SymjaEngine.evaluateSync("1+1").trim())
        assertFalse("同步入口也不应留下卡死标记", SymjaEvalPool.kernelStuck)
    }

    // ---------------------------------------------------------------- 缺陷 2：排队与执行分开计时

    @Test
    fun timeoutCountsFromTaskStartNotSubmit() {
        val engine = mainSource("SymjaEngine.kt")
        assertTrue("必须先等任务真正开始", engine.contains("task.startedLatch.await("))
        assertTrue("剩余预算按开始时刻算", engine.contains("task.startedAtNanos.get()"))
        assertTrue("排队超时要单独提示", engine.contains("排队等待超过"))
        val decl = engine.substringAfter("private fun evaluateBlocking(").substringBefore("): Result")
        assertFalse("evaluateBlocking 不应再留未使用的 timeoutMs 形参", decl.contains("timeoutMs"))
    }

    // ---------------------------------------------------------------- 缺陷 4：内核旁路补超时 + 恢复路径

    @Test
    fun everyKernelPathSharesTimeoutAndRecovery() {
        val engine = mainSource("SymjaEngine.kt")
        assertFalse("不得再用 worker.execute 绕过 submitKernel", engine.contains("worker.execute"))
        assertFalse("不得再用 worker.submit 绕过 submitKernel", engine.contains("worker.submit"))
        assertTrue("导入 defs 必须带超时", engine.contains("task.future.get(IMPORT_TIMEOUT_MS"))
        assertTrue("导入超时也要标记卡死", engine.contains("SymjaEvalPool.markStuckIfRunning(task)"))
        assertTrue(
            "控制台 reset 必须能解除卡死",
            engine.contains("fun clearAllAsync") && engine.contains("SymjaEvalPool.submitKernel {"),
        )
    }

    // ---------------------------------------------------------------- 缺陷 3：MCP 连接闸门

    @Test
    fun mcpServerBoundsConcurrentConnections() {
        val http = moduleSource("plugin-mcp-server", "mcpplugin/McpHttp.kt")
        assertTrue("必须有并发闸门", http.contains("Semaphore(MAX_READER_CONNECTIONS)"))
        assertTrue("超限直接关连接", http.contains("connectionGate.tryAcquire()"))
        assertTrue("处理完必须归还许可", http.contains("connectionGate.release()"))
        assertTrue("请求头读超时收紧", http.contains("socket.soTimeout = HEADER_READ_TIMEOUT_MS"))
        assertTrue("闸门常量", http.contains("const val MAX_READER_CONNECTIONS"))
    }

    // ---------------------------------------------------------------- 缺陷 5：绘图不再把宿主错误当解析失败

    @Test
    fun plotSamplerTreatsHostErrorAsFailure() {
        val sampler = moduleSource("plugin-math-tools", "mathplugin/PlotSampler.kt")
        assertTrue("必须识别宿主错误文本", sampler.contains("isHostError"))
        assertTrue(
            "批量路径遇到宿主错误要整批失败而不是退化逐点",
            sampler.contains("if (isHostError(raw))"),
        )
        assertTrue("逐点路径同样要报错", sampler.contains("onError(IllegalStateException("))
    }

    // ---------------------------------------------------------------- 缺陷 6：备份回滚与启动恢复

    @Test
    fun installerReportsRollbackFailureAndRecoversBackups() {
        val installer = mainSource("plugin/PluginInstaller.kt")
        assertTrue("回滚失败必须给出备份路径", installer.contains("请手动恢复"))
        assertTrue("必须有启动恢复入口", installer.contains("fun recoverBackups("))

        val dir = Files.createTempDirectory("batch90-backup").toFile()
        try {
            val backup = File(dir, ".backup-calc.sample-12345").apply {
                mkdirs()
                File(this, "manifest.json").writeText("{}", Charsets.UTF_8)
            }
            assertEquals(listOf(backup.name), PluginInstaller.recoverBackups(dir))
            assertTrue("目标缺失时应回滚", File(dir, "calc.sample").isDirectory)
            assertFalse("备份目录应已消失", backup.exists())

            val stale = File(dir, ".backup-calc.sample-999").apply { mkdirs() }
            assertEquals(listOf(stale.name), PluginInstaller.recoverBackups(dir))
            assertFalse("目标存在时只清理残留", stale.exists())
            assertTrue(File(dir, "calc.sample").isDirectory)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- 缺陷 7：安装 / 启用不再持锁加载

    @Test
    fun pluginLoadHappensOutsideGlobalLock() {
        val manager = mainSource("plugin/PluginManager.kt")
        assertTrue("必须有锁外加载入口", manager.contains("private fun loadPlugin("))
        assertTrue("锁内只更新注册表", manager.contains("applyLoadResultLocked("))
        assertFalse(
            "安装不得在锁内加载",
            manager.contains("synchronized(lock) { loadPluginLocked(fresh, context) }"),
        )
        assertTrue("启动时恢复备份", manager.contains("PluginInstaller.recoverBackups(pluginsDir)"))
    }

    // ---------------------------------------------------------------- purge 无论成败都清会话定义

    @Test
    fun purgeClearsSessionDefsEvenWhenGiacErrors() {
        val core = mainSource("engine/GiacCore.kt")
        assertTrue("purge 清理必须放 finally", core.contains("} finally {"))
        assertTrue("清理会话定义表", core.contains("for (n in names) forgetDef(n)"))
    }
}

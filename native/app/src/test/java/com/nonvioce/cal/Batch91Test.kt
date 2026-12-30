package com.nonvioce.cal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 91：review 第 2 轮缺陷修复的回归契约。
 *
 * 覆盖：锁外加载的失效代号、工具页状态保存/恢复（可选接口）、工具页面层输入校验、
 * 统计图表分数输入、备份名时间戳、giac-verify 失败必须变红。
 */
class Batch91Test {

    private fun read(vararg candidates: String): String =
        candidates.map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到文件：${candidates.joinToString()}（cwd=${File(".").absolutePath}）")

    private fun mainSource(name: String): String = read(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    )

    private fun apiSource(): String = read(
        "../plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt",
        "plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt",
        "native/plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt",
    )

    private fun moduleSource(module: String, name: String): String = read(
        "../$module/src/main/java/com/nonvioce/cal/$name",
        "$module/src/main/java/com/nonvioce/cal/$name",
        "native/$module/src/main/java/com/nonvioce/cal/$name",
    )

    // ---------------------------------------------------------------- 缺陷 1：锁外加载竞态

    @Test
    fun inFlightLoadIsInvalidatedByDisableAndUninstall() {
        val manager = mainSource("plugin/PluginManager.kt")
        assertTrue("加载前要取代号", manager.contains("nextLoadTokenLocked(id)"))
        assertTrue("失效入口", manager.contains("invalidateLoadLocked(id)"))
        assertTrue("代号不一致要丢弃结果", manager.contains("loadTokens[id] != token"))
        assertTrue("还要核对启用状态与目录", manager.contains("stateStore.isEnabled(id)"))
        assertTrue("目录必须还在", manager.contains("File(pluginsDir, id).isDirectory"))
        assertTrue(
            "卸载必须先失效再删目录",
            manager.contains("synchronized(lock) { invalidateLoadLocked(id) }") &&
                manager.indexOf("invalidateLoadLocked(id) }") < manager.indexOf("PluginInstaller.uninstall(pluginsDir, id)"),
        )
    }

    // ---------------------------------------------------------------- 缺陷 3：工具页状态保存 / 恢复

    @Test
    fun toolPageStateUsesAndroidViewStateWithoutNewPluginApi() {
        // 批次 92：曾用「新增可选接口 PluginStatefulView」实现状态保存，但新接口会被 R8 改名、
        // 且旧宿主加载新插件会 NoClassDefFoundError。改为纯 Android View 状态机制，插件 API 零改动。
        val api = apiSource()
        assertFalse("不得新增插件 API 类型", api.contains("PluginStatefulView"))
        assertTrue("PluginToolPage 签名不变", api.contains("val factory: (Context) -> View"))

        val host = mainSource("PluginToolHostActivity.kt")
        assertTrue("宿主给插件 View 稳定 id", host.contains("created.id = R.id.plugin_tool_host_view"))
        assertFalse("宿主不再持有插件 View 引用", host.contains("private var pluginView:"))

        val ids = read(
            "src/main/res/values/ids.xml",
            "app/src/main/res/values/ids.xml",
            "native/app/src/main/res/values/ids.xml",
        )
        assertTrue("必须有稳定 id 资源", ids.contains("plugin_tool_host_view"))

        val page = moduleSource("plugin-math-tools", "ToolsActivity.kt")
        assertTrue("工具页保存状态", page.contains("override fun onSaveInstanceState()"))
        assertTrue("工具页恢复状态", page.contains("override fun onRestoreInstanceState("))
        assertTrue("保存复用已有 saveState", page.contains("saveState(bundle)"))
        assertTrue("恢复时重建页面", page.contains("initPage(state, runAuto = true)"))
        assertFalse(
            "不得再用插件私有 Parcelable（经 Parcel 恢复会 BadParcelableException）",
            page.contains("private class PageSavedState"),
        )
        assertTrue("保存直接返回 Bundle", page.contains("return bundle"))
        assertTrue(
            "保存必须调 super（框架靠它置 PFLAG_SAVE_STATE_CALLED，否则离开 App 即崩）",
            page.contains("super.onSaveInstanceState()"),
        )
        assertTrue(
            "恢复必须调 super（传 null）",
            page.contains("super.onRestoreInstanceState(null)"),
        )
        assertTrue("首次建 UI 不自动计算，避免双重求值", page.contains("initPage(null, runAuto = false)"))
    }

    // ---------------------------------------------------------------- 缺陷 2 / 4 / 5 / 6：工具页面层校验

    @Test
    fun toolPagesEnforceCoreInvariants() {
        val pages = moduleSource("plugin-math-tools", "tools/ToolPages.kt")
        assertTrue("直方图组距必须 > 0", pages.contains("组距 d 必须大于 0"))
        assertTrue("直方图频率必须非负", pages.contains("各组频率必须是非负数"))

        val logic = moduleSource("plugin-math-tools", "tools/ToolPageLogic.kt")
        assertTrue("二分法精度要支持分数", logic.contains("parseTolerance(tolRaw)"))
        assertTrue("精度错误文案要说明可填分数", logic.contains("可填分数如 1/2 或小数"))
        assertTrue(
            "对称变换 mode 1 要补退化直线校验（断言真实代码而非注释）",
            logic.contains("rejectDegenerateLine(v[0], v[1])"),
        )

        val cores = moduleSource("plugin-math-tools", "tools/ToolCores.kt")
        assertTrue("统计图表数值要支持分数", cores.contains("parseNumber(raw, \"数值\")"))
    }

    // ---------------------------------------------------------------- 待确认 3：备份名时间戳

    @Test
    fun backupNameUsesNonNegativeTimestamp() {
        val installer = mainSource("plugin/PluginInstaller.kt")
        assertTrue("nanoTime 可能为负，备份名要取绝对值", installer.contains("kotlin.math.abs(System.nanoTime())"))
    }

    // ---------------------------------------------------------------- 缺陷 8：giac-verify 失败必须变红

    @Test
    fun giacVerifyFailsWhenBuildOrProbeFails() {
        val verify = read(
            "../../.github/workflows/giac-verify.yml",
            ".github/workflows/giac-verify.yml",
            "../.github/workflows/giac-verify.yml",
        )
        assertEquals(
            "只允许「回传结果」两步保留 continue-on-error",
            2,
            Regex("continue-on-error: true").findAll(verify).count(),
        )
        assertFalse(
            "构建步骤不得吞失败",
            verify.contains("- name: 构建宿主库（控制组：无 LTO）\n        continue-on-error"),
        )
    }
}

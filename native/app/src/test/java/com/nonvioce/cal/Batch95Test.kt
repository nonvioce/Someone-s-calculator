package com.nonvioce.cal

import com.nonvioce.cal.parity.SymjaMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 95：第 6 轮（维护者自查，不派子代理）缺陷修复的回归契约。
 *
 * 覆盖：全量重载使在途单插件加载作废；科学计数法结果的可近似判定一致性。
 */
class Batch95Test {

    private fun mainSource(name: String): String = listOf(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $name")

    /** 全量重载必须让在途的 install / setEnabled 加载结果作废，否则会覆盖重载后的注册表。 */
    @Test
    fun fullReloadInvalidatesInFlightLoads() {
        val manager = mainSource("plugin/PluginManager.kt")
        val reload = manager.substringAfter("fun loadEnabledPlugins(").substringBefore("fun ensureLoaded(")
        assertTrue(
            "全量重载清空注册表前必须推进所有插件的加载代号",
            reload.contains("invalidateLoadLocked(plugin.manifest.id)"),
        )
        assertTrue(
            "推进必须发生在清空注册表之前",
            reload.indexOf("invalidateLoadLocked(plugin.manifest.id)") < reload.indexOf("pages.clear()"),
        )
    }

    /** 科学计数法结果：指数段不能被当成未知标识符（原先 1e5 判不可近似、1.5e-10 判可近似）。 */
    @Test
    fun scientificNotationResultsAreConsistentlyApproximable() {
        assertTrue("1e5 应可近似", SymjaMode.isApproximableResultText("1e5"))
        assertTrue("1.5e-10 应可近似", SymjaMode.isApproximableResultText("1.5e-10"))
        assertTrue("2E3 应可近似", SymjaMode.isApproximableResultText("2E3"))
        assertTrue("1/3 应可近似", SymjaMode.isApproximableResultText("1/3"))
        assertTrue("sqrt(2) 应可近似", SymjaMode.isApproximableResultText("sqrt(2)"))
        assertTrue("pi/2 应可近似", SymjaMode.isApproximableResultText("pi/2"))
        // 自由变量仍必须被拒绝（抹掉指数段不能把 2x 放进来）。
        assertFalse("2x 含自由变量，不可近似", SymjaMode.isApproximableResultText("2x"))
        assertFalse("x 不可近似", SymjaMode.isApproximableResultText("x"))
        assertFalse("列表不可近似", SymjaMode.isApproximableResultText("{1,2}"))
        assertFalse("方程不可近似", SymjaMode.isApproximableResultText("x=1"))
    }
}

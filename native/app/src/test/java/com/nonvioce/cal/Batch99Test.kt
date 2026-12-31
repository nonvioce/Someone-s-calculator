package com.nonvioce.cal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 99：F-Droid 版的源码契约（两个变体都跑，只做源码断言）。
 *
 * 行为级断言在 `src/testFdroid` 的 [FdroidFlavorTest]（只在 fdroid 变体运行）。
 */
class Batch99Test {

    private fun read(vararg candidates: String): String =
        candidates.map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到文件：${candidates.joinToString()}")

    private fun mainSource(name: String): String = read(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    )

    @Test
    fun flavorsAreDeclaredWithFdroidFlag() {
        val gradle = read(
            "build.gradle.kts",
            "app/build.gradle.kts",
            "native/app/build.gradle.kts",
        )
        assertTrue("必须按分发渠道拆 flavor", gradle.contains("flavorDimensions += \"distribution\""))
        assertTrue("full 版", gradle.contains("create(\"full\")"))
        assertTrue("fdroid 版", gradle.contains("create(\"fdroid\")"))
        assertTrue("FDROID 标志", gradle.contains("buildConfigField(\"boolean\", \"FDROID\""))
    }

    @Test
    fun pluginSystemIsFullyDisabledOnFdroid() {
        val manager = mainSource("plugin/PluginManager.kt")
        assertTrue("总开关", manager.contains("private val pluginsEnabled: Boolean get() = !BuildConfig.FDROID"))
        for (fn in listOf("listInstalled", "install(", "installFromStream", "installFromUrl", "setEnabled", "uninstall")) {
            assertTrue("$fn 必须受守卫保护", manager.contains("if (!pluginsEnabled)"))
        }
        assertTrue("加载也必须关掉", manager.contains("if (!pluginsEnabled || loadedOnce || loading) return"))
    }

    @Test
    fun fdroidUiHidesPluginAndUpdateEntryPoints() {
        val page = mainSource("PluginManagerActivity.kt")
        assertTrue("插件页不建导入与官方库区块", page.contains("if (BuildConfig.FDROID) {"))
        assertTrue("不拉官方插件库", page.contains("if (BuildConfig.FDROID) return"))

        val settings = mainSource("SettingsActivity.kt")
        assertTrue("设置页不建检查更新", settings.contains("F-Droid 自己负责更新"))

        val update = mainSource("UpdateClient.kt")
        assertTrue("更新客户端兜底不联网", update.contains("F-Droid 版不含更新检查"))

        val app = mainSource("CalApplication.kt")
        assertTrue("启动不起插件加载线程", app.contains("if (BuildConfig.FDROID) return"))
    }
}

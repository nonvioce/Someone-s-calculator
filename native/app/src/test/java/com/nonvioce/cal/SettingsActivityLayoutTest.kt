package com.nonvioce.cal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 52：设置页移除 MCP 端口输入框后的布局回归。 */
class SettingsActivityLayoutTest {

    @Test
    fun settingsHasNoMcpSectionAndKeepsApproxSlider() {
        val file = candidates("SettingsActivity.kt").firstOrNull()
            ?: error("找不到 SettingsActivity.kt：${File(".").absolutePath}")
        val src = file.readText()
        assertFalse("设置页不应再有 MCP 区块", src.contains("MCP 服务器"))
        assertFalse("设置页不应再引用 McpService", src.contains("McpService"))
        assertTrue("近似位数滑杆保留", src.contains("buildApproxDigits()"))
        assertTrue("主题选择保留", src.contains("buildThemeSelector()"))
    }

    private fun candidates(name: String) = listOf(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    ).map(::File).filter { it.isFile }
}

package com.nonvioce.cal

import com.nonvioce.cal.ui.NavRailMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 41/60/63/78：顶栏展开 4 个入口（插件工具/控制台/设置/关于；旧工具与 MCP 已移除）在 360dp 屏宽内完整显示。 */
class Batch41NavRailTest {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    @Test
    fun navRailFiveItemsFitTypical360dpScreen() {
        assertTrue(
            "4 个入口 + 菜单 + 右侧 2 个动作 + 左右 padding 应在 360dp 内放下：" +
                "total=${NavRailMetrics.EXPANDED_ROW_WIDTH_DP}dp",
            NavRailMetrics.EXPANDED_ROW_WIDTH_DP <= NavRailMetrics.TYPICAL_SCREEN_DP,
        )
        assertTrue(
            "入口总宽应不超过 itemsScroll 可用宽度：items=${NavRailMetrics.ITEMS_WIDTH_DP}dp " +
                "available=${NavRailMetrics.ITEMS_AVAILABLE_DP}dp",
            NavRailMetrics.ITEMS_WIDTH_DP <= NavRailMetrics.ITEMS_AVAILABLE_DP,
        )
        assertEquals(4, NavRailMetrics.ITEM_COUNT)
        assertTrue(
            "24dp 图标在 40dp 按钮 + 8dp 内边距内完整显示",
            NavRailMetrics.ITEM_BUTTON_DP - NavRailMetrics.ITEM_PADDING_DP * 2 >= NavRailMetrics.ICON_DP,
        )
        assertTrue("入口宽度仍保持可用触控尺寸（≥40dp）", NavRailMetrics.ITEM_BUTTON_DP >= 40)

        val src = source("java/com/nonvioce/cal/ui/NavRailView.kt")
        assertTrue("入口按钮使用 NavRailMetrics.ITEM_BUTTON_DP", src.contains("dp(NavRailMetrics.ITEM_BUTTON_DP)"))
        assertTrue("入口内边距使用 NavRailMetrics.ITEM_PADDING_DP", src.contains("dp(NavRailMetrics.ITEM_PADDING_DP)"))
        assertTrue("菜单按钮使用 NavRailMetrics.MENU_BUTTON_DP", src.contains("dp(NavRailMetrics.MENU_BUTTON_DP)"))
        assertTrue("右侧动作使用 NavRailMetrics.ACTION_BUTTON_DP", src.contains("dp(NavRailMetrics.ACTION_BUTTON_DP)"))
        assertEquals(
            "展开入口为 4 个（插件工具/控制台/设置/关于；MCP 已移除）",
            4,
            Regex("""addItem\(R\.drawable\.ic_nav_""").findAll(src).count(),
        )
        assertTrue("入口使用插件图标", src.contains("R.drawable.ic_nav_plugin"))
        assertTrue("插件入口进入已注册工具 / 命令页", src.contains("\"插件工具\""))
        assertFalse("旧工具入口已移除", src.contains("ic_nav_tools"))
        assertFalse("MCP 入口已移除", src.contains("R.drawable.ic_nav_mcp"))
        assertTrue("不应再有写死的 48dp 入口宽度", !src.contains("dp(48)"))
    }
}

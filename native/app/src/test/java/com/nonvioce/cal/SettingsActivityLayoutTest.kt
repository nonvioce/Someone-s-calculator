package com.nonvioce.cal

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 9a：设置页闪退回归。
 *
 * Material 1.12 `TextInputLayout.addView(child, params)` 会把 params 原样赋给内部
 * inputFrame，再在 `updateInputLayoutMargins()` 中强转为 `LinearLayout.LayoutParams`；
 * 传普通 `ViewGroup.LayoutParams` 会 ClassCastException。这里做源码级契约断言，
 * 防止后续重构再把参数类型改回去。
 */
class SettingsActivityLayoutTest {

    @Test
    fun portFieldChildUsesLinearLayoutLayoutParams() {
        val file = candidates("SettingsActivity.kt").firstOrNull()
            ?: error("找不到 SettingsActivity.kt：${File(".").absolutePath}")
        val src = file.readText()
        val start = src.indexOf("portLayout.addView(")
        assertTrue("找不到 portLayout.addView 调用", start >= 0)
        val block = src.substring(start, minOf(src.length, start + 700))
        assertTrue("TextInputLayout 子视图必须用 LinearLayout.LayoutParams：$block", block.contains("LinearLayout.LayoutParams("))
        assertFalse("不能给 TextInputLayout 传裸 ViewGroup.LayoutParams", block.contains("ViewGroup.LayoutParams("))
    }

    private fun candidates(name: String) = listOf(
        "src/main/java/com/nonvioce/cal/$name",
        "app/src/main/java/com/nonvioce/cal/$name",
        "native/app/src/main/java/com/nonvioce/cal/$name",
    ).map(::File).filter { it.isFile }
}

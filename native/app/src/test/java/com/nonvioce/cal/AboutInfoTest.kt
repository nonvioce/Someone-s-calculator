package com.nonvioce.cal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 6：关于页版本号来源与设置项契约。
 *
 * 版本号断言直接对 [BuildConfig.VERSION_NAME]（Gradle versionName）做：
 * 关于页显示的字符串必须由同一个值拼出，不许出现硬编码版本串。
 */
class AboutInfoTest {

    @Test
    fun aboutVersionMatchesVersionName() {
        assertFalse("BuildConfig.VERSION_NAME 不能为空", BuildConfig.VERSION_NAME.isBlank())
        assertEquals(
            "版本 ${BuildConfig.VERSION_NAME}",
            AboutInfo.versionLine(BuildConfig.VERSION_NAME),
        )
        // 显示串里必须原样包含 versionName（避免 UI 另拼一个版本号）。
        assertTrue(AboutInfo.versionLine(BuildConfig.VERSION_NAME).contains(BuildConfig.VERSION_NAME))
    }

    @Test
    fun versionLineUsesPassedVersionAndIsNotHardcoded() {
        assertEquals("版本 9.8.7-test", AboutInfo.versionLine("9.8.7-test"))
    }

    @Test
    fun settingsDefaultsMatchDart() {
        // lib/settings.dart：defaultApproxDigits=10 / min=0 / max=15
        assertEquals(10, AppSettings.DEFAULT_APPROX_DIGITS)
        assertEquals(0, AppSettings.MIN_DIGITS)
        assertEquals(15, AppSettings.MAX_DIGITS)


        assertTrue(AppSettings.isValidDigits(0))
        assertTrue(AppSettings.isValidDigits(15))
        assertFalse(AppSettings.isValidDigits(-1))
        assertFalse(AppSettings.isValidDigits(16))
    }

    @Test
    fun aboutListsRequiredLicenses() {
        assertEquals("MIT", AboutInfo.LICENSE_NAME)
        assertEquals("nonvioce", AboutInfo.AUTHOR)
        val giac = AboutInfo.DEPENDENCIES.firstOrNull { it.name.contains("Giac") }
        assertTrue("第三方声明必须包含 Giac", giac != null)
        assertEquals("GPL-3.0-or-later", giac!!.license)
    }

    /** 批次 89：关于页移除「LGPL 说明」与「致谢」两段，数据层常量一并删除。 */
    @Test
    fun aboutPageDropsLgplNoteAndThanks() {
        fun source(name: String): String = listOf(
            "src/main/java/com/nonvioce/cal/$name",
            "app/src/main/java/com/nonvioce/cal/$name",
            "native/app/src/main/java/com/nonvioce/cal/$name",
        ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("找不到 $name")

        val info = source("AboutInfo.kt")
        val page = source("AboutActivity.kt")
        assertFalse("AboutInfo 不再保留 LGPL_NOTE", info.contains("LGPL_NOTE"))
        assertFalse("AboutInfo 不再保留 THANKS", info.contains("THANKS"))
        assertFalse("关于页不再渲染 LGPL 段落", page.contains("LGPL 说明"))
        assertFalse("关于页不再渲染致谢段落", page.contains("\"致谢\""))
        assertTrue("第三方依赖段保留", page.contains("第三方依赖"))
    }
}

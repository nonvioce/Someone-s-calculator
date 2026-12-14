package com.nonvioce.cal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        // lib/settings.dart：defaultMcpPort=8734 / min=1024 / max=65535
        assertEquals(8734, AppSettings.DEFAULT_MCP_PORT)
        assertEquals(1024, AppSettings.MIN_PORT)
        assertEquals(65535, AppSettings.MAX_PORT)
        // lib/settings.dart：defaultApproxDigits=10 / min=0 / max=15
        assertEquals(10, AppSettings.DEFAULT_APPROX_DIGITS)
        assertEquals(0, AppSettings.MIN_DIGITS)
        assertEquals(15, AppSettings.MAX_DIGITS)

        assertTrue(AppSettings.isValidPort(1024))
        assertTrue(AppSettings.isValidPort(65535))
        assertFalse(AppSettings.isValidPort(1023))
        assertFalse(AppSettings.isValidPort(65536))

        assertTrue(AppSettings.isValidDigits(0))
        assertTrue(AppSettings.isValidDigits(15))
        assertFalse(AppSettings.isValidDigits(-1))
        assertFalse(AppSettings.isValidDigits(16))
    }

    @Test
    fun aboutListsRequiredLicenses() {
        assertEquals("MIT", AboutInfo.LICENSE_NAME)
        assertEquals("nonvioce", AboutInfo.AUTHOR)
        val symja = AboutInfo.DEPENDENCIES.firstOrNull { it.name.contains("Symja") }
        assertTrue("第三方声明必须包含 Symja", symja != null)
        assertEquals("LGPL-3.0", symja!!.license)
        assertTrue(AboutInfo.LGPL_NOTE.contains("LGPL-3.0"))
        assertTrue(AboutInfo.LGPL_NOTE.contains("NOTICE.md"))
    }
}

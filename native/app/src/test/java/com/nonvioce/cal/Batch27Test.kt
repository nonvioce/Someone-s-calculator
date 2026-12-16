package com.nonvioce.cal

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 27：关于页链接可点 + ocr2 medium 回归（纯 JVM / 源码契约）。 */
class Batch27Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun aboutInfoUrls(): List<String> =
        listOf(AboutInfo.REPO_URL) + AboutInfo.DEPENDENCIES.map { it.url }

    @Test
    fun aboutLinksUseClickableSpansAndOpenBrowser() {
        val src = source("java/com/nonvioce/cal/AboutActivity.kt")
        assertTrue("链接文本应使用 ClickableSpan", src.contains("ClickableSpan()"))
        assertTrue("链接文本应使用 SpannableString", src.contains("SpannableString(text)"))
        assertTrue("应设置 linksClickable", src.contains("linksClickable = true"))
        assertTrue("应设置 LinkMovementMethod", src.contains("movementMethod = LinkMovementMethod.getInstance()"))
        assertTrue("点击高亮应透明", src.contains("highlightColor = Color.TRANSPARENT"))
        assertTrue("点击回调应构造 ACTION_VIEW Intent", src.contains("Intent(Intent.ACTION_VIEW, uri)"))
        assertTrue("应先校验 http/https scheme", src.contains("uri.scheme != \"http\" && uri.scheme != \"https\""))
        assertTrue("打开失败应提示", src.contains("AboutInfo.OPEN_URL_FAIL"))
        assertTrue("链接颜色走主题 colorPrimary", src.contains("R.attr.colorPrimary"))
        assertTrue("第三色走主题 colorTertiary", src.contains("R.attr.colorTertiary"))
        assertTrue("不再只复制链接", !src.contains("copyLink("))
        assertTrue("不再依赖剪贴板复制", !src.contains("ClipboardManager"))
    }

    @Test
    fun allAboutUrlsAreHttps() {
        assertTrue(AboutInfo.DEPENDENCIES.isNotEmpty())
        for (url in aboutInfoUrls()) {
            assertTrue("关于页链接必须是 https：$url", url.startsWith("https://"))
        }
    }
}

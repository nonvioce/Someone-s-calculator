package com.nonvioce.cal

/**
 * 关于页的纯数据与文案（批次 6），照 Dart `lib/about_page.dart` 与 `NOTICE.md`。
 *
 * 版本号**不在这里硬编码**：调用方传入 `BuildConfig.VERSION_NAME`
 * （由 Gradle 的 versionName 生成，与 manifest 合并结果一致）。
 */
object AboutInfo {

    const val APP_NAME = "某人的计算器 2"
    const val AUTHOR = "nonvioce"
    const val REPO_URL = "https://github.com/nonvioce/Someone-s-calculator"
    const val REPO_LABEL = "github.com/nonvioce/Someone-s-calculator"
    const val LICENSE_NAME = "MIT"
    const val COPYRIGHT = "Copyright (c) 2026 nonvioce"

    const val TAGLINE = "运行在 Android 上的符号计算器：原生 Kotlin 界面，Giac 做符号运算。"

    data class Dependency(
        val name: String,
        val version: String,
        val license: String,
        val url: String,
    )

    val DEPENDENCIES: List<Dependency> = listOf(
        Dependency(
            "Giac",
            "1.2.4-e6a23b0",
            "GPL-3.0-or-later",
            "https://github.com/geogebra/giac",
        ),
        Dependency(
            "AndroidX AppCompat",
            "1.7.0",
            "Apache-2.0",
            "https://developer.android.com/jetpack/androidx/releases/appcompat",
        ),
        Dependency(
            "Material Components",
            "1.12.0",
            "Apache-2.0",
            "https://github.com/material-components/material-components-android",
        ),
        Dependency(
            "desugar_jdk_libs",
            "2.1.5",
            "Apache-2.0",
            "https://developer.android.com/build/desugar",
        ),
    )

    const val LGPL_NOTE =
        "批次 60 起已移除 Symja / matheclipse 与 Guava、log4j、NanoHTTPD 依赖；" +
            "符号运算由 Giac 1.2.4-e6a23b0（JNI，arm64-v8a libgiac_jni.so）承担。" +
            "完整第三方声明见仓库的 NOTICE.md。"

    const val THANKS =
        "界面排版参考 TeX 的基线模型；函数面板的说明文本来自原函数目录。"

    const val COPY_LINK_OK = "链接已复制"
    const val COPY_LINK_FAIL_PREFIX = "复制失败，请手动输入："
    const val OPEN_URL_FAIL = "没有能打开链接的应用，请到 GitHub 手动下载"

    /** 关于页显示的版本串；唯一来源是传入的 versionName。 */
    fun versionLine(versionName: String): String = "版本 $versionName"
}

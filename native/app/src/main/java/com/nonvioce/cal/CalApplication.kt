package com.nonvioce.cal

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.nonvioce.cal.plugin.PluginManager

/**
 * 原生入口。
 *
 * · `DynamicColors`：API 31+ 使用系统动态取色；低于 31 自动回落到 Material3 baseline 主题，
 *   满足 MD3 知识库 D2「dynamic color 必须有 fallback」。
 * · 批次 63：后台线程加载已启用插件（默认无插件，不阻塞启动；单个插件异常由 PluginManager 兜住）。
 */
class CalApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        val appContext = applicationContext
        // 批次 99：F-Droid 版不含插件，不必起加载线程。
        if (BuildConfig.FDROID) return
        Thread({
            runCatching { PluginManager.loadOnStartup(appContext) }
        }, "plugin-load").start()
    }
}

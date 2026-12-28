package com.nonvioce.cal

import android.app.Activity
import android.content.res.Configuration
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 系统栏外观的统一入口：状态栏和导航栏图标必须一起切换。
 *
 * 浅底主题（樱花、浅色插件主题如 E-Ink）下页面是纯白底，深色模式下若不把
 * `isAppearanceLightNavigationBars` 也置为 true，导航栏图标（手势条/三键）仍是浅色、基本看不见。
 */
object WindowAppearance {

    /** 按当前深色模式 + 主题的 [lightBars]（浅底）策略同时刷新状态栏与导航栏图标深浅。 */
    fun applySystemBars(activity: Activity, lightBars: Boolean) {
        val night = (activity.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val light = !night || lightBars
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

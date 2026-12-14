package com.nonvioce.cal

import android.app.Application
import com.google.android.material.color.DynamicColors
import org.matheclipse.core.basic.AndroidLoggerFix

/**
 * 原生入口。
 *
 * · `AndroidLoggerFix.fix()`：Symja 在 Android 上需要修 log4j 的 StackLocator（反射 setAccessible），
 *   按官方 Android 示例在 Application.onCreate() 里调用。与 main 的 CalApplication 口径一致。
 * · `DynamicColors`：API 31+ 使用系统动态取色；低于 31 自动回落到 Material3 baseline 主题，
 *   满足 MD3 知识库 D2「dynamic color 必须有 fallback」。
 */
class CalApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidLoggerFix.fix()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}

package com.nonvioce.cal

import android.app.Application
import com.google.android.material.color.DynamicColors

/**
 * 原生入口。
 *
 * · `DynamicColors`：API 31+ 使用系统动态取色；低于 31 自动回落到 Material3 baseline 主题，
 *   满足 MD3 知识库 D2「dynamic color 必须有 fallback」。
 */
class CalApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}

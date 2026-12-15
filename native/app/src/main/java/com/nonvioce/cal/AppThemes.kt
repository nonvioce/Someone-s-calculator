package com.nonvioce.cal

import android.app.Activity

/**
 * 主题落地入口（批次 25）。
 *
 * · DEFAULT：沿用 Theme.Cal（MD3 DayNight + API31+ 动态取色）；
 * · EINK：沿用既有白底黑字分支（不套主题 overlay，避免破坏既有 E-Ink 行为）；
 * · SAKURA：套 Theme.Cal.Sakura，全部颜色通过 MD3 语义角色覆盖，
 *   视图代码只读 ?attr / MaterialColors，不写死品牌色。
 *
 * 必须在 Activity.onCreate 里、构建任何视图前调用；DynamicColors 的
 * onActivityPreCreated 回调早于 onCreate，因此这里 setTheme 能覆盖动态取色。
 */
object AppThemes {
    fun apply(activity: Activity, theme: AppTheme) {
        if (theme == AppTheme.SAKURA) {
            activity.setTheme(R.style.Theme_Cal_Sakura)
        }
    }

    /** Sakura 是固定浅色主题：深色系统模式下系统栏图标也应保持深色。 */
    fun prefersLightSystemBars(theme: AppTheme): Boolean =
        theme == AppTheme.EINK || theme == AppTheme.SAKURA
}

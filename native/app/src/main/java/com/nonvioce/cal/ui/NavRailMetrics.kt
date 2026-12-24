package com.nonvioce.cal.ui

/**
 * 顶栏图标条尺寸常量（纯 Kotlin，便于 JVM 单测核对 360dp 屏宽下的展开布局）。
 *
 * 展开时一行依次是：左 padding + 菜单按钮 + 4 个展开入口（插件/控制台/设置/关于）+ 精确/近似按钮 + 函数按钮 + 右 padding。
 * 批次 41：入口按钮 48dp→40dp、内边距 10dp→8dp，保证 4 个入口在 360dp 屏宽内完整显示且不遮挡右侧动作。
 */
object NavRailMetrics {
    const val BAR_PADDING_DP = 4
    const val MENU_BUTTON_DP = 48
    const val ITEM_BUTTON_DP = 40
    const val ITEM_PADDING_DP = 8
    const val ACTION_BUTTON_DP = 48
    const val ITEM_COUNT = 4
    const val ICON_DP = 24
    const val TYPICAL_SCREEN_DP = 360

    const val ITEMS_WIDTH_DP = ITEM_BUTTON_DP * ITEM_COUNT
    const val ITEMS_AVAILABLE_DP =
        TYPICAL_SCREEN_DP - BAR_PADDING_DP * 2 - MENU_BUTTON_DP - ACTION_BUTTON_DP * 2
    const val EXPANDED_ROW_WIDTH_DP =
        BAR_PADDING_DP * 2 + MENU_BUTTON_DP + ITEMS_WIDTH_DP + ACTION_BUTTON_DP * 2
}

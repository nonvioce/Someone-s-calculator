package com.nonvioce.cal

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build

/**
 * Android 13+ 通知权限统一入口（批次 27）：
 * 主界面与设置页启动 MCP 前台服务前都调用这里，避免某一入口漏申请导致前台通知不可见。
 */
object McpNotificationPermission {
    const val REQUEST_CODE = 1001

    fun ensureRequested(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            activity.requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_CODE,
            )
        }
    }
}

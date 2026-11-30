package com.nonvioce.cal

import android.app.Application
import org.matheclipse.core.basic.AndroidLoggerFix

/**
 * Symja 在 Android 上需要修掉 log4j 的 StackLocator（它用 setAccessible 反射），
 * 按官方 Android 示例的做法在 Application.onCreate() 里调用。
 */
class CalApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidLoggerFix.fix()
    }
}

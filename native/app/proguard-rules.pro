# ============================================================
# 批次 60：Giac（JNI）发布构建 keep 规则
# 只保留 JNI 入口；其余交给 R8 可达性分析（默认 enableR8=false）。
# ============================================================

# JNI 按类名/方法名查找 Java_com_nonvioce_cal_engine_GiacNative_*；
# 被 R8 改名或裁掉后 native 方法会 UnsatisfiedLinkError。
-keep class com.nonvioce.cal.engine.GiacNative { *; }

# 批次 74：插件 API 是宿主与插件 dex 的二进制契约（插件 compileOnly 编译期按原名引用），
# R8 开启时不得改名/裁掉/重打包，否则插件入口的接口解析会失败。
-keep class com.nonvioce.cal.plugin.PluginEntry { *; }
-keep interface com.nonvioce.cal.plugin.PluginHost { *; }
-keep class com.nonvioce.cal.plugin.PluginToolPage { *; }
-keep class com.nonvioce.cal.plugin.PluginConsoleCommand { *; }
# 批次 86：主题插件（API 3）按原名引用 PluginTheme / ThemePalette 及其合成默认参数构造器。
-keep class com.nonvioce.cal.plugin.PluginTheme { *; }
-keep class com.nonvioce.cal.plugin.ThemePalette { *; }

# 批次 75：插件 dex 在宿主 classloader 里按原名解析运行时依赖；-repackageclasses 'x'
# 会把未被 keep 的 Kotlin stdlib / Material 类改名成 x.*，插件就报
# NoClassDefFoundError: kotlin.collections.CollectionsKt。这里保留插件可见的运行时原名。
#  - Kotlin stdlib：插件不打包、全部按原名引用（含 internal 顶层函数），必须完整保留。
-keep class kotlin.** { *; }
#  - Material / AppCompat：官方插件 compileOnly 引用（MaterialButton/MaterialSwitch/
#    RangeSlider/MaterialColors/R$attr 等）；保留类名与全部成员，避免插件按原名调用的方法/字段被改名。
-keep class com.google.android.material.** { *; }
-keep class androidx.appcompat.** { *; }

# Android 上不存在的可选类（第三方注解/调试引用）不拦构建。
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.imageio.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.management.**
-dontwarn org.osgi.framework.**
-dontwarn javax.annotation.concurrent.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**

# 混淆命名压缩：未显式 keep 类名的类放进短包名，缩短 dex 字符串池。
-repackageclasses 'x'

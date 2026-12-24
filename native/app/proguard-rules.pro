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

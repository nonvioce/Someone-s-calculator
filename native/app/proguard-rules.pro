# ============================================================
# Symja 3.2.0 在 Android 上的 R8 规则（细粒度 keep）
#
# 验证方式：symja-audit 用 ProGuard 7 按本文件处理与 App 同版本的依赖，
# 再把产物交给 218 函数审计。只有审计全绿，build-apk 才传
# ORG_GRADLE_PROJECT_enableR8=true。
#
# 每条 keep 都写清楚「哪个类通过什么机制被反射 / ServiceLoader 加载」；
# edu.jas / org.hipparchus 不再整包 keep —— 它们由 Symja 直接引用，
# 交给可达性分析保留实际用到的类。
# 批次 17：org.matheclipse 也不再整包 keep，只保留反射入口（见上）。
# ============================================================

# ---- Android 上不存在的、被 log4j / Symja / Guava 引用的类 ----
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.imageio.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.management.**
-dontwarn org.osgi.framework.**
-dontwarn org.owasp.encoder.**
-dontwarn org.apache.lucene.**
-dontwarn javax.annotation.concurrent.**
-dontwarn edu.umd.cs.findbugs.annotations.**
-dontwarn java.rmi.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
# Jackson 的 JAXB 可选集成引用 javax.xml.bind；Android 上没有这套 API。
-dontwarn javax.xml.bind.**
# log4j2-android 的 classes.jar 里有 android.* / dalvik.* 引用。
# R8 构建时由 android.jar 提供；symja-audit 的纯 JVM 审计里不存在，忽略即可。
-dontwarn android.**
-dontwarn dalvik.**

# 保留反射/序列化需要的元数据；R8 默认规则已含大部分，这里显式写死，
# 避免换 AGP 版本时默认规则变化影响 Symja 的注解/泛型签名读取。
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# ---- Symja 本体：按需 keep，其余交给 R8 收缩 ----
# 依据：Symja 的 FunctionDefinitions$Initializer 直接引用全部 builtin /
# reflection.system 顶层实现类，ExprEvaluator → EvalEngine → F/S 又静态串起
# 求值内核；这些由可达性分析保留，不再整包 keep（整包 keep 会让每个类里
# 未被调用的方法/字段全部留在 dex 里）。
# 只保留真正按字符串/反射访问的入口：
#  · AndroidLoggerFix 用 Class.forName / getDeclaredField 访问 log4j StackLocator；
#  · Integrate 用 getDeclaredField 按字符串读写 INTEGRATE_RULES_* 静态字段。
-keep class org.matheclipse.core.basic.AndroidLoggerFix { *; }
-keep class org.matheclipse.core.reflection.system.Integrate { *; }

# ---- apfloat：按 system property 里的类名字符串反射创建 ----
# 依据：build.gradle.kts 记录的真机崩溃 —— org.apfloat.internal.LongBuilderFactory
# 由 "builderFactory" 属性指定；R8 改名后 F.<clinit> 抛
# ExceptionInInitializerError，整个 Symja 求值失败。
-keep class org.apfloat.** { *; }

# ---- log4j2-android 的 ContextFactory ----
# 依据：log4j 通过 system property "log4j2.loggerContextFactory" 里的
# 【字符串】加载 com.celeral.android.logging.log4j.AndroidLoggerContextFactory；
# R8 看不到引用关系，改名后运行时 ClassNotFoundException。
-keep class com.celeral.android.logging.log4j.** { *; }

# ---- log4j：保留类名（按名加载），成员与未用类交给可达性收缩（批次 22）----
# 依据：Symja 只引用 Logger / LogManager / Level，log4j2-android 用
# log4j2.component.properties 里的类名实例化 AndroidLoggerContextFactory。
# 类名仍全部保留（ServiceLoader / Class.forName 不会因改名失败），但不再
# 整包保留成员：未引用的 log4j-api 类/方法可被 R8 裁掉（约 27% class 字节）。
-keepnames class org.apache.logging.log4j.**
# 反射补丁入口（AndroidLoggerFix 用 getDeclaredField/getDeclaredMethod 访问）。
-keep class org.apache.logging.log4j.util.StackLocator { *; }
# PropertySource 由 ServiceLoader 按 META-INF/services 里的类名实例化，
# 需要保留类本身与无参构造；其余成员允许收缩。
-keep class org.apache.logging.log4j.util.EnvironmentPropertySource { public <init>(); }
-keep class org.apache.logging.log4j.util.SystemPropertiesPropertySource { public <init>(); }
# 枚举的 values()/valueOf() 被 JDK EnumSet/Class.getEnumConstants 按名反射：
# 只留类名不够，须保留这两个编译器生成的方法（否则 StandardLevel.<clinit> 的
# EnumSet.allOf 抛 "not an enum"，审计 run 49615453927 已实测）。
-keepclassmembers enum org.apache.logging.log4j.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- log4j 静默：删掉 debug / trace / info 调用（批次 22）----
# Symja 的日志调用是 Logger 接口上的 debug(...) / trace(...) / info(...)；
# 这些方法只写日志、不影响求值结果。保守起见不删 error/warn，也不删
# 通用 log(Level, ...)（大量调用带 Level 参数，无法静态区分级别）。
-assumenosideeffects class org.apache.logging.log4j.Logger {
    public void debug(...);
    public void trace(...);
    public void info(...);
}

# ---- Guava 并发实现类：PartitionsP 触发 AbstractFuture 加载时会链接到它 ----
# 依据：细粒度收缩后 PartitionsP[5] 抛
# NoClassDefFoundError: com/google/common/util/concurrent/AbstractFutureState。
# AbstractFuture 被保留，但实现类被当成未引用删掉；保留 concurrent 包消除
# keepnames 与实际链接之间的缝隙（Guava 其他包仍允许收缩）。
-keep class com.google.common.util.concurrent.** { *; }

# ---- Jackson：保留类名（ServiceLoader / 反射按名加载），允许收缩未用类 ----
# 依据：旧版 [[batch 17]] 细粒度收缩在 F.<clinit> -> GraphicsOptions.<clinit>
# 失败，因为 Jackson 通过 ServiceLoader / 反射按【类名】加载 Module 与
# AnnotationIntrospector；允许改名后 <clinit> 抛 ExceptionInInitializerError。
# 批次 22 改为只保类名（不改名），成员与未可达类交给 R8 收缩：Symja 实际只
# 直接引用 19 个 tree-model 类（ObjectMapper / JsonNode / *Node），整包保留
# 813 个 databind 类 + 221 个 core 类属于巨额浪费。218 函数审计直接覆盖
# GraphicsOptions.<clinit> 的 ObjectMapper 初始化与 JSON 解析。
-keepnames class com.fasterxml.jackson.**
# META-INF/services 里按类名找的无参构造（ObjectCodec=ObjectMapper、JsonFactory）。
-keep class com.fasterxml.jackson.core.JsonFactory { public <init>(); }
-keep class com.fasterxml.jackson.databind.ObjectMapper { public <init>(); }
-keepclassmembers enum com.fasterxml.jackson.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- 不再整包 keep、交给 R8 可达性分析的包 ----
# edu.jas.**      Symja 的 Factor / PolynomialGCD / FactorInteger 等直接引用具体类；
# org.hipparchus.** Symja 的 Eigenvalues / SVD / Bessel / Erf 等直接引用具体类；
# com.google.guava / org.nanohttpd 同理。
# 这些包的实际使用路径由 symja-audit 的 218 函数审计覆盖。

# ---- 混淆命名压缩（批次 22）----
# 把未显式 keep 类名的类统一放进短包名，缩短 dex 字符串池里的类型描述符；
# 只影响可读性，不影响行为。keepnames 的类（Symja 审计侧、Jackson、log4j、
# apfloat、AndroidLoggerFix/Integrate 等反射入口）保持原包名。
-repackageclasses 'x'

# ---- SymEngine JNI（批次 51 探针）----
# JNI 按类名/方法名查找 Java_com_nonvioce_cal_engine_SymEngineNative_*；
# 被 R8 改名或裁掉后 native 方法会 UnsatisfiedLinkError。
-keep class com.nonvioce.cal.engine.SymEngineNative { *; }

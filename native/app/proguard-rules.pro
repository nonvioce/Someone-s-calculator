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

# ---- log4j：provider / lookup / context factory 按字符串 / ServiceLoader 加载 ----
# log4j-api 通过 ServiceLoader 找 org.apache.logging.log4j.spi.Provider，
# 插件（Lookup / Appender / LoggerContextFactory）也按类名加载。
# 整个 logging 包体积很小，整包 keep 换确定性。
-keep class org.apache.logging.log4j.** { *; }

# ---- log4j 的 StackLocator：CalApplication 里的 AndroidLoggerFix 会去 patch 它 ----
-keep class org.apache.logging.log4j.util.StackLocator { *; }

# ---- Guava 并发实现类：PartitionsP 触发 AbstractFuture 加载时会链接到它 ----
# 依据：细粒度收缩后 PartitionsP[5] 抛
# NoClassDefFoundError: com/google/common/util/concurrent/AbstractFutureState。
# AbstractFuture 被保留，但实现类被当成未引用删掉；保留 concurrent 包消除
# keepnames 与实际链接之间的缝隙（Guava 其他包仍允许收缩）。
-keep class com.google.common.util.concurrent.** { *; }

# ---- Jackson：Symja 的 GraphicsOptions 静态初始化会用它解析内置 JSON ----
# 依据：细粒度收缩后，F.<clinit> -> GraphicsOptions.<clinit> 抛
# ExceptionInInitializerError，根因在 Jackson 的 <clinit>（NPE）。
# Jackson 通过 ServiceLoader / 反射加载 Module、AnnotationIntrospector，
# 允许混淆会在类初始化阶段失败；整包 keep 是 218 函数审计的硬前提。
-keep class com.fasterxml.jackson.** { *; }

# ---- 不再整包 keep、交给 R8 可达性分析的包 ----
# edu.jas.**      Symja 的 Factor / PolynomialGCD / FactorInteger 等直接引用具体类；
# org.hipparchus.** Symja 的 Eigenvalues / SVD / Bessel / Erf 等直接引用具体类；
# com.google.guava / org.nanohttpd 同理。
# 这些包的实际使用路径由 symja-audit 的 218 函数审计覆盖。

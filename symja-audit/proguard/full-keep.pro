# ============================================================
# 冻结副本：v1.2.0-beta.9 的 android/app/proguard-rules.pro
#
# 只用于 symja-audit 的「整包 keep」体积基线，不参与 App 构建。
# 不要在这里加新规则：细粒度规则改 android/app/proguard-rules.pro，
# 那是 symja-audit 审计和 R8 构建共用的唯一事实来源。
# ============================================================

# ---- Android 上不存在的、被 log4j / Symja 引用的类 ----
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

# ---- log4j 反射加载 StackLocator，CalApplication 会去 patch 它 ----
-keep class org.apache.logging.log4j.util.StackLocator { *; }
-keep class org.matheclipse.core.basic.AndroidLoggerFix { *; }

# ---- log4j2-android 的 ContextFactory ----
-keep class com.celeral.android.logging.log4j.** { *; }
-keep class org.apache.logging.log4j.core.** { *; }
-keep class org.apache.logging.log4j.spi.** { *; }
-keep class org.apache.logging.log4j.message.** { *; }

# ---- Symja 本体：保守起见整体保留 ----
-keep class org.matheclipse.core.** { *; }
-keep class org.matheclipse.parser.** { *; }
-keep class org.matheclipse.external.** { *; }
-keep class edu.jas.** { *; }
-keep class org.hipparchus.** { *; }

# ---- apfloat：按 system property 里的类名字符串反射创建 ----
-keep class org.apfloat.** { *; }

# ---- log4j：provider / lookup / context factory 全部按字符串加载 ----
-keep class org.apache.logging.log4j.** { *; }

# 批次 52：Symja 已移除，只保留通用 dontwarn 与 SymEngine JNI keep。
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.imageio.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.management.**
-dontwarn org.osgi.framework.**
-dontwarn org.apache.lucene.**
-dontwarn javax.annotation.concurrent.**
-dontwarn edu.umd.cs.findbugs.annotations.**
-dontwarn java.rmi.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.xml.bind.**
-dontwarn android.**
-dontwarn dalvik.**

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions

# ---- SymEngine JNI ----
# JNI 按类名/方法名查找 Java_com_nonvioce_cal_engine_SymEngineNative_*；
# 被 R8 改名或裁掉后 native 方法会 UnsatisfiedLinkError。
-keep class com.nonvioce.cal.engine.SymEngineNative { *; }

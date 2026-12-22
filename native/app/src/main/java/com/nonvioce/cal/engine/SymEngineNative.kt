package com.nonvioce.cal.engine

/**
 * 批次 51：SymEngine JNI 探针入口。
 *
 * 目前只暴露 eval / diff / solve / latex 四个最小方法，用于验证「能编、能跑、多大」；
 * 业务路径（SymjaEngine 等）本轮不改。
 */
object SymEngineNative {
    init {
        try {
            System.loadLibrary("symengine_jni")
        } catch (_: UnsatisfiedLinkError) {
            // JVM 单测会先 System.load(host .so) 再触发本类初始化；Android 上库缺失会在调用时暴露。
        }
    }

    external fun nativeEval(expr: String): String

    external fun nativeDiff(expr: String, v: String): String

    external fun nativeSolve(expr: String, v: String): String

    external fun nativeLatex(expr: String): String
}

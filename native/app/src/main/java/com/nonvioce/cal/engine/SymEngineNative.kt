package com.nonvioce.cal.engine

/**
 * 批次 52：SymEngine JNI 入口。
 *
 * 所有方法都把 C++ 侧异常捕获成 `ERROR: ...` 字符串返回，绝不让进程崩。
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

    external fun nativeEvalf(expr: String, digits: Int): String

    external fun nativeSimplify(expr: String): String

    external fun nativeSubs(expr: String, v: String, replacement: String): String
}

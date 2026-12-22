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
            // JVM 单测：CI 由 build_symengine_host.sh 生成 host .so，自动加载，
            // 避免每个测试都手写 System.load。
            val candidates = listOf(
                "src/test/resources/native/linux-x86_64/libsymengine_jni.so",
                "app/src/test/resources/native/linux-x86_64/libsymengine_jni.so",
                "native/app/src/test/resources/native/linux-x86_64/libsymengine_jni.so",
            ).map { java.io.File(it) }
            val lib = candidates.firstOrNull { it.isFile }
            if (lib != null) {
                try {
                    System.load(lib.absolutePath)
                } catch (_: UnsatisfiedLinkError) {
                }
            }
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

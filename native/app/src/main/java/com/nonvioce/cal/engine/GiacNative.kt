package com.nonvioce.cal.engine

/**
 * 批次 59/60：Giac JNI 入口。
 *
 * 所有方法都把 C++ 侧异常捕获成 `ERROR: ...` 字符串返回，绝不让进程崩。
 * 调用必须经 SymjaEvalPool 的单线程 worker 串行进入（Giac 上下文非线程安全）。
 */
object GiacNative {
    init {
        try {
            System.loadLibrary("giac_jni")
        } catch (_: UnsatisfiedLinkError) {
            // JVM 单测：CI 由 build_giac_host.sh 生成 host .so，这里按常见路径兜底加载。
            val candidates = listOf(
                "src/test/resources/native/linux-x86_64/libgiac_jni.so",
                "app/src/test/resources/native/linux-x86_64/libgiac_jni.so",
                "native/app/src/test/resources/native/linux-x86_64/libgiac_jni.so",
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

    external fun nativeEvalf(expr: String, digits: Int): String

    external fun nativeLatex(expr: String): String

    external fun nativeClearVar(name: String): String

    external fun nativeReset()

    external fun nativeVariables(): String
}

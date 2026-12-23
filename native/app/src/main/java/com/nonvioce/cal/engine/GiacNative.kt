package com.nonvioce.cal.engine

/**
 * 批次 59：Giac JNI 入口（探针最小接口）。
 *
 * 所有方法都把 C++ 侧异常捕获成 `ERROR: ...` 字符串返回，绝不让进程崩。
 */
object GiacNative {
    init {
        try {
            System.loadLibrary("giac_jni")
        } catch (_: UnsatisfiedLinkError) {
            // JVM 单测：CI 由 build_giac_host.sh 生成 host .so，GiacProbeTest 会显式 System.load。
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

    external fun nativeLatex(expr: String): String
}

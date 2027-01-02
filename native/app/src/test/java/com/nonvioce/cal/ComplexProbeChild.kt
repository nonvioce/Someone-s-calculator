package com.nonvioce.cal

import com.nonvioce.cal.engine.GiacNative

/**
 * 复变函数 Giac 探针子进程入口。
 *
 * 每次只求一个表达式：父进程超时即强杀本进程，单个表达式卡死/吃内存不会拖垮整个 CI。
 * 参数：args[0] = host libgiac_jni.so 绝对路径；stdin = 待求值表达式；stdout = Giac 输出。
 */
object ComplexProbeChild {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.isEmpty()) {
            System.err.println("missing libgiac_jni.so path")
            kotlin.system.exitProcess(2)
        }
        System.load(args[0])
        val expr = System.`in`.bufferedReader().readText().trim()
        val out = try {
            GiacNative.nativeEval(expr)
        } catch (t: Throwable) {
            "EXCEPTION:${t.javaClass.simpleName}:${t.message}"
        }
        println(out)
        System.out.flush()
        kotlin.system.exitProcess(0)
    }
}

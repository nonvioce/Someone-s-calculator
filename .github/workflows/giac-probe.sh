#!/usr/bin/env bash
# 批次 88：直接用刚构建的宿主 libgiac_jni.so 跑一批 Giac 表达式（不经 Gradle、不需要 Dart golden）。
# 用法：bash .github/workflows/giac-probe.sh <libgiac_jni.so 绝对路径>
# 两组（控制组 / LTO 组）输出逐行 diff 即可判断「LTO 有没有把 Giac 算错」。
set -euo pipefail

SO="${1:?libgiac_jni.so 路径}"
test -f "${SO}"
WORK="$(mktemp -d)"
mkdir -p "${WORK}/src/com/nonvioce/cal/engine" "${WORK}/classes"

cat > "${WORK}/src/com/nonvioce/cal/engine/GiacNative.java" <<'JAVA'
package com.nonvioce.cal.engine;

// 方法名/签名必须与 native/app/src/main/cpp/giac_jni.cpp 的导出符号一致（实例方法）。
public class GiacNative {
    public native String nativeEval(String expr);
    public native String nativeEvalf(String expr, int digits);
    public native String nativeLatex(String expr);
    public native String nativeClearVar(String name);
    public native void nativeReset();
    public native String nativeVariables();
}
JAVA

cat > "${WORK}/src/Probe.java" <<'JAVA'
import com.nonvioce.cal.engine.GiacNative;

public class Probe {
    private static final String[] EVALS = {
        "1+1",
        "2^100",
        "factor(x^4-1)",
        "expand((x+1)^5)",
        "simplify((x^2-1)/(x-1))",
        "diff(sin(x)*x^2,x)",
        "diff(exp(x^2),x,2)",
        "integrate(x^2*exp(x),x)",
        "integrate(1/(1+x^2),x)",
        "integrate(x^2,x,0,3)",
        "solve(x^2-3*x+2=0,x)",
        "solve([x+y=3,x-y=1],[x,y])",
        "limit(sin(x)/x,x,0)",
        "sum(k^2,k,1,10)",
        "product(k,k,1,5)",
        "series(exp(x),x,0,5)",
        "det([[1,2],[3,4]])",
        "inv([[1,2],[3,4]])",
        "[1,2,3]+[4,5,6]",
        "gcd(12345,67890)",
        "isprime(97)",
        "nextprime(1000)",
        "binomial(10,3)",
        "perm(10,3)",
        "abs(-7)",
        "sqrt(2)",
        "surd(-8,3)",
        "log(100,10)",
        "exp(1)",
        "tan(pi/4)",
        "floor(-1.5)",
        "mod(17,5)",
        "quo(17,5)",
        "ifactor(360)",
        "conj(3+4*i)",
        "abs(3+4*i)",
        "re(3+4*i)",
        "im(3+4*i)",
        "normal((x+1)/(x^2-1))",
        "partfrac(1/(x^2-1),x)",
        "taylor(cos(x),x,0,6)",
        "lcm(12,18)",
        "sign(-3)",
        "max(3,7)",
        "min(3,7)",
        "round(2.5)",
        "trunc(-2.7)",
    };

    private static final String[] EVALFS = {
        "pi",
        "sqrt(2)",
        "exp(1)",
        "sin(1)",
        "1/3",
    };

    private static final String[] LATEXS = {
        "integrate(x^2,x)",
        "sqrt(x)/(1+x)",
        "x^2/(x+1)",
    };

    private static String eval(GiacNative g, String expr) {
        try {
            return g.nativeEval(expr);
        } catch (Throwable t) {
            return "EXCEPTION: " + t;
        }
    }

    public static void main(String[] args) {
        System.load(args[0]);
        GiacNative g = new GiacNative();
        for (String e : EVALS) {
            System.out.println("eval | " + e + " => " + eval(g, e));
        }
        for (String e : EVALFS) {
            String r;
            try {
                r = g.nativeEvalf(e, 30);
            } catch (Throwable t) {
                r = "EXCEPTION: " + t;
            }
            System.out.println("evalf30 | " + e + " => " + r);
        }
        for (String e : LATEXS) {
            String r;
            try {
                r = g.nativeLatex(e);
            } catch (Throwable t) {
                r = "EXCEPTION: " + t;
            }
            System.out.println("latex | " + e + " => " + r);
        }
        // 会话：赋值 / 函数定义 / 变量列表 / 清除
        System.out.println("session | a := 42 => " + eval(g, "a := 42"));
        System.out.println("session | a+1 => " + eval(g, "a+1"));
        System.out.println("session | f(x) := x^2 => " + eval(g, "f(x) := x^2"));
        System.out.println("session | f(7) => " + eval(g, "f(7)"));
        String vars;
        try {
            vars = g.nativeVariables();
        } catch (Throwable t) {
            vars = "EXCEPTION: " + t;
        }
        System.out.println("session | variables => " + vars.replace("\n", " ; "));
        System.out.println("session | clearVar(a) => " + eval(g, "purge(a)"));
        System.out.println("session | a => " + eval(g, "a"));
        System.out.println("session | reset");
        try {
            g.nativeReset();
        } catch (Throwable t) {
            System.out.println("session | reset EXCEPTION: " + t);
        }
        System.out.println("session | after-reset f(7) => " + eval(g, "f(7)"));
        System.out.println("DONE");
    }
}
JAVA

javac -d "${WORK}/classes" "${WORK}/src/com/nonvioce/cal/engine/GiacNative.java" "${WORK}/src/Probe.java"
java -cp "${WORK}/classes" Probe "${SO}"

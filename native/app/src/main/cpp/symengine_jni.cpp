// 批次 51：SymEngine 最小 JNI 胶水（探针）。
// Java 侧类：com.nonvioce.cal.engine.SymEngineNative
// 方法名必须与 Kotlin 侧 external fun 一一对应（JNI 按名查找）。
#include <jni.h>

#include <exception>
#include <string>

#include <symengine/basic.h>
#include <symengine/derivative.h>
#include <symengine/parser.h>
#include <symengine/printers.h>
#include <symengine/solve.h>
#include <symengine/symbol.h>

namespace
{

std::string from_jstring(JNIEnv *env, jstring value)
{
    if (value == nullptr) {
        return std::string();
    }
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return std::string();
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

jstring to_jstring(JNIEnv *env, const std::string &value)
{
    return env->NewStringUTF(value.c_str());
}

std::string eval_impl(const std::string &expr)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    return SymEngine::str(*parsed);
}

std::string diff_impl(const std::string &expr, const std::string &var)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    SymEngine::RCP<const SymEngine::Symbol> symbol = SymEngine::symbol(var);
    SymEngine::RCP<const SymEngine::Basic> result = SymEngine::diff(parsed, symbol);
    return SymEngine::str(*result);
}

std::string solve_impl(const std::string &expr, const std::string &var)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    SymEngine::RCP<const SymEngine::Symbol> symbol = SymEngine::symbol(var);
    SymEngine::RCP<const SymEngine::Set> solutions = SymEngine::solve(parsed, symbol);
    return SymEngine::str(*solutions);
}

std::string latex_impl(const std::string &expr)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    return SymEngine::latex(*parsed);
}

template <typename Fn>
jstring guarded(JNIEnv *env, Fn fn)
{
    try {
        return to_jstring(env, fn());
    } catch (const std::exception &e) {
        return to_jstring(env, std::string("ERROR: ") + e.what());
    } catch (...) {
        return to_jstring(env, "ERROR: unknown exception");
    }
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeEval(JNIEnv *env, jobject,
                                                         jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return eval_impl(input); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeDiff(JNIEnv *env, jobject,
                                                         jstring expr,
                                                         jstring var)
{
    const std::string input = from_jstring(env, expr);
    const std::string variable = from_jstring(env, var);
    return guarded(env, [&]() { return diff_impl(input, variable); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeSolve(JNIEnv *env, jobject,
                                                          jstring expr,
                                                          jstring var)
{
    const std::string input = from_jstring(env, expr);
    const std::string variable = from_jstring(env, var);
    return guarded(env, [&]() { return solve_impl(input, variable); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeLatex(JNIEnv *env, jobject,
                                                          jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return latex_impl(input); });
}

// 批次 52：SymEngine JNI 胶水。
// Java 侧类：com.nonvioce.cal.engine.SymEngineNative
// 方法名必须与 Kotlin 侧 external fun 一一对应（JNI 按名查找）。
#include <jni.h>

#include <cmath>
#include <exception>
#include <iomanip>
#include <sstream>
#include <string>

#include <symengine/basic.h>
#include <symengine/derivative.h>
#include <symengine/eval_double.h>
#include <symengine/parser.h>
#include <symengine/printers.h>
#include <symengine/simplify.h>
#include <symengine/solve.h>
#include <symengine/subs.h>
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

std::string evalf_impl(const std::string &expr, int /*digits*/)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    double value = SymEngine::eval_double(*parsed);
    if (!std::isfinite(value)) {
        return "ERROR: 结果不是有限实数";
    }
    std::ostringstream out;
    out << std::setprecision(17) << value;
    return out.str();
}

std::string simplify_impl(const std::string &expr)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    SymEngine::RCP<const SymEngine::Basic> result = SymEngine::simplify(parsed);
    return SymEngine::str(*result);
}

std::string subs_impl(const std::string &expr, const std::string &var,
                      const std::string &replacement)
{
    SymEngine::RCP<const SymEngine::Basic> parsed = SymEngine::parse(expr);
    SymEngine::RCP<const SymEngine::Symbol> symbol = SymEngine::symbol(var);
    SymEngine::RCP<const SymEngine::Basic> repl = SymEngine::parse(replacement);
    SymEngine::map_basic_basic subs;
    subs[symbol] = repl;
    SymEngine::RCP<const SymEngine::Basic> result = parsed->subs(subs);
    return SymEngine::str(*result);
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

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeEvalf(JNIEnv *env, jobject,
                                                          jstring expr,
                                                          jint digits)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return evalf_impl(input, static_cast<int>(digits)); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeSimplify(JNIEnv *env, jobject,
                                                             jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return simplify_impl(input); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_SymEngineNative_nativeSubs(JNIEnv *env, jobject,
                                                         jstring expr,
                                                         jstring var,
                                                         jstring replacement)
{
    const std::string input = from_jstring(env, expr);
    const std::string variable = from_jstring(env, var);
    const std::string repl = from_jstring(env, replacement);
    return guarded(env, [&]() { return subs_impl(input, variable, repl); });
}

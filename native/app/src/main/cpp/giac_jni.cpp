// 批次 59：Giac JNI 胶水（探针最小接口）。
// Java 侧类：com.nonvioce.cal.engine.GiacNative
// 方法名必须与 Kotlin 侧 external fun 一一对应（JNI 按名查找）。
#include <jni.h>

#include <exception>
#include <string>

#include "giac.h"

namespace
{

std::string from_jstring(JNIEnv *env, jstring value)
{
    if (value == nullptr)
    {
        return std::string();
    }
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr)
    {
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

giac::gen eval_to_gen(const std::string &expr, giac::context &ct)
{
    giac::gen parsed(expr, &ct);
    return giac::eval(parsed, 1, &ct);
}

std::string eval_impl(const std::string &expr)
{
    giac::context ct;
    giac::gen result = eval_to_gen(expr, ct);
    return result.print(&ct);
}

std::string latex_impl(const std::string &expr)
{
    giac::context ct;
    giac::gen result = eval_to_gen(expr, ct);
    return giac::gen2tex(result, &ct);
}

template <typename Fn>
jstring guarded(JNIEnv *env, Fn fn)
{
    try
    {
        return to_jstring(env, fn());
    }
    catch (const std::exception &e)
    {
        return to_jstring(env, std::string("ERROR: ") + e.what());
    }
    catch (...)
    {
        return to_jstring(env, "ERROR: unknown exception");
    }
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeEval(JNIEnv *env, jobject,
                                                   jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return eval_impl(input); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeLatex(JNIEnv *env, jobject,
                                                    jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return latex_impl(input); });
}

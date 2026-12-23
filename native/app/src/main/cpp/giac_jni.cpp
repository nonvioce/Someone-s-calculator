// 批次 60：Giac JNI 胶水（主计算 / 控制台 / 工具共享单一持久上下文）。
// Java 侧类：com.nonvioce.cal.engine.GiacNative
// 方法名必须与 Kotlin 侧 external fun 一一对应（JNI 按名查找）。
// 所有 native 方法只由 SymjaEvalPool 的单线程 worker 调用，上下文无需加锁。
#include <jni.h>

#include <algorithm>
#include <cstring>
#include <exception>
#include <string>
#include <vector>

#include "giac.h"

namespace
{

// 持久上下文：变量赋值（a := 42）、函数定义（f(x) := x^2）跨调用保留。
giac::context *g_ctx = nullptr;

giac::context &active_context()
{
    if (g_ctx == nullptr)
    {
        g_ctx = new giac::context();
        // 关闭 Python 兼容模式，保持 Giac 默认（i 为虚数单位、e 为 exp(1)、log 为自然对数）。
        giac::xcas_mode(0, g_ctx);
        giac::python_compat(false, g_ctx);
    }
    return *g_ctx;
}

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
    giac::context &ct = active_context();
    giac::gen result = eval_to_gen(expr, ct);
    return result.print(&ct);
}

std::string evalf_impl(const std::string &expr, int digits)
{
    giac::context &ct = active_context();
    if (digits < 1)
    {
        digits = 1;
    }
    if (digits > 100)
    {
        digits = 100;
    }
    std::string wrapped = "evalf(" + expr + ", " + std::to_string(digits) + ")";
    giac::gen parsed(wrapped, &ct);
    giac::gen result = giac::eval(parsed, 1, &ct);
    return result.print(&ct);
}

std::string latex_impl(const std::string &expr)
{
    giac::context &ct = active_context();
    giac::gen result = eval_to_gen(expr, ct);
    return giac::gen2tex(result, &ct);
}

std::string clear_var_impl(const std::string &name)
{
    giac::context &ct = active_context();
    // purge(name) 移除变量/函数定义；用字符串拼接保证 name 是符号而非求值。
    std::string wrapped = "purge(" + name + ")";
    giac::gen parsed(wrapped, &ct);
    giac::gen result = giac::eval(parsed, 1, &ct);
    return result.print(&ct);
}

std::string variables_impl()
{
    giac::context &ct = active_context();
    if (ct.tabptr == nullptr)
    {
        return std::string();
    }
    std::vector<std::string> lines;
    for (const auto &entry : *ct.tabptr)
    {
        if (entry.first == nullptr)
        {
            continue;
        }
        std::string name(entry.first);
        if (name.empty() || name[0] == '_' || name[0] == '$')
        {
            continue;
        }
        try
        {
            std::string value = entry.second.print(&ct);
            if (value.empty() || value == name)
            {
                continue;
            }
            lines.push_back(name + " = " + value);
        }
        catch (...)
        {
            // 单个符号打印失败不影响列表其余项。
        }
    }
    std::sort(lines.begin(), lines.end());
    std::string out;
    for (const auto &line : lines)
    {
        if (!out.empty())
        {
            out += "\n";
        }
        out += line;
    }
    return out;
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
Java_com_nonvioce_cal_engine_GiacNative_nativeEvalf(JNIEnv *env, jobject,
                                                    jstring expr, jint digits)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return evalf_impl(input, static_cast<int>(digits)); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeLatex(JNIEnv *env, jobject,
                                                    jstring expr)
{
    const std::string input = from_jstring(env, expr);
    return guarded(env, [&]() { return latex_impl(input); });
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeClearVar(JNIEnv *env, jobject,
                                                       jstring name)
{
    const std::string input = from_jstring(env, name);
    return guarded(env, [&]() { return clear_var_impl(input); });
}

extern "C" JNIEXPORT void JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeReset(JNIEnv *, jobject)
{
    try
    {
        delete g_ctx;
    }
    catch (...)
    {
    }
    g_ctx = nullptr;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nonvioce_cal_engine_GiacNative_nativeVariables(JNIEnv *env, jobject)
{
    return guarded(env, []() { return variables_impl(); });
}

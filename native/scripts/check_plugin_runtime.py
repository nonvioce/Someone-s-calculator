#!/usr/bin/env python3
"""校验 release APK 的 dex 里仍保留插件运行时依赖的原类名（批次 75）。

宿主 release 开启 R8 + -repackageclasses 'x' 会把未 keep 的 kotlin.* / material 类
改成 x.*。插件 dex 是按原名引用这些类的，所以打 tag 前必须确认 APK 里存在下列 descriptor。
用法：python3 -I native/scripts/check_plugin_runtime.py <apk>   # 传 - 从 stdin 读
"""
import io
import struct
import sys
import zipfile

# 来自 plugin-math-tools-v1.1.0/math-tools-1.1.0.zip 的 classes.dex 的非 android/java
# （v1.1.0 仅新增 PluginHost.createFormulaView 调用，不新增外部类；v1.0.0 清单沿用）
# 外部引用（kotlin stdlib + Material + :plugin-api）。插件 zip 更新时同步维护。
REQUIRED = [
    # kotlin stdlib（34）
    "kotlin/Metadata",
    "kotlin/NoWhenBranchMatchedException",
    "kotlin/Pair",
    "kotlin/Result",
    "kotlin/Result$Companion",
    "kotlin/ResultKt",
    "kotlin/Triple",
    "kotlin/TuplesKt",
    "kotlin/Unit",
    "kotlin/collections/ArraysKt",
    "kotlin/collections/CollectionsKt",
    "kotlin/collections/IntIterator",
    "kotlin/collections/MapsKt",
    "kotlin/collections/SetsKt",
    "kotlin/comparisons/ComparisonsKt",
    "kotlin/enums/EnumEntries",
    "kotlin/enums/EnumEntriesKt",
    "kotlin/jvm/functions/Function0",
    "kotlin/jvm/functions/Function1",
    "kotlin/jvm/functions/Function2",
    "kotlin/jvm/internal/DefaultConstructorMarker",
    "kotlin/jvm/internal/FunctionReferenceImpl",
    "kotlin/jvm/internal/Intrinsics",
    "kotlin/jvm/internal/Intrinsics$Kotlin",
    "kotlin/jvm/internal/Ref$DoubleRef",
    "kotlin/jvm/internal/Ref$ObjectRef",
    "kotlin/jvm/internal/StringCompanionObject",
    "kotlin/math/MathKt",
    "kotlin/ranges/IntRange",
    "kotlin/ranges/RangesKt",
    "kotlin/text/MatchResult",
    "kotlin/text/Regex",
    "kotlin/text/Regex$Companion",
    "kotlin/text/StringsKt",
    # Material（官方插件 compileOnly 引用）
    "com/google/android/material/R$attr",
    "com/google/android/material/button/MaterialButton",
    "com/google/android/material/color/MaterialColors",
    "com/google/android/material/materialswitch/MaterialSwitch",
    "com/google/android/material/slider/BaseOnChangeListener",
    "com/google/android/material/slider/RangeSlider",
    "com/google/android/material/slider/RangeSlider$OnChangeListener",
    # :plugin-api（宿主与插件二进制契约；PluginToolPage/ConsoleCommand 一并检查）
    "com/nonvioce/cal/plugin/PluginEntry",
    "com/nonvioce/cal/plugin/PluginHost",
    "com/nonvioce/cal/plugin/PluginToolPage",
    "com/nonvioce/cal/plugin/PluginConsoleCommand",
    # 批次 86（API 3）：主题插件 eink-theme 引用 PluginTheme / ThemePalette
    "com/nonvioce/cal/plugin/PluginTheme",
    "com/nonvioce/cal/plugin/ThemePalette",
]


def dex_types(data: bytes):
    if data[:4] != b"dex\n":
        return []
    u32 = lambda off: struct.unpack_from("<I", data, off)[0]
    string_ids_size, string_ids_off = u32(56), u32(60)
    type_ids_size, type_ids_off = u32(64), u32(68)

    def string_at(idx: int) -> str:
        off = u32(string_ids_off + 4 * idx)
        # skip uleb128 utf16_size
        while data[off] & 0x80:
            off += 1
        off += 1
        end = data.index(b"\x00", off)
        return data[off:end].decode("utf-8", "replace")

    out = set()
    for i in range(type_ids_size):
        desc = string_at(u32(type_ids_off + 4 * i))
        if desc.startswith("L") and desc.endswith(";"):
            out.add(desc[1:-1])
    return out


def main() -> int:
    if len(sys.argv) != 2:
        print("用法: check_plugin_runtime.py <apk|->", file=sys.stderr)
        return 2
    raw = sys.stdin.buffer.read() if sys.argv[1] == "-" else open(sys.argv[1], "rb").read()
    with zipfile.ZipFile(io.BytesIO(raw)) as zf:
        dex_names = sorted(n for n in zf.namelist() if n.startswith("classes") and n.endswith(".dex"))
        present = set()
        for name in dex_names:
            present |= dex_types(zf.read(name))
    missing = [name for name in REQUIRED if name not in present]
    print(f"plugin_runtime_check: dex={len(dex_names)} types={len(present)} "
          f"required={len(REQUIRED)} missing={len(missing)}")
    if missing:
        for name in missing:
            print(f"  MISSING L{name};")
        print("::error::R8 重打包/裁剪了插件运行时类；检查 native/app/proguard-rules.pro 批次 75 keep 规则"
              "（-repackageclasses 'x' 不能作用于 kotlin.** / com.google.android.material.**）")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

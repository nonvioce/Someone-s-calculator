from pathlib import Path
p=Path('README.md')
s=p.read_text()
def rep(old,new):
    global s
    assert old in s, old[:60]
    s=s.replace(old,new)
rep('''一个运行在 Android 上的**符号计算计算器**。界面用 Flutter/Dart 编写，真正的数学运算交给
Java 侧的 [Symja](https://github.com/axkr/symja_android_library) 计算机代数系统。
输入不是一串文本，而是一棵**结构化表达式树** —— 因此分数能竖排、指数能上标、
积分与求和的上下限能各就各位，公式看起来像手写的一样。''','''一个运行在 Android 上的**符号计算计算器**。当前版本是 [`native/`](native/) 下的
**纯 Android 原生（Kotlin）**实现，数学运算交给通过 JNI 集成的
**Giac 1.2.4**（`e6a23b0`）计算机代数系统；输入与显示均为 Giac 语法
（小写函数名 + 圆括号调用 + `=` 方程 + `:=` 赋值）。
输入不是一串文本，而是一棵**结构化表达式树** —— 因此分数能竖排、指数能上标、
积分与求和的上下限能各就各位，公式看起来像手写的一样。''')
rep('''开发过程中的工程决策（结构化节点树 + 槽、TeX 式基线排版、Symja 单线程串行求值、
不对 Symja 开 R8 混淆等）都以注释形式留在源码里，便于后续维护者理解「为什么这么写」。''','''开发过程中的工程决策（结构化节点树 + 槽、TeX 式基线排版、Giac JNI 单线程串行求值、
R8 保留插件运行时类名等）都以注释形式留在源码里，便于后续维护者理解「为什么这么写」。''')
rep('''- **自然书写显示**：`D[y, x]` 显示为 `dy/dx`，`Integrate[f, x]` 显示为 `∫ f dx`，
  `Sqrt[x]` 显示为根号，`Abs[x]` 显示为 `|x|`。排版按基线对齐（借鉴 TeX 引擎的模型），
  指数与底数的间距按 TeX 的 superscript 规则计算。
- **光标与选区**：`←` `→` 按阅读顺序在所有槽之间移动光标；点击节点左/右半边定位，
  长按选中一段后可复制/剪切/粘贴，剪贴板内容按 Symja 语法解析回节点树。
- **200+ 函数面板**：可按函数名或中文说明检索 Symja 函数；常量单独可点。
- **精确 / 近似** 一键切换（精确模式下 `1/3` 就是 `1/3`）；输入后防抖实时预览，
  `✓` 正式求值并更新 `%` / `ANS`；结果用 LaTeX 渲染，点一下即可复制。
- 完整按键：`Σ ∏ d/dx ∫ lim solve nsolve √ |x|`、三角/反三角/对数、组合数/排列数、
  变量 `x y a t n`、数字键盘、括号、`i`（虚数单位）、`e` / `π`、`^`、逗号、矩阵花括号、
  赋值 `=` / `==`、代入 `/. x -> `、退格、清空。''','''- **自然书写显示**：`diff(f, x)` 显示为 `df/dx`，`integrate(f, x)` 显示为 `∫ f dx`，
  `sqrt(x)` 显示为根号，`abs(x)` 显示为 `|x|`。排版按基线对齐（借鉴 TeX 引擎的模型），
  指数与底数的间距按 TeX 的 superscript 规则计算。
- **光标与选区**：`←` `→` 按阅读顺序在所有槽之间移动光标；点击节点左/右半边定位，
  长按选中一段后可复制/剪切/粘贴，剪贴板内容按 Giac 语法解析回节点树。
- **函数面板**：123 个 Giac 函数 + 4 个常量（`pi`/`e`/`i`/`infinity`），可按函数名或中文说明检索；
  常量单独可点；函数面板与函数键均经 `FunctionAuditTest` 在 host Giac 上逐项实测。
- **精确 / 近似** 一键切换（精确模式下 `1/3` 就是 `1/3`）；输入后防抖实时预览，
  `✓` 正式求值并更新 `ans`；结果用 LaTeX 渲染，点一下即可复制。
- 完整按键：`solve`、`dx`（长按 `∫`）、`Σ`（长按 `Π`）、`lim`、`√`（长按 `surd`）、
  三角/反三角/对数、组合数 `C`（长按排列数 `P`）、变量 `x y z` / `n s t`、
  数字键盘、括号与花括号（Giac 列表/矩阵 `[...]`）、`i`、`e` / `π`、`∞`、
  `^`、逗号、赋值 `:=`（长按 `purge`）、`=`、`ans`、退格、清空。''')
rep('''- 本地命令：`help`、`cls`/`clear`、`reset`、`history`、`vars`、`mcp`、`settings`、`plot`、`N`。
- 结果以 LaTeX 渲染，历史与变量定义持久化到本地文件。''','''- 本地命令：`help`、`cls`/`clear`、`reset`、`history`、`vars`、`del`、`approx`、`settings`、`plot`。
- 表达式一律按 Giac 语法求值（`solve(x^2-1=0, x)`、`a := 42`、`ans`、`plot ans`）。''')
rep('''所有计算统一走 Symja，不在 Dart 侧另写一套数学实现。''','''工具页求值统一走宿主 Giac 引擎（`GiacCore` / JNI）。''')
rep('''| 层 | 内容 |
| --- | --- |
| UI / 输入 | Flutter（Dart），`lib/expr_node.dart` 定义节点树与编辑操作，`lib/expr_editor.dart` + `lib/math_layout.dart` 做 2D 数学排版 |
| 求值 | `lib/symja.dart` 经 `MethodChannel` 调用 Android 原生 `SymjaBridge.kt`；Symja 的 `EvalEngine` 非线程安全，所有求值在**同一条专用线程串行**执行 |
| 绘图 | Dart 侧采样 + `fl_chart` 绘制；函数值由 Symja 批量采样返回 |
| 服务 | `McpService.java` / `McpServer.java`（nanohttpd 内嵌 HTTP，前台服务） |
| 结果渲染 | `flutter_math_fork`（KaTeX 风格的纯 Dart TeX 渲染） |''','''| 层 | 内容 |
| --- | --- |
| UI / 输入 | Android native（Kotlin，`native/app`），自绘键面 + `ExprDoc` 结构化表达式树 + `MathLayout` 2D 排版 |
| 求值 | `native/` 内 Kotlin `GiacCore` / `SymjaEngine` 经 JNI 调用 Giac 1.2.4（`native/app/src/main/cpp/giac_jni.cpp` + 预编译 `libgiac_jni.so`），单线程 worker 串行进入 |
| 绘图 | Kotlin `PlotSampler` 走 Giac `evalf` 逐点采样 + 自绘 `PlotView` |
| 插件 | 插件 API（`native/plugin-api`）+ 高中数学工具插件（`native/plugin-math-tools`，`InMemoryDexClassLoader` 加载） |
| 结果渲染 | 自绘 TeX 排版（`ui/TexView.kt` / `parity/MathLayout.kt`） |

> **历史代码**：仓库根的 `lib/` / `parity/` 是已弃用的 Flutter 版逻辑，仅作为 `ParityGoldenTest`
> 的 Dart golden 生成源保留；`native/` 不再依赖 Flutter 或 Symja。''')
rep('''环境要求：

- Flutter SDK（Dart `^3.13.5`，见 `pubspec.yaml` environment）
- Android SDK，`minSdk 24`，Java 17，Gradle（Kotlin DSL）
- 需要 `coreLibraryDesugaring`（Symja 用到 `java.time`）

```bash
flutter pub get
flutter build apk --release --split-per-abi
```

产物在 `build/app/outputs/flutter-apk/`，其中 `app-arm64-v8a-release.apk` 为 arm64 版。

**签名**：发布签名需要自己创建 `android/key.properties`（指向你的 `key.jks`）；
该文件与密钥库**不随源码分发**（见 `.gitignore`）。没有它们时 release 构建会退回调试签名，
依然可以正常编译。`android/local.properties` 由 Flutter/本机环境生成，也不入库；
可参考 `android/local.properties.example` 自行填写本机 SDK 路径。

> 注意：不要对 Symja 开启 R8 混淆 —— 它大量使用类名字符串做反射，混淆后静态初始化会失败。
> 详见 `android/app/build.gradle.kts` 里的注释。

测试：

```bash
flutter analyze
flutter test
```''','''环境要求（构建只在 GitHub Actions 执行，本地无需编译）：

- JDK 17 / 21、Android SDK（platform 36 + build-tools 35）、Gradle 9.5、NDK 27（交叉编译 Giac arm64）
- Dart `3.13.5`（仅 `parity/` 生成 golden 用）

```bash
# golden（唯一实现源在仓库根 lib/）
cd parity && dart pub get && dart run bin/generate_golden.dart
# 原生编译 + 单测（CI 里执行）
gradle -p native :app:testDebugUnitTest :app:assembleDebug
gradle -p native :app:assembleRelease
```

产物在 `native/app/build/outputs/apk/`；详见 [`native/README.md`](native/README.md) 与
[`native/docs/PROGRESS.md`](native/docs/PROGRESS.md)。''')
rep('''### Dart / Flutter（`pubspec.yaml`）

| 项目 | 版本 | 许可证 |
| --- | --- | --- |
| Flutter SDK | — | BSD-3-Clause |
| `flutter_math_fork` | ^0.7.4 | Apache-2.0 |
| `provider` | ^6.1.5+1 | MIT |
| `path_provider` | ^2.1.6 | BSD-3-Clause |
| `fl_chart` | ^1.2.0 | MIT |
| `cupertino_icons` | ^1.0.8 | MIT |
| `meta` | ^1.19.0 | BSD-3-Clause |
| `flutter_lints`（dev） | ^6.0.0 | BSD-3-Clause |

### Android 原生（`android/app/build.gradle.kts`）

| 项目 | 版本 | 许可证 |
| --- | --- | --- |
| **Symja**：`org.matheclipse:matheclipse-core`（及其传递依赖 `matheclipse-parser`、`matheclipse-external`） | 3.2.0 | **LGPL-3.0** |
| `com.google.guava:guava`（android 变体） | 33.5.0-android | Apache-2.0 |
| `com.celeral:log4j2-android` | 1.0.0 | Apache-2.0 |
| `org.nanohttpd:nanohttpd` | 2.3.1 | BSD-3-Clause |
| `com.android.tools:desugar_jdk_libs` | 2.1.5 | Apache-2.0 |

Symja 传递引入的第三方库（Hipparchus、apfloat、LogicNG、Choco-solver、fastutil、
univocity-parsers、JAS 等）许可证见 [Symja 官方说明](https://github.com/axkr/symja_android_library#license)。
完整的第三方声明见 [`NOTICE.md`](NOTICE.md)。''','''### Android 原生（`native/`）

| 项目 | 版本 | 许可证 |
| --- | --- | --- |
| **Giac**（JNI 链接，`e6a23b0`） | 1.2.4 | **GPL-3.0**（见 `LICENSES/GPL-3.0.txt`） |
| GMP / MPFR（Giac 上游预编译静态库） | 随 Giac 上游 | LGPL-3.0 / GPL |
| AndroidX / Material Components | 随 Gradle 依赖 | Apache-2.0 |
| Kotlin stdlib | 随 Gradle 依赖 | Apache-2.0 |

### 历史 Flutter 版依赖（已弃用，仅 `parity/` golden 使用）

`lib/` 与 `parity/` 保留 Dart `^3.13.5` 与若干纯 Dart 包（`fl_chart`、`flutter_math_fork` 等），
不再进入 APK；完整列表见 `pubspec.yaml`。Symja 已从 native 版依赖中移除。''')
rep('''但请注意：本项目链接了 **LGPL-3.0** 的 Symja（matheclipse-core / parser / external）。
Symja 整个上游项目是 GPL-3.0，但 GPL-only 的 `matheclipse-gpl` 等模块**不在本项目的依赖图中**
（已核对 Maven POM）。按 LGPLv3 第 4 节「Combined Work」分发时，需履行以下义务：

1. 显著声明使用了该 LGPL 库、且该库受 LGPL-3.0 约束 —— 见 [`NOTICE.md`](NOTICE.md)；
2. 随附 GPL-3.0 与 LGPL-3.0 许可证全文 —— 见 [`LICENSES/`](LICENSES/)；
3. 运行时版权声明中列出该库并指向上述许可证文本；
4. 提供完整源码与构建配置，使用户能用修改后的库重新链接生成本应用（Android 为静态打包，
   适用 LGPLv3 §4d0）；开源本仓库即满足此项；
5. 不得限制对该库部分的修改及为调试此类修改而进行的逆向工程。

MIT 只约束本项目自己的代码；上述 LGPL 义务与 MIT 并存，不会因选择 MIT 而消失。''','''但请注意：native 版链接了 **GPL-3.0** 的 Giac（1.2.4 / `e6a23b0`）及其 GMP/MPFR 依赖；
GPL-3.0 全文见 [`LICENSES/GPL-3.0.txt`](LICENSES/GPL-3.0.txt)。按 GPL-3.0 分发时需提供完整
对应源码与构建脚本（本仓库 + `native/scripts/build_giac_*.sh` 引用的 Giac 上游提交即满足），
并随附许可证与声明（[`NOTICE.md`](NOTICE.md) / [`LICENSES/`](LICENSES/)）。
历史 Flutter 版的 Symja（LGPL-3.0）依赖声明仍保留在 [`NOTICE.md`](NOTICE.md) 中供归档参考。

MIT 只约束本项目自己的代码；上述 GPL 义务与 MIT 并存，不会因选择 MIT 而消失。''')
p.write_text(s)

p=Path('native/README.md')
s=p.read_text()
s=s.replace('''  - `SymjaEngine.kt` —— Symja 直连（单线程串行）''','''  - `SymjaEngine.kt` / `engine/GiacCore.kt` —— Giac 引擎门面 + JNI（1.2.4，单线程串行）''')
s=s.replace('''分支：`rewrite/android-native`。本目录是独立的 Gradle 工程，**不影响**仓库根的 Flutter 工程。''','''分支：`engine/giac`（Android native + Giac 1.2.4 JNI）。本目录是独立的 Gradle 工程，**不影响**仓库根已弃用的 Flutter 工程（`lib/` 仅作 parity golden 源保留）。''')
p.write_text(s)
print('ok')

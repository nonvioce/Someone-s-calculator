# Someone's Calculator（某人的计算器 2）

一个运行在 Android 上的**符号计算计算器**。当前版本是 [`native/`](native/) 下的
**纯 Android 原生（Kotlin）**实现，数学运算交给通过 JNI 集成的
**Giac 1.2.4**（`e6a23b0`）计算机代数系统；输入与显示均为 Giac 语法
（小写函数名 + 圆括号调用 + `=` 方程 + `:=` 赋值）。
输入不是一串文本，而是一棵**结构化表达式树** —— 因此分数能竖排、指数能上标、
积分与求和的上下限能各就各位，公式看起来像手写的一样。

> 仓库：<https://github.com/nonvioce/Someone-s-calculator>

> **版本说明**：Flutter 版止于 `flutter-final-1.2.0-beta.10`（v1.2.0-beta.10），已弃用、不再打包；
> 后续版本为 [`native/`](native/) 下的纯 Android 原生实现，`v*` 标签发布的是 native 版 APK。
>
> **Symja 归档**：旧 Symja 后端（最后版本 1.2.5 / versionCode 2028）已于 2026-12-24 归档，
> 见 tag / branch `archive/symja-1.2.5`；现在主线是 Giac 引擎（见 [`native/docs/ARCHIVE.md`](native/docs/ARCHIVE.md)）。

---

## 由 AI 开发

本项目的代码、测试、排版算法与文档**主要由 AI 辅助生成**：从需求拆解、编码、调试到验证
均由 AI 完成，最终由仓库维护者审阅、组织构建与发布。

开发过程中的工程决策（结构化节点树 + 槽、TeX 式基线排版、Giac JNI 单线程串行求值、
R8 保留插件运行时类名等）都以注释形式留在源码里，便于后续维护者理解「为什么这么写」。

---

## 功能

### 计算器（默认界面）
- **结构化 2D 输入**：分数 `a/b` 竖排、幂 `x^n` 上标、根号折线、括号/花括号自动成对、
  `∫ / ∑ / ∏ / lim` 的上下限各占独立槽位。
- **自然书写显示**：`diff(f, x)` 显示为 `df/dx`，`integrate(f, x)` 显示为 `∫ f dx`，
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
  `^`、逗号、赋值 `:=`（长按 `purge`）、`=`、`ans`、退格、清空。

### 控制台（REPL）
- 纯文本长表达式输入、历史记录（上下翻）、变量列表、会话定义导入/导出。
- 本地命令：`help`、`cls`/`clear`、`reset`、`history`、`vars`、`del`、`approx`、`settings`。
  绘图命令已移出宿主控制台，绘图功能只随「高中数学工具」插件提供。
- 表达式一律按 Giac 语法求值（`solve(x^2-1=0, x)`、`a := 42`、`ans`）。

### 工具页（18 个工具，可搜索、支持拼音首字母）
二项分布、超几何分布、卡方检验、混合方差、卷积分布列、分组分配、直方图统计、
统计图表绘制、线性回归、二分法求根、函数图像绘制、参数方程绘图、圆的方程、
错位相减法、n 边形染色、对称变换、三点法向量计算、线性回归等。
工具页由「高中数学工具」插件提供，求值统一走宿主 Giac 引擎（`GiacCore` / JNI）。
函数图像 / 参数方程绘图按批采样（一次 `evalf([...])` 最多 128 个点），2000 点从 2000 次调用降到 16 次；
解析失败自动退化为逐点求值，工具内部辅助函数用完即 `purge`，不留在用户会话里。

### 其他
- **MCP 服务器（插件）**：由官方插件「MCP 服务器」（`native/plugin-mcp-server`，id=`mcp-server`，
  插件 API 3）提供：在「插件工具 → MCP 服务器」启停本地 HTTP 服务（MCP Streamable HTTP，
  默认端口 8734，`POST /mcp`），向 AI 客户端暴露 `evaluate`、`differentiate`、`integrate`、
  `solve`、`simplify`、`numeric` 六个只读 / 求值工具与 `history://recent` 资源（Giac 语法）；
  App 本体不含内置 MCP 服务器；纯插件没有前台服务，App 进程被系统回收后服务会中断。
  **安全口径**：默认只监听本机回环 `127.0.0.1`，每次启动生成随机访问令牌，
  所有 `/mcp` 与控制请求都要带 `Authorization: Bearer <令牌>`（或 `?token=<令牌>`）；
  「允许局域网访问」开关默认关闭，打开后才监听所有网卡（仍强制令牌）。
- **主题**：内置「默认（浅色 MD3）」「樱花」两套；**E-Ink 墨水屏主题已移出 App 本体**，
  由官方主题插件「E-Ink 主题」（`native/plugin-eink-theme`，id=`eink-theme`，插件 API 3 `registerTheme`）提供，
  装好后在「设置 → 主题」选择；旧存档里的 E-Ink 选择会在安装该插件后自动迁移（未安装则回落默认主题）。
- **手动检查更新**：设置里点「检查更新」才会请求 GitHub Releases（不自动、不定时检查）；
  有新版本时展示版本号与更新说明，并提供 APK 下载入口。。
- 设置项：近似值小数位数、主题（内置 + 已启用插件注册的主题）、插件管理、检查更新。
- **导入本地插件包**：插件管理页「选择文件…」用系统文件选择器（SAF / `ACTION_OPEN_DOCUMENT`）选一个 zip——
  App 只拿到被选中那一个 URI 的**只读、一次性**授权，不申请任何存储权限，也不申请持久化授权；
  安装时照常校验 zip 结构、`manifest.json` 与 `classes.dex`（本地包没有索引 sha256，会先弹来源确认）。

---

## 技术架构

| 层 | 内容 |
| --- | --- |
| UI / 输入 | Android native（Kotlin，`native/app`），自绘键面 + `ExprDoc` 结构化表达式树 + `MathLayout` 2D 排版 |
| 求值 | `native/` 内 Kotlin `GiacCore` / `SymjaEngine` 经 JNI 调用 Giac 1.2.4（`native/app/src/main/cpp/giac_jni.cpp` + 预编译 `libgiac_jni.so`），单线程 worker 串行进入；超时由独立看门狗线程兜底，卡死期间新求值直接失败而不是排队堆积 |
| 绘图 | 仅插件 `plugin-math-tools` 内置 `PlotSampler`（走宿主 `host.evaluate` / Giac `evalf`）+ `PlotView`；App 本体与宿主控制台不含绘图代码 |
| 插件 | 插件 API（`native/plugin-api`，API 3）+ 高中数学工具插件（`native/plugin-math-tools`）+ E-Ink 主题插件（`native/plugin-eink-theme`）+ MCP 服务器插件（`native/plugin-mcp-server`），`InMemoryDexClassLoader` 加载 |
| 结果渲染 | 自绘 TeX 排版（`ui/TexView.kt` / `parity/MathLayout.kt`） |

> **历史代码**：仓库根的 `lib/` / `parity/` 是已弃用的 Flutter 版逻辑，仅作为 `ParityGoldenTest`
> 的 Dart golden 生成源保留；`native/` 不再依赖 Flutter 或 Symja。

---

## 构建

环境要求（构建只在 GitHub Actions 执行，本地无需编译）：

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
[`native/docs/PROGRESS.md`](native/docs/PROGRESS.md)。

> **打包口径**：`libgiac_jni.so` 在 APK 内**压缩**存放（`packaging.jniLibs.useLegacyPackaging = true`），
> 下载包更小；代价是安装时解压、装机后多占一份 `.so`，并放弃 Android 11+ 的「不压缩直接 mmap」。
---

## 依赖的开源项目

### Android 原生（`native/`）

| 项目 | 版本 | 许可证 |
| --- | --- | --- |
| **Giac**（JNI 链接，`e6a23b0`） | 1.2.4 | **GPL-3.0**（见 `LICENSES/GPL-3.0.txt`） |
| GMP / MPFR（Giac 上游预编译静态库） | 随 Giac 上游 | LGPL-3.0 / GPL |
| AndroidX / Material Components | 随 Gradle 依赖 | Apache-2.0 |
| Kotlin stdlib | 随 Gradle 依赖 | Apache-2.0 |

### 历史 Flutter 版依赖（已弃用，仅 `parity/` golden 使用）

`lib/` 与 `parity/` 保留 Dart `^3.13.5` 与若干纯 Dart 包（`fl_chart`、`flutter_math_fork` 等），
不再进入 APK；完整列表见 `pubspec.yaml`。Symja 已从 native 版依赖中移除。

---

## 许可证

**本项目自身代码采用 MIT License**，见 [`LICENSE`](LICENSE)。

但请注意：native 版链接了 **GPL-3.0** 的 Giac（1.2.4 / `e6a23b0`）及其 GMP/MPFR 依赖；
GPL-3.0 全文见 [`LICENSES/GPL-3.0.txt`](LICENSES/GPL-3.0.txt)。按 GPL-3.0 分发时需提供完整
对应源码与构建脚本（本仓库 + `native/scripts/build_giac_*.sh` 引用的 Giac 上游提交即满足），
并随附许可证与声明（[`NOTICE.md`](NOTICE.md) / [`LICENSES/`](LICENSES/)）。
历史 Flutter 版的 Symja（LGPL-3.0）依赖声明仍保留在 [`NOTICE.md`](NOTICE.md) 中供归档参考。

MIT 只约束本项目自己的代码；上述 GPL 义务与 MIT 并存，不会因选择 MIT 而消失。

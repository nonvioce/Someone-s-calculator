# Someone's Calculator（某人的计算器 2）

一个运行在 Android 上的**符号计算计算器**。界面用 Flutter/Dart 编写，真正的数学运算交给
Java 侧的 [Symja](https://github.com/axkr/symja_android_library) 计算机代数系统。
输入不是一串文本，而是一棵**结构化表达式树** —— 因此分数能竖排、指数能上标、
积分与求和的上下限能各就各位，公式看起来像手写的一样。

> 仓库：<https://github.com/nonvioce/Someone-s-calculator>

---

## 由 AI 开发

本项目的代码、测试、排版算法与文档**主要由 AI 辅助生成**：从需求拆解、编码、调试到验证
均由 AI 完成，最终由仓库维护者审阅、组织构建与发布。

开发过程中的工程决策（结构化节点树 + 槽、TeX 式基线排版、Symja 单线程串行求值、
不对 Symja 开 R8 混淆等）都以注释形式留在源码里，便于后续维护者理解「为什么这么写」。

---

## 功能

### 计算器（默认界面）
- **结构化 2D 输入**：分数 `a/b` 竖排、幂 `x^n` 上标、根号折线、括号/花括号自动成对、
  `∫ / ∑ / ∏ / lim` 的上下限各占独立槽位。
- **自然书写显示**：`D[y, x]` 显示为 `dy/dx`，`Integrate[f, x]` 显示为 `∫ f dx`，
  `Sqrt[x]` 显示为根号，`Abs[x]` 显示为 `|x|`。排版按基线对齐（借鉴 TeX 引擎的模型），
  指数与底数的间距按 TeX 的 superscript 规则计算。
- **光标与选区**：`←` `→` 按阅读顺序在所有槽之间移动光标；点击节点左/右半边定位，
  长按选中一段后可复制/剪切/粘贴，剪贴板内容按 Symja 语法解析回节点树。
- **200+ 函数面板**：可按函数名或中文说明检索 Symja 函数；常量单独可点。
- **精确 / 近似** 一键切换（精确模式下 `1/3` 就是 `1/3`）；输入后防抖实时预览，
  `✓` 正式求值并更新 `%` / `ANS`；结果用 LaTeX 渲染，点一下即可复制。
- 完整按键：`Σ ∏ d/dx ∫ lim solve nsolve √ |x|`、三角/反三角/对数、组合数/排列数、
  变量 `x y a t n`、数字键盘、括号、`i`（虚数单位）、`e` / `π`、`^`、逗号、矩阵花括号、
  赋值 `=` / `==`、代入 `/. x -> `、退格、清空。

### 控制台（REPL）
- 纯文本长表达式输入、历史记录（上下翻）、变量列表、会话定义导入/导出。
- 本地命令：`help`、`cls`/`clear`、`reset`、`history`、`vars`、`mcp`、`settings`、`plot`、`N`。
- 结果以 LaTeX 渲染，历史与变量定义持久化到本地文件。

### 工具页（18 个工具，可搜索、支持拼音首字母）
二项分布、超几何分布、卡方检验、混合方差、卷积分布列、分组分配、直方图统计、
统计图表绘制、线性回归、二分法求根、函数图像绘制、参数方程绘图、圆的方程、
错位相减法、n 边形染色、对称变换、三点法向量计算、线性回归等。
所有计算统一走 Symja，不在 Dart 侧另写一套数学实现。

### 其他
- **MCP 服务器**：App 内嵌 HTTP 服务（前台服务，退到后台仍可调用），向 AI 客户端暴露
  `evaluate`、`differentiate`、`integrate`、`solve`、`simplify`、`numeric`、`to_latex`、
  `session_variables`、`plot` 等工具。
- **E-Ink 模式**：配色压成白底黑字、关闭动画与水波纹，适配墨水屏。
- **手动检查更新**：设置里点「检查更新」才会请求 GitHub Releases（不自动、不定时检查）；
  有新版本时展示版本号与更新说明，并提供 APK 下载入口。**当前仓库尚未发布任何版本**。
- 设置项：MCP 端口、近似值小数位数、E-Ink、检查更新。

---

## 技术架构

| 层 | 内容 |
| --- | --- |
| UI / 输入 | Flutter（Dart），`lib/expr_node.dart` 定义节点树与编辑操作，`lib/expr_editor.dart` + `lib/math_layout.dart` 做 2D 数学排版 |
| 求值 | `lib/symja.dart` 经 `MethodChannel` 调用 Android 原生 `SymjaBridge.kt`；Symja 的 `EvalEngine` 非线程安全，所有求值在**同一条专用线程串行**执行 |
| 绘图 | Dart 侧采样 + `fl_chart` 绘制；函数值由 Symja 批量采样返回 |
| 服务 | `McpService.java` / `McpServer.java`（nanohttpd 内嵌 HTTP，前台服务） |
| 结果渲染 | `flutter_math_fork`（KaTeX 风格的纯 Dart TeX 渲染） |

---

## 构建

环境要求：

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
```

### GitHub Actions 打包与发布

`.github/workflows/build-apk.yml` 有两种触发方式：

- **手动**：Actions → Build Android APK → Run workflow，构建结果从 Artifacts 下载。
- **推送标签**：推送 `v*` 标签（如 `v1.0.1`）会自动构建并创建 Release，附
  `app-arm64-v8a-release.apk`。App 内「设置 → 检查更新」读取的正是这个 Release，
  因此标签号要与 `pubspec.yaml` 的 `version` 主版本一致（`v1.0.1` ↔ `version: 1.0.1+2`）。

发布签名通过仓库 Secrets 配置（Settings → Secrets and variables → Actions），共四个：

| Secret | 取值 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `key.jks` 的 base64 单行编码：`base64 -w0 android/key.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | `key.properties` 中的 `storePassword` |
| `ANDROID_KEY_ALIAS` | `key.properties` 中的 `keyAlias` |
| `ANDROID_KEY_PASSWORD` | `key.properties` 中的 `keyPassword` |

四个都配齐才启用 release 签名；缺任意一个会退回调试签名，构建仍成功但产物不可用于正式发布。
密钥库与 `key.properties` 绝不入库（见 `.gitignore`）。

---

## 依赖的开源项目

### Dart / Flutter（`pubspec.yaml`）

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
完整的第三方声明见 [`NOTICE.md`](NOTICE.md)。

---

## 许可证

**本项目自身代码采用 MIT License**，见 [`LICENSE`](LICENSE)。

但请注意：本项目链接了 **LGPL-3.0** 的 Symja（matheclipse-core / parser / external）。
Symja 整个上游项目是 GPL-3.0，但 GPL-only 的 `matheclipse-gpl` 等模块**不在本项目的依赖图中**
（已核对 Maven POM）。按 LGPLv3 第 4 节「Combined Work」分发时，需履行以下义务：

1. 显著声明使用了该 LGPL 库、且该库受 LGPL-3.0 约束 —— 见 [`NOTICE.md`](NOTICE.md)；
2. 随附 GPL-3.0 与 LGPL-3.0 许可证全文 —— 见 [`LICENSES/`](LICENSES/)；
3. 运行时版权声明中列出该库并指向上述许可证文本；
4. 提供完整源码与构建配置，使用户能用修改后的库重新链接生成本应用（Android 为静态打包，
   适用 LGPLv3 §4d0）；开源本仓库即满足此项；
5. 不得限制对该库部分的修改及为调试此类修改而进行的逆向工程。

MIT 只约束本项目自己的代码；上述 LGPL 义务与 MIT 并存，不会因选择 MIT 而消失。

---

## 说明

- 本仓库**不含任何密钥、签名文件或账号凭据**；`.gitignore` 已排除 `key.properties`、
  `*.jks` / `*.keystore`、`local.properties`、构建产物与本地缓存。
- APK 安装包的更新检查只读取公开的 GitHub Releases API，不上传任何用户数据。

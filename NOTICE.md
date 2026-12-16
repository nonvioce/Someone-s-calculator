# Third-Party Notices / 第三方声明

本文件履行第三方开源组件的署名与告知义务。**本项目自身代码为 MIT**，
但这不改变下列组件各自的许可证。

## ⚠️ 重要：LGPL-3.0 组件（Symja）

本软件使用并静态链接了 **Symja / matheclipse-core 3.2.0**
（含其传递依赖 `matheclipse-parser` 3.2.0、`matheclipse-external` 3.2.0）。
这些模块依据 **GNU Lesser General Public License, Version 3 (LGPL-3.0)** 发布：

- Symja 上游：<https://github.com/axkr/symja_android_library>
- LGPL-3.0 全文：[`LICENSES/LGPL-3.0.txt`](LICENSES/LGPL-3.0.txt)
- GPL-3.0 全文（LGPLv3 引用并补充它）：[`LICENSES/GPL-3.0.txt`](LICENSES/GPL-3.0.txt)

**告知**：本软件是 LGPLv3 第 4 节意义上的「Combined Work」；上述库及其使用受
LGPL-3.0 约束，本软件自身的 MIT 许可证不适用于该库。你有权修改该库并重新链接，
本仓库提供完整源码与 Gradle 构建配置以支持这一点；`android/app/build.gradle.kts`
中 `implementation("org.matheclipse:matheclipse-core:3.2.0")` 即为替换点。
本软件不对该库部分的修改、或为调试此类修改而进行的逆向工程施加限制。

Symja 整体项目为 GPL-3.0，但 GPL-only 的 `matheclipse-gpl` 等模块**不在本项目的
依赖图中**（已核对 Maven Central 上 3.2.0 的 POM）。Symja 内部 vendored 的
第三方代码（JAS / Java Algebra System、apfloat、Hipparchus、LogicNG、
Choco-solver、fastutil、SnuggleTeX 等）许可证见 Symja 官方 README 的
"Science and math library dependencies by Maven module" 一节。

## Dart / Flutter 依赖

| 组件 | 版权所有 | 许可证 |
| --- | --- | --- |
| Flutter SDK | The Flutter Authors / Google LLC | BSD-3-Clause |
| flutter_math_fork 0.7.4 | simpleclub.com（fork 自 flutter_math） | Apache-2.0 |
| provider 6.1.5+1 | Copyright (c) 2019 Remi Rousselet | MIT |
| path_provider 2.1.6 | Copyright 2013 The Flutter Authors | BSD-3-Clause |
| fl_chart 1.2.0 | Copyright (c) 2022 Flutter 4 Fun | MIT |
| cupertino_icons 1.0.8 | Copyright (c) 2016 Vladimir Kharlampidi | MIT |
| meta 1.19.0 | Copyright 2016, the Dart project authors | BSD-3-Clause |
| flutter_lints 6.0.0 | The Flutter Authors | BSD-3-Clause |

## Android 原生依赖

| 组件 | 许可证 |
| --- | --- |
| `org.matheclipse:matheclipse-core:3.2.0`（+ parser / external） | **LGPL-3.0** |
| `com.google.guava:guava:33.5.0-android` | Apache-2.0 |
| `com.celeral:log4j2-android:1.0.0`（含 Apache log4j-api） | Apache-2.0 |
| `org.nanohttpd:nanohttpd:2.3.1` | BSD-3-Clause |
| `androidx.appcompat:appcompat:1.7.0` | Apache-2.0 |
| `com.google.android.material:material:1.12.0` | Apache-2.0 |
| `com.android.tools:desugar_jdk_libs:2.1.5` | Apache-2.0 |

各组件许可证全文可在其发布页获取；GPL-3.0 / LGPL-3.0 全文随本仓库附于
`LICENSES/` 目录。

## 生成与署名

- 代码、测试与文档主要由 AI 辅助生成，由仓库维护者 `nonvioce` 审阅与发布。
- 本应用运行时不显示上述库的版权声明，故在此以本文件集中列出；分发 APK 时
  请一并提供本文件与 `LICENSES/` 目录（LGPLv3 §4c）。

# Someone's Calculator（某人的计算器 2）

运行在 Android 上的**符号计算计算器**：纯 **Android 原生**（Kotlin）界面，数学运算交给通过 JNI 集成的
**Giac 1.2.4** 计算机代数系统。输入不是一串文本，而是一棵结构化表达式树——分数竖排、指数上标、
积分与求和的上下限各就各位。

> 下载：[Releases](https://github.com/nonvioce/Someone-s-calculator/releases)

## 功能

**计算器**
- 结构化 2D 输入：分数、幂、根号、`∫ / ∑ / ∏ / lim` 的上下限各占独立槽位
- 自然书写显示：`diff` → df/dx、`integrate` → ∫ f dx、`sqrt` → 根号、`abs` → |f|
- 光标按阅读顺序在槽之间移动；长按选中后可复制 / 剪切 / 粘贴
- 函数面板：123 个 Giac 函数 + 4 个常量，可按名称或中文说明检索
- 精确 / 近似一键切换；输入时实时预览，`✓` 正式求值并更新 `ans`；结果用 LaTeX 渲染，点击复制

**控制台（REPL）**

纯文本长表达式、历史上下翻、变量列表、会话定义导入 / 导出。
本地命令：`help` `cls` `reset` `history` `vars` `del` `approx` `settings`。

**插件**

App 本体不含任何插件，从「设置 → 插件管理」按需安装：

| 插件 | 作用 |
| --- | --- |
| 高中数学工具 | 17 个工具页：二项分布、卡方检验、线性回归、二分法求根、函数图像与参数方程绘图等 |
| MCP 服务器（`native/plugin-mcp-server`） | 把计算引擎开放给 AI 客户端（MCP Streamable HTTP）；默认只监听本机回环，强制令牌鉴权 |
| 复变函数（`native/plugin-complex-analysis`） | 复积分（圆/线段/矩形/自定义围道）、留数计算、围道与奇点分布图；计算全部走宿主 Giac |
| E-Ink 主题 | 墨水屏配色 |

安装方式两种：官方插件库（按索引 sha256 校验），或「选择文件…」导入本地 zip
（走系统文件选择器，只读授权，不申请存储权限）。

> 另有 **F-Droid 版**（`fdroid` flavor）：不含插件功能（不下载也不执行任何外部代码）、无自更新。

**其他**
- 主题：内置「默认（浅色 MD3）」「樱花」，以及已启用插件注册的主题
- 手动检查更新（不自动、不定时）

## 构建

构建只在 GitHub Actions 执行（本地无需编译）：JDK 17、Android SDK 36、Gradle 9.5、NDK 27。

```bash
gradle -p native :app:testDebugUnitTest :app:assembleDebug
gradle -p native :app:assembleRelease
```

## 许可

本项目自身代码采用 **MIT**，见 [LICENSE](LICENSE)。native 版链接了 **GPL-3.0** 的 Giac 及其 GMP/MPFR 依赖：
[GPL-3.0 全文](LICENSES/GPL-3.0.txt)，第三方声明见 [NOTICE.md](NOTICE.md) 与 [LICENSES/](LICENSES/)。
MIT 只约束本项目自己的代码，GPL 义务与 MIT 并存。

## 更多

- [native/README.md](native/README.md)：工程结构、版本身份、CI 交接
- [native/docs/PLUGIN-API.md](native/docs/PLUGIN-API.md)：插件开发
- [native/docs/PROGRESS.md](native/docs/PROGRESS.md)：批次记录
- 仓库根 `lib/` / `parity/` 是已弃用的 Flutter 版，仅作 golden 源保留

本项目的代码、测试与文档主要由 AI 辅助生成，由仓库维护者审阅与发布。

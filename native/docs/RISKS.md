# 风险清单（批次 0）

| # | 风险 | 影响 | 当前处置 / 下一步 |
|---|---|---|---|
| 1 | **TeX 渲染** | 结果可读性；直接决定"像不像计算器" | 批次 0 纯文本；批次 1 自绘 Canvas（移植 `math_layout`），失败退回文本 |
| 2 | **自绘键位手感** | 长按、滑动选、shift 反馈、触控抖动 | 批次 0 用 `MaterialButton` + 权重；长按/滑选批次 1；触控目标 ≥48dp |
| 3 | **E-Ink** | 墨水屏残影、彩转灰 | 批次 0 键面/结果/窗口白底黑字 + 1px 黑边；完整主题批次 1 |
| 4 | **MCP（nanohttpd）** | 前台服务、端口、JSON-RPC 契约 | 批次 7；沿用 main 的 `McpServer.java` 语义，不引新依赖 |
| 5 | **更新检查（GitHub Release API）** | 限流、无网、版本比较 | 批次 6；只在用户点击时请求，不自动检查 |
| 6 | **卸载重装 / 覆盖安装** | versionCode 必须 ≥2019 | `versionCode = 2000 + build`，本批 build=20 → 2020；签名 Secrets 沿用 |
| 7 | **R8 与 Symja 组合** | 反射类被删 → `ExceptionInInitializerError` | 原样继承 `proguard-rules.pro`（Symja/apfloat/log4j/Jackson/Guava concurrent）；release 默认不开启 R8，审计全绿后再开 |
| 8 | **GPL 污染** | 整个 App 被迫 GPL | 只读 Calculator-You / qalculate 的结构与角色分工，未复制代码/XML/资源；本仓代码为自写 |
| 9 | **本机无法构建** | 不能本地回归 | 唯一证据是 CI run + JVM 单测 + Dart golden；报告不写"已装机/已目视" |
| 10 | **批次 0 输入不是结构化编辑器** | 与 main 手感有差距 | 明确标注为临时实现；批次 1 补齐，不把偏离说成完成 |
| 11 | **Material 属性可用性** | `colorSurfaceContainer*` 若 MDC 版本不支持会编译失败 | 键色用 `resources.getIdentifier` 运行时解析 + `colorSurfaceVariant` 兜底；CI 编译兜底 |
| 12 | **AGP/Gradle 版本较新** | 9.x DSL 行为差异 | 与 main 的 Flutter 工程同版本（AGP 9.3.1 / Gradle 9.5.0 / Kotlin 2.4.20），沿用 `android.newDsl=false` |

## 需老板拍板的开放问题

1. **框架**：确认接受 View + XML（体积优先），还是坚持 Compose（目标改为 ≤12 MB）？
2. **结果排版**：接受"批次 1 才自绘 TeX、批次 0 纯文本"的节奏吗？
3. **数学字体**：自绘 TeX 需要一套数学字体（如 Latin Modern Math，约 0.5–0.9 MB）还是复用系统 `serif`？
   复用系统字体体积为 0，但根号/积分号字形不保证。
4. **主题**：只做 dynamic color + baseline 兜底，还是像 Calculator-You 那样提供多套可选主题？
5. **原生包版本名**：已统一为 `1.2.0-beta.12`（与 tag / pubspec 一致，不带 `-native.*` 后缀）。

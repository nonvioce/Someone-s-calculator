# 批次 1 进度（结构化编辑 / 自绘 TeX / 触控 / E-Ink / 会话存档）

> 每 10–15 分钟追加一段。到点被杀时，下一轮从这里接。

## 2026-12-14 · 第 1 段（起点 cf9c0da）

### 已完成
- `parity/ExprDoc.kt`：`lib/expr_node.dart` 的 Kotlin 对照实现（纯逻辑、无 Android 依赖）。
  - 槽路径光标（SlotPath / SlotStep）、同一槽判定、插入/幂/分式/括号/花括号/函数模板/大运算符、
    左右移动（深度优先枚举）、三级退格规则、选区/剪切/粘贴、上下限半成品检查、Symja 序列化
    （复用 `SymjaSerializer`，不复制第二份序列化逻辑）。
- `parity/bin/generate_golden.dart`：新增 `exprDoc`（操作脚本 + 每步快照）与 `slotPath`，
  golden 版本升到 2。用例从 `test/expr_node_test.dart` 逐条搬，共 63 个场景。
- `ExprDocGoldenTest.kt`：重放同一份脚本，逐步断言 symja / 光标 / 选区 / `incompleteBoundsError`
  / `sameSlotAs`。`ParityGoldenTest.goldenIsVersioned` 同步改为 version 2。

### 下一步
1. 等 CI 结果修绿（本地没有 dart/gradle，只能靠 CI）。
2. `ui/EditView.kt`：Canvas 渲染 + 命中测试 + 长按连删 + 拖动选择。
3. `ui/MathLayout.kt`：结果区自绘 TeX（吃 Symja `TeXFormFactory` 输出，失败退回纯文本）。
4. `SessionStore.kt` + golden；E-Ink 覆盖弹窗/工具栏/输入区/结果区。

## 2026-12-14 · 第 2 段（桩在 8911059 / 853f331）

### 已完成
- 修 golden 生成器：选区操作路径没带 `offset`，`_pathOf` 硬转 int 崩溃（CI run 49290850100 抓到）。
- `parity/SessionStore.kt` + `SessionStoreTest.kt`：临时文件+改名、串行保存、损坏/版本不符兜底。
- `parity/SymjaMode.kt` + `SymjaModeTest.kt`：赋值排除、纯数值判定、`N[Round[...]]` 包装、
  `twoStage` 第二段失败保留精确结果；`SymjaEngine` 已切到两段式。
- `KeypadView`：⌫ 长按连删（按下即删，400ms 后每 55ms 重复，detach 停表）。
- `FunctionPaletteDialog`：E-Ink 白底黑字、1dp 黑描边、黑分隔线；`CalculatorActivity` 传 `eInk`。
- CI 摘要增加 exprDoc / slotPath 用例计数。

### 未完成（下一轮接着做）
1. **`ui/EditView.kt`：还没写。** 这是本批最大缺口：目前输入区仍是 `EditText`，
   `ExprDoc` 只有模型层 + golden，没有 Canvas 渲染 / 命中测试 / 拖动选择。
   下一轮直接照 `lib/expr_editor.dart` + `lib/math_layout.dart` 移植，
   建议拆成：`ui/MathLayout.kt`（measure/flow/fraction/power/radical/delimiter/bigop）
   → `ui/EditView.kt`（绘制、光标、点击、拖动选区）→ 替换 `CalculatorActivity.input`。
2. 结果区自绘 TeX 未做（仍是 `TextView` 显示纯文本；`SymjaEngine` 已能产出 TeX 字符串）。
3. 输入区 E-Ink（光标/槽底色）要等 `EditView` 落地后一起做。

### 已知坑
- `ExprDoc` 的 `Seq.children` 是 `MutableList<Node>`，Kotlin 泛型不变，构造时显式写
  `mutableListOf<Node>(...)`，否则 `MutableList<Lit>` 编不过。
- CI 只把 `PARITY_GOLDEN` 环境变量传给 Gradle（`build.gradle.kts` 里转成 system property）；
  `ParityGoldenTest` 读的是 `parity.golden`。
- 本机无 Android SDK / 无设备：不许声称装机验证，证据只认 GitHub Actions run。

## 2026-12-14 · 第 3 段（批次 1b：渲染层）

### 修红（先绿再动新代码）
- 3 个编译错误：`SymjaEngine` 补 `SymjaMode` import；`ExprDoc.extendSelectionTo` 的 `SlotRange` 补 `path`；
  `"${node.kind} 的${missing}还没填"` 明确插值边界。run 49293091231 编译已过。
- CI 随后暴露既有 golden 测试 bug：`selectNodeAt` / `extendSelectionTo` 的 golden 路径没有 `offset`
  （这两个 op 只用槽路径）。测试新增 `selectionPathOf` 补 0，`setCursor` 的 offset 断言保持严格。
  **Native CI run 49295781127 全绿（26 tests）。**

### 已完成（Native CI run 49297944335：编译 + 50 个 JVM 单测全绿，APK 已产出）
> 首次提交渲染层时 CI 抓到两处编译错误：`mapOf` 里 `"le", "leq" to "≤"` 被拆成两个实参、
> `dp()` 形参写成 Float 但调用传的是 Int；已修（提交 1d0b568）。
- `parity/MathLayout.kt`：MathMetrics / 原子间距表 / flowOf（基线对齐）/ stack / axisStackedOf /
  radical / 可伸缩定界符 / fraction（横线落数学轴）；`ExprLayout` 把 ExprDoc 排成带
  SlotTag / NodeTag / CaretTag 的盒子，`flatten` 摊平成命中区，`applyHit` 是纯函数。
- `parity/TexParser.kt` + `TexLayout.kt`：Symja TeX 子集 —— `\frac`、`\sqrt[n]`、`^`/`_`、
  `\left…\right`、`\int`/`\sum`/`\prod`/`\lim`、希腊字母与常用符号。矩阵/分段环境**明确抛异常**，
  由结果区退回纯文本，绝不画一半。
- `ui/MathRender.kt`：`AndroidGlyphMeasurer`（Paint 度量，行高压成 1em，和 Dart 的 height:1.0 对齐）；
  Canvas 渲染 Ink；主题色/E-Ink 灰阶调色。
- `ui/EditView.kt`：ExprDoc 驱动绘制；点击节点左/右半边定光标、点槽空白落槽尾；
  拖动跨节点形成选区；光标 520ms 闪烁；父容器双向滚动 + `requestRectangleOnScreen` 露出光标。
- `ui/TexView.kt`：结果区优先画 TeX，解析/排版失败退回纯文本；按自然尺寸测量，不缩字号。
- `CalculatorActivity` + 布局：输入 `EditText` → `EditView`，结果 `TextView` → `TexView`；
  键面动作（字符/函数/上下限模板/分式/幂/括号/大运算符/退格/左右/清空）全部落到 ExprDoc。
- 新增 JVM 单测：`MathLayoutTest`（11 条）、`TexParserTest`（13 条），不依赖 Android 框架。

### 未完成 / 下一轮
1. 矩阵与分段（`\begin{matrix}` / cases）未实现；parser 已明确拒绝，结果区显示纯文本。
2. 真机目视未做（本机无 SDK/设备），证据只认 CI 编译 + JVM 单测。
3. 输入区的 `requestRectangleOnScreen` 依赖父容器滚动，长表达式自动跟随效果需真机确认。
4. 结果区已加「横向 + 纵向」双层滚动容器（宽了横滚、高了纵滚、不缩字号），需真机确认
   ScrollView 嵌套的滚动分工。

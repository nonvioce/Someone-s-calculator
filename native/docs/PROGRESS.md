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

## 2026-12-14 · 第 4 段（批次 2：统计与分布 7 个工具）

### 已完成
- **flutter-free core 抽取**（一份实现，Widget 直接调用）：`lib/tools/`
  `core_util.dart`、`histogram_core.dart`、`regression_core.dart`、`chi_square_core.dart`、
  `mixed_variance_core.dart`、`statistical_charts_core.dart`、`discrete_distribution_core.dart`、
  `binomial_distribution_core.dart`、`hypergeometric_distribution_core.dart`。
  原 7 个 Widget 改为 import core；原有测试不改，`Analyze & Test` 保持全绿。
- **golden**：`parity/bin/generate_golden.dart` 新增 `tools` 段，共 29 组用例
  （histogram 4 / regression 4 / chiSquare 3 / mixedVariance 4 / statisticalCharts 4 /
  binomial 5 / hypergeometric 5），覆盖正常值、边界（0/空/单点）、非法输入，
  非法用例把中文错误文案一并锁定。
- **Kotlin 实现**：`tools/ToolCores.kt`（纯 JVM，无 Android 依赖）+ `ToolGoldenTest.kt`，
  浮点比较统一 `eps=1e-9`（绝对+相对；double 精度约 2.2e-16，跨求和顺序误差远小于此）。
- **原生 UI**：`ToolsActivity.kt`（菜单「工具」进入，7 个工具动态表单 + 结果列表 + 错误卡）
  + `ui/ChartView.kt`（Canvas 自绘直方图/柱状/折线/散点+回归线/饼图/堆积条/雷达）。
  配色按 MD3 语义角色运行时解析 + 兜底；E-Ink 走灰阶 + 1dp 黑描边。
- **CI 证据**：
  - `Analyze & Test` run `49318885905`（HEAD `907dde4`）全绿；
  - `Native (Android) CI` run `49318885830`（HEAD `907dde4`）全绿，58 个 JVM 单测
    （原 50 + ToolGoldenTest 8），debug APK 24.33 MB；
  - 提交：`0bb2981`（core/golden/Kotlin）、`0f53427`（UI + 注释修复）、`907dde4`（ToolsActivity 编译修复）。

### 已知偏差 / 下一轮
1. 这 7 个工具原实现走 Symja 输出「精确 + 近似」两行；抽成纯 Dart core 后统一输出
   12 位有效数字的十进制约值（golden 口径）。若需恢复分数精确显示，需在 core 里加有理数层。
2. 原生 UI 的统计图表用「标签（空格分隔）+ 数值（空格分隔）」两栏替代 Flutter 的
   逐行增删输入；图表类型用 Spinner 切换。计算口径一致，交互形态简化。
3. 真机目视未做（本机无 SDK/设备），图表布局/滚动需下轮真机确认。

## 2026-12-14 · 第 5 段（批次 3：8 个数值与几何工具 + 精度回归 + 图标重画）

### 第 0 项回归修复
- 7 个统计 Widget（直方图/线性回归/卡方/混合方差/统计图表/二项/超几何）恢复 main 的
  Symja `exactAndApprox` 双输出；`*_core.dart` 只保留数值与结构（不再把精确串吞成 double）。
- Dart 回归断言：`test/exact_approx_regression_test.dart` 用 mock 通道钉住 `1/3`、`Sqrt[2]/2`
  同时产出精确串与近似串。
- Kotlin 对齐：`tools/ExactApproxFormatter.kt` 直连 Symja（`Rationalize` + `N[Round[...]]`），
  `ExactApproxRegressionTest.kt` 双字段断言；纯数值仍走 `ToolCores.kt`。

### 8 个新工具（core / golden / Kotlin / UI）
- flutter-free core：`lib/tools/` 下 `bisection_core.dart`、`vector_normal_core.dart`、
  `convolution_core.dart`、`circle_equation_core.dart`、`symmetry_core.dart`、
  `cycle_coloring_core.dart`、`group_allocation_core.dart`、`cuo_wei_xiang_jian_core.dart`。
- golden：`generate_golden.dart` 新增 8 个工具共 36 组用例（bisection 6 / vectorNormal 4 /
  convolution 4 / circleEquation 4 / symmetry 4 / cycleColoring 5 / groupAllocation 5 /
  cuoWeiXiangJian 4），覆盖正常、边界、非法输入；非法用例锁定中文错误文案。
- Kotlin：`ToolCores.kt` 逐函数实现同名函数；`ToolGoldenTest` 增加 8 个 runCases 与
  至少 3 组/非法用例检查。整数/有理数族：cycleColoring（Long）、groupAllocation（Long）、
  vectorNormal/circleEquation/symmetry/cuoWeiXiangJian/convolution/bisection 走 double + eps=1e-9。
- 原生 UI：`ToolsActivity` 追加 8 个工具表单（对称变换带模式 Spinner；卷积用 ChartView 画柱状图），
  配色/键盘/加载沿用批次 2 模式。说明：Dart 8 个 Widget 保留 Symja 精确输出（不在本批改其
  既有测试），core 作为数值/结构层与原生同口径对齐。
- 已知简化：原生二分法输入多项式系数（常数项起）而非任意 Symja 函数表达式；原生工具结果区
  暂未接 Symja 精确/近似双行（Kotlin 双字段由 ExactApproxFormatter + 测试覆盖）。

### 图标（Calculator-You 风格、自写 vector）
- `mipmap-anydpi-v26/ic_launcher.xml`：adaptive-icon（background/foreground/monochrome）。
- `drawable/ic_launcher_foreground.xml`（108dp，键径 22、间距 4.8、整体 48.8≈安全区 74%，
  留白 13%；四键均在 66/108 安全区 21..87 内；右下 `=` 用 primary+onPrimary 反转）。
- `drawable/ic_launcher_monochrome.xml`（Android 13+ 主题图标，单色 alpha 轮廓）。
- `mipmap-anydpi/ic_launcher.xml`：API 24–25 纯 vector 回退（圆角 20%、键径 33%、留白 14%），
  理由：无需引入密度位图，体积小且任意密度清晰。
- `drawable/ic_launcher.xml` 保留旧引用兼容；`values/colors.xml` 使用 MD3 baseline 语义角色色，
  未搬 Calculator-You 色值/路径。整套图标 XML 约 8.9 KB（<20 KB）。
- 校验：`IconAssetsTest` JVM 单测（文件齐全、XML 可解析、自适应层引用、安全区坐标、<20KB）；
  aapt2 在 assembleDebug 中校验资源引用。真机遮罩目视待老板确认（无设备，不声称已目视）。

### CI / 验证
- `8c1568e` 上 `Native (Android) CI` run `49332945457`（#30）success，73 个 JVM 单测全绿；
  `Analyze & Test` run `49332945595`（#110）success。
- 精确/近似回归修复脉络：`6ae34f5` 近似串改 `N[Rationalize[expr]]` → `142a2b3` Symja `N` 默认只有
  6 位、改多候选取最高精度串 → `8c1568e` 改走 `IExpr.evalf()` + `BigDecimal` 格式化，保留 1e-9 断言。
- 批次 3 交付：8 个数值/几何工具（core + golden 36 组 + Kotlin + ToolsActivity）；图标重画为
  adaptive/monochrome + API24 vector 回退（`IconAssetsTest` 5 条）。

## 2026-12-15 · 第 6 段（批次 4：绘图三件）

### 已完成（Native CI run `49341364257` #36 / Analyze & Test run `49341363945` #116 全绿）
- `lib/tools/plot_sample_core.dart`（flutter-free）：
  - 显函数：`planExplicitRequest` / `explicitSampleCount`（200..2000，对齐 SymjaBridge 有效上限）、
    `plotXAt`、`buildExplicitSeries`（可选 y 窗口 Liang–Barsky 裁剪）；
  - 参数方程：`planParametricRequest`（错误文案与 Dart Widget 逐字一致，点数 2..2000）、
    `buildParametricSeries`、`isParametricClosed`（首尾有限 + 距离 ≤ 跨度*1e-9）；
  - NaN / ±Inf 一律视为抬笔断点（`splitPlotSegments`），不连线也不当 0；JSON 用
    `'NaN' / 'Infinity' / '-Infinity'` 编码。
- golden：`generate_golden.dart` 新增顶层 `plot` 段 25 组（planExplicit 6 / explicit 6 /
  planParametric 7 / parametric 6），覆盖正常显函数、正常参数方程（闭合圆）、
  NaN 断点、±Inf 断点、极窄区间、矩形裁剪、空表达式/非法范围等非法输入。
- Kotlin：`tools/PlotCore.kt` 逐函数对照；`tools/PlotSampler.kt` 走 Symja（显式点列表 Table，
  失败退回逐点代入），非数值/复数/无穷 → NaN。`ToolGoldenTest` 新增 6 条绘图断言
  （4 组 golden 重放 + 分组存在性检查 + Symja 采样点/断点位置/首尾点/闭合断言）。
- UI：`ui/PlotView.kt` Canvas 自绘坐标轴/网格/刻度/曲线/图例，MD3 语义色 + E-Ink 灰阶，
  拖动平移（双指缩放留后续）；`ToolsActivity` 末尾追加「函数图像绘制」「参数方程绘图」，
  Symja 采样走单线程后台 executor，默认值 `x^2` / `Cos[t],Sin[t]`。
- Dart Widget：function_plotter / parametric_plotter 改为调用 core 的校验与点列构建。

### CI / 验证（批次 4）
- `5673ab3`：`Native (Android) CI` run `49341364257`（#36）success，79 个 JVM 单测全绿（原 73 + 绘图 6）；
  `Analyze & Test` run `49341363945`（#116）success（既有 Flutter 273 条测试全绿）。
- 修红记录：`2cf8bb0` #32 首次编译通过、79 测中 1 失败（测试首点 x 断言写反，`9df534c` 修）；
  #35 暴露真实问题：Symja 小实数输出 `*^` 科学计数导致 2π 端点 Sin 被判 NaN、圆不闭合，
  `5673ab3` 在 `PlotSampler.toDoubleOrNaN` 兼容 `*^` 并保留复数/无穷 → NaN。

### 下一轮接法 / 待办
1. 双指缩放（PlotView 已消费 ACTION_POINTER_DOWN，留待实现）；多函数同屏（原生当前单表达式）。
2. 真机目视未做（本机无 SDK/设备），证据只认 GitHub Actions。
3. 后续可把 PlotView 的自动定界 `autoPlotWindow` 也补 golden（当前仅 Dart/Kotlin 手动同口径）。

## 2026-12-15 · 第 7 段（批次 5：控制台页 + 函数面板全量 + 历史存档接线）

### 已完成（待 CI 回填 run 号）
- flutter-free core：新增 `lib/console_core.dart`，把 `console_page.dart` 的补全候选
  （`ConsoleSuggestion` / `consoleQueryToken` / `consoleSuggestionsFor` / `applyConsoleSuggestion`）、
  帮助结构（`kConsoleHelpSections` / `consoleHelpTemplate`）、命令解析
  （`planConsoleCommand`、`parseNArgs` 复用 `console_commands.dart`、`consoleHistoryListing` /
  `consoleVarsListing`）全部抽出；Widget 只渲染并调用 SymjaSession。
- golden：`parity/bin/generate_golden.dart` 新增 `console` 段（命令表、补全 12 条、
  点击回填 4 条、N 参数 12 条逐条搬自 `console_n_args_test.dart`、命令解析 22 条、
  帮助结构 4 节、函数头大小写 8 条）与 `functions` 段（从 `lib/symja_functions.dart` 现场生成）。
  说明：仓库中不存在 `test/console_commands*.dart`，命令清单与解析语义已由 `console` 段覆盖。
- 函数面板全量：`parity/lib/function_catalog.dart` 定义 18 个分组并校验 218 个函数无漏无重；
  `parity/bin/generate_functions.dart` 输出 `parity/build/functions.json` 与
  `native/app/src/main/assets/functions.json`（27 KB）。Kotlin `tools/FunctionCatalog.kt` 读 assets；
  `FunctionPaletteDialog` 改为分组 + 搜索（函数名大小写不敏感/中文说明）+ 点击插入当前槽位
  （函数 `makeFunction`，常量 `insertLiteral`）。
- 控制台 Kotlin：`tools/ConsoleCore.kt` 对照 Dart 全语义；`ui/ConsoleActivity.kt` 输入行、
  可滚动输出区、历史回翻（↑/↓ 与硬件方向键）、自动补全下拉、help 结构化渲染、plot 弹窗，
  MD3 语义色 + E-Ink 灰阶；主界面菜单新增「控制台」「历史记录」入口，Manifest 注册。
- 历史存档接线：新增 `parity/SessionHistoryStore.kt`（`session.json`，上限 200 淘汰最旧，
  只落盘成功条目 `{input,text,ms}` + `defs`，启动恢复）；`CalculatorActivity` 每次提交求值
  落盘并在启动恢复（菜单可看历史），`ConsoleActivity` 控制台历史落盘/恢复/clear/reset 接线。
- 测试：新增 `ConsoleCoreTest`（重放 console golden 全部段 + Dart 测试断言）、
  `FunctionCatalogTest`（数量/名称集合/说明/分组与 Dart golden 全等 + 搜索）、
  `SessionHistoryStoreTest`（写入读回、跨实例恢复、损坏/版本兜底、200 条淘汰、仅成功落盘）。

### CI / 验证（批次 5）
- `32d684a`：`Analyze & Test` run `49348947088` success（Flutter 273 条测试全绿，golden 生成
  `golden=success`：console 段与 functions 段均产出）；`Native (Android) CI` run `49348947023`
  failure：Kotlin 编译 4 处 —— `SessionStore(File(filesDir))` 多包一层 `File`（构造参数本就是
  目录 `File`），以及 `TextView.apply { text = text }` 遮蔽局部 `val`；`eaa5b27` 修正。
- `eaa5b27`：`Native (Android) CI` run `49350469429` success（`BUILD SUCCESSFUL in 4m 26s`），
  99 个 JVM 单测全绿（原 79 + `ConsoleCoreTest` 7 + `FunctionCatalogTest` 5 +
  `SessionHistoryStoreTest` 8，0 失败）；`Analyze & Test` run `49350469364` success（273 条 Flutter 测试）。
- debug APK 24.43 MB（assets 0.68 MB，本次新增 `functions.json` 仅 27 KB，未新增依赖、未碰 R8）。

### 下一轮接法 / 待办
1. 控制台 `mcp`/`settings` 目前只给提示弹窗：MCP 面板/设置面板若迁移到原生，可把
   `ConsoleOp.openMcp/openSettings` 的两个分支接到真实 Activity/Dialog。
2. 控制台 `vars` 走 `Names["Global`*"]` + 逐符号求值；若真机仍与 Dart 记录同族失效，
   改走 Symja 符号表 API（需在 CI 编译验证）或与 calculator 共用变量缓存。
3. ConsoleActivity 输出目前只画纯文本（不引 Math 富文本/TeX 解析以控体积）；若要显示 TeX，
   可复用现有 `TexView` 并把 `Result.tex` 存入 UI entry，持久化仍是 `{input,text,ms}` 口径不变。
4. 真机目视未做（本机无 Android SDK/设备），证据只认 GitHub Actions；
   release <10 MB 未在本轮触发打包（新增资产仅 27 KB）。

## 2026-12-15 · 第 8 段（批次 6：设置 / 关于 / 更新检查）

### 设置项逐项对照（Dart `lib/settings.dart` → 原生）
> Dart 实际只有三项；没有「角度/弧度」设置，「精确/近似」也不是设置项
> （它是主界面菜单的瞬时模式开关，原生保持原菜单项与 prefs 键 `approximate`）。

| Dart 设置项 | 默认 / 范围 | 原生落点 |
| --- | --- | --- |
| `mcpPort` | 8734 / 1024..65535 | `AppSettings` + `SettingsActivity` 的 TextInputLayout，范围校验文案一致 |
| `approxDigits` | 10 / 0..15 | 同上 + Material Slider；`SymjaEngine` 近似第二段改吃该值（原写死 15） |
| `eInk` | false | SwitchMaterial；主界面 `onResume` 检测变化后 recreate |
| （Dart 面板内）检查更新 | 仅手动 | SettingsActivity 按钮；无启动/定时检查 |

持久化：`SharedPreferences("settings")`，键名与 Dart `settings.json` 字段一致。
主界面即时生效：E-Ink 变化 → recreate；近似位数变化 → 更新并重新预览。

### 关于页
- 版本号 `BuildConfig.VERSION_NAME`（`build.gradle.kts` 显式打开 `buildConfig = true`），
  显示串由 `AboutInfo.versionLine(versionName)` 唯一拼出，**无硬编码版本号**。
- 作者 / MIT / 仓库链接点按复制（失败提示含完整地址）/ 第三方依赖（Symja LGPL-3.0 等）/
  LGPL 说明与致谢照 Dart `about_page.dart` 与 NOTICE.md。

### 更新检查
- `lib/update_check_core.dart`：`compareVersions` 从 `lib/update_check.dart` 抽出（无 Flutter 依赖），
  原文件改为静态委托，公开 API 与行为不变；golden `update` 段 26 条（含 Dart 测试 19 条原用例）。
- `parity/UpdateCore.kt`：与 Dart 同语义的四态解析（noRelease / upToDate / available / failed）、
  draft 过滤、SemVer 选最高、APK 资源优先 / release 页兜底、403/429 限流文案、异常不外抛。
- `UpdateClient.kt`：`HttpURLConnection`，连接 8s / 读 10s，零新增依赖；只在按钮点击时后台调用。
- 下载：`Intent.ACTION_VIEW` 交浏览器，不在 App 内自动安装；打不开时 Toast 指向 GitHub。

### 入口
- 主界面菜单新增「设置」「关于」；控制台 `settings` 命令改为打开真实 `SettingsActivity`。

### 测试
- `UpdateCoreTest`：golden 26 条版本比较逐条重放 + 四态 / 限流 / 网络超时 / 候选选择 / draft。
- `AboutInfoTest`：版本串与 `BuildConfig.VERSION_NAME` 一致、设置默认值与 Dart 一致、Symja LGPL 声明。

### 修红记录
- run `49356090073`（sha `06e9d54`）：编译通过，118 个 JVM 测试中 1 失败 ——
  golden 第 15 条 `1.0.0-beta` vs `1.0.0-rc.1` 期望 -1，Kotlin `String.compareTo`
  返回码点差值 -16。`8393dc9` 增加 `compareStrings()` 归一化为 -1/0/1。
- `ac47482` 同时把设置页 E-Ink 开关改为「标签 + MaterialSwitch」，
  避免把文本 API 用在非 TextView 上。

### CI / 验证（批次 6）
- `8393dc9`：`Native (Android) CI` run `49358652723` success（`BUILD SUCCESSFUL in 4m 50s`），
  118 个 JVM 单测全绿（原 99 + `UpdateCoreTest` 15 + `AboutInfoTest` 4，0 失败）；
  debug APK 24.46 MB（未新增依赖，assets 0.68 MB 不变）。
- `8393dc9`：`Analyze & Test` run `49358652763` success（Flutter 既有 273 条测试全绿，
  golden 生成 `update` 段 26 条 compareVersions）。
- 修红前两次失败 run：`49356090073`（`06e9d54`）与 `49358021352`（`ac47482`），
  均为同一 golden 断言（Kotlin `String.compareTo` 返回码点差非 -1/0/1），`8393dc9` 修复后全绿。

### 下一轮接法 / 待办
1. 原生侧还没有 MCP 服务器：`mcpPort` 目前只做持久化与校验，接 MCP 服务后直接读 `AppSettings.mcpPort`。
2. 真机目视未做（本机无 SDK/设备）；release <10 MB 需在打包 workflow 触发后复核。
3. 更新检查的 UI 状态未做进程重建恢复（切 E-Ink recreate 会清掉本次检查结果），Dart 同样不记忆。

## 2026-12-15 · 第 9 段（批次 7：MCP server + JSON-RPC 契约测试）

### 移植清单（Flutter 侧 Java → native Kotlin/Java）
- `McpServer.java` → `native/.../McpServer.kt`（NanoHTTPD 2.3.1）：
  - JSON-RPC 处理抽到无 Android 依赖的 `tools/McpProtocol.kt`；HTTP 层只做路由、
    CORS、`Mcp-Session-Id`、1 MiB 请求体上限与 Content-Length 校验。
  - 路由保持 Flutter 语义：POST `/` `/mcp` `/mcp*`；DELETE `/mcp` 轮换会话；
    GET `/mcp` 返回 `{"status":"ok"}`；GET `/` 与 `/health` 返回
    `{"status":"ok","initialized":...}`（`/` 带上 initialized 为按本批需求显式补齐）。
  - 求值接 `SymjaEngine.evaluateSync/plotSync/variablesSync`（worker 单线程、
    不更新 lastOutput），绘图 PNG 走 `PlotImage`。
- `McpService.java` → `native/.../McpService.kt`：
  - 前台服务 + 通知渠道 `mcp_server_channel`（IMPORTANCE_LOW、不显示角标）；
    通知文案资源化，小图标 `ic_stat_mcp`（单色 vector），强调色解析 MD3
    `colorPrimary` / `colorError`；点击打开 `CalculatorActivity`，保留「停止」动作。
  - 端口从 `AppSettings.mcpPort` 传入；已在跑且端口变化时先停后起。
  - 端口非法 / `BindException` / 其它异常写 `lastError` 并显示状态区 + Toast；
    由 `startForegroundService` 拉起失败时先 `startForeground` 再退出，避免 5s 超时崩溃。
  - **有意差异**：`START_NOT_STICKY` + `onTaskRemoved` 停服（Flutter 为 START_STICKY），
    满足「不自动启动 / 退出时释放端口」；不执行 ACTION_START 时不启动。
- `PlotImage.java` → 原样复制 `native/.../PlotImage.java`（只改 javadoc 引用类名），
  含位图尺寸/刻度/断点/NaN 防护，语义零改动。

### 设置页
- `SettingsActivity` 新增「MCP 服务器」区块：显示运行状态/端口（或失败原因），
  启动/停止按钮；启动前校验端口并保存，异常 Toast + 状态区文案；onResume 刷新。

### JSON-RPC 契约测试
- `tools/McpProtocolTest.kt`（纯 JVM）：initialize、tools/list、tools/call 正常求值、
  未知工具、缺参数、非法 JSON、notifications/initialized 无响应、-32700/-32601/-32602/
  -32600、所有工具命令拼接、绘图 image 块、resources list/read、端口校验与冲突文案。
- 工具清单由 `parity/bin/generate_golden.dart` 解析 Flutter 源码
  （`McpServer.java` 的 `tools.put(tool(...))`，并与 `MainActivity.kt` 的
  `MCP_TOOLS` 交叉校验）生成 golden `mcp` 段；Kotlin 断言数量与名称集合完全一致（11 个）。
- **行为差异**：Flutter 版未知方法/未知工具/缺参数统一被 JSONException 兜成 -32603；
  原生按 JSON-RPC 2.0 归到 -32601 / -32602（测试契约要求）。

### 依赖
- 仅新增 `org.nanohttpd:nanohttpd:2.3.1`（Flutter 侧已有同坐标）；jar 51,211 字节
  （约 50 KB）。CI debug APK 实测：24.46 MB → 24.51 MB，总增量 58,672 字节
  （dex +53,991、res +516、other +3,707，assets 不变），远低于 10 MB 硬指标。

### 修红记录
- `d22014e`：golden 生成器误用 Kotlin 的 `File.isFile`（Dart 为 `existsSync()`），
  Native CI run `49366693415` 在 golden 步骤失败（`Analyze & Test` run `49366693399` 同样红）。
- `373bc21` 修正后 golden 生成成功、Kotlin/Java 全部编译通过；Native CI run
  `49367119110` 132 个单测中 3 个失败 —— `McpProtocolTest.call()` 辅助函数对预期
  错误响应也硬断言 HTTP 200（错误码为 500）。`b06c9aa` 移除该断言后全绿。

### CI / 验证
- `b06c9aa`：`Native (Android) CI` run `49367953470` success（gradle 编译 + 单测 +
  assembleDebug；132 个 JVM 单测全绿：原 118 + `McpProtocolTest` 14，0 失败）；
  debug APK 24.51 MB（25703054 字节，较上批 +58,672 字节）。
- `b06c9aa`：`Analyze & Test` run `49367953586` success（Flutter 273 条测试全绿；
  golden 新增 `mcp` 段：11 个工具，来源 Flutter McpServer.java + MainActivity.kt）。
- 证据来源：handoff 分支 `native-apk`（commit `b06c9aa`、run `49367953470`）与
  失败报告分支 `native-failure-*`；本机无 Android SDK/设备，未做真机安装/目视确认。

### 下一轮接法 / 待办
1. 真机端到端 MCP 调用待验证（本机无 Android SDK/设备，仅 CI 编译 + JVM 契约测试）。
2. 控制台 `mcp` 命令仍只给提示弹窗：可改为打开设置页并滚动到 MCP 区块或复用设置页。
3. MCP 服务与设置页未做进程死亡后的状态持久化（与 Flutter 一致，静态状态随进程重置）。

## 2026-12-15 · 批次 8a：OCR 评审 high 清零 + medium 收口

来源：`/opt/data/cache/scratch/native-ocr/review-{A..E}.md`（221 条：high 27 / medium 104 / low 90）。

### P0 high（27 条：已修 25，需老板拍板 2）
- `UpdateCore.kt:82-84` JSON null 显式判 `isNull`（Android `optString` 不回落），补 `UpdateCoreTest` 2 条。
- `McpService.kt:56-59` 非法端口先 `stopServer()` 再 `failStart()`。
- `CalculatorActivity.kt:90-92` + `EditView.kt:33` 新增 `ExprDocCodec`，`onSaveInstanceState` 保存 AST/光标/选区并恢复求值；补 `ExprDocCodecTest`。
- `SymjaEngine.kt:183-189,203` `ClearAll`/`Names` 改符号表枚举（照 Flutter `SymjaBridge`）；回调异常兜底；TeX 2000 字符上限。
- `SettingsActivity.kt:245-249` + `themes.xml:14` 全局 `materialButtonStyle` 移出 Theme，改 `ThemeOverlay.Cal.Keypad` 只给 `KeypadView`。
- `ToolsActivity.kt:771-772,555-557` 非绘图计算移后台单线程 + 请求序号；超几何 `N<=100000`、错位相减 `|m+1|<=1024`（Dart/Kotlin 同改）；二项/超几何结果前 200 项截断（Dart UI 与原生同口径）。
- `ToolCores.kt:865-867,892-895` + Dart `cycle_coloring_core`/`group_allocation_core`：BigInt/BigInteger + 64 位溢出报错；golden 新增边界用例。
- `KeypadView.kt:121-124` ⌫ 先挂连删任务再 `dispatch()`，runnable 校验按钮仍 attached。
- `ConsoleActivity.kt:422-426` 控制台读取 `KEY_APPROXIMATE` / `approxDigits` 走近似语义。
- `PlotSampler.kt:52-53` `IAST.size()` 含 head：`size == xs.size + 1`、`get(i+1)`。
- `.github/workflows/native-ci.yml:219` handoff/report 加 `push|workflow_dispatch && refs/heads/rewrite/android-native` 守卫；report 加 `-f` 与 timeout。
- `.github/workflows/native-ci.yml:100` 加 `--no-build-cache --rerun-tasks`，golden 声明为 test 输入，路径补 `lib/**`。
- `AndroidManifest.xml:58` 保留与 Flutter 一致的 `dataSync`，`McpService` 重写 `onTimeout(int)`/`onTimeout(int,int)` 主动停服并写 `lastError`（6 小时上限说明），不静默被杀。
- Dart high（D 报告 7 条）：`group_allocation` 乘法溢出；`discrete_distribution` 超几何上限与 double 运算；`cycle_coloring` k/n 溢出（k<=2 不再误拒 n>62）；`cuo_wei_xiang_jian` m 上限与零数列提前返回；`bisection` 收敛判据改区间宽度、符号直接比较、停步/上限保护。Dart/Kotlin 同改并重新生成 golden。
- **需老板拍板（2 条 high 不修）**：`AndroidManifest.xml:5` + `McpProtocol.kt:222-224` MCP 全网卡绑定 `0.0.0.0` + CORS `*` + 无鉴权 + Symja 文件 IO 开启。Flutter `McpServer.java` 明确为局域网 AI 客户端设计（注释写明有意全网卡，另起 127.0.0.1 会破坏局域网发现），本轮未改行为。方案：默认绑定回环 + 设置页显式「允许局域网访问」开关 + 可选 session token；MCP 求值禁用 `Config.FILESYSTEM_ENABLED`/拦截 Import/Get/Put/Export；需产品确认后与 Flutter 同步。

### P1 medium（修 42 条，含 5 条部分；low 不动）
已修（按类别）：
- bug（27）：UpdateCore 64 位版本段；UpdateClient 响应上限 2MiB/总时限 10s；McpService onTimeout 与 POST_NOTIFICATIONS 请求；McpServer Throwable 兜底 -32603；Settings 端口 onPause 落盘/运行中重启/外链 scheme；Calculator 请求序号+alpha+isDestroyed+去重历史（部分：load 仍主线程）；FunctionPalette E-Ink 弹窗标题按钮；About 导航图标着色/链接列权重/状态栏/横屏 insets/触控高度（部分：ripple 未加）；SessionHistoryStore 加锁；SessionStore fsync+原子替换不清旧档；Symja 回调异常兜底；Tools 根背景 E-Ink、绘图请求序号、旋转状态恢复；ToolCores 错位相减 m 溢出；Console E-Ink 重载、mcp 打开设置页、条目上限 200、状态保存（部分：错误条目不进 state）；workflow `lib/**` 路径、report 重跑覆盖；PlotCore/plot_sample 参数方程计数溢出；ChartView textSize 自赋值。
- security（3）：Settings 外链仅 http/https；McpProtocol precision 1..1000；PlotSampler 去掉重复 `Config.FILESYSTEM_ENABLED`。
- performance（9）：Calculator 历史保存后台；FunctionPalette 搜索防抖；Symja TeX 长度上限；ToolCores 二项/超几何大结果截断（Dart UI 同步）；McpProtocol 历史截断；Console 历史落盘后台（部分：load 仍主线程）、输出 entries 上限；PlotView 网格 Paint 复用（low 顺手）。
- test/maintainability（3）：`build.gradle.kts` golden 作为 Test 输入；`native-ci` parity 强制重跑；report 分支 force push（部分：历史分支仍积累）。

未修（留给 8b）：
- MCP 安全两项（拍板）；McpServer 并发上限；PlotSampler 与 SymjaEngine 共用 evaluator + 超时；Console defs 恢复与 TeX 渲染；Calculator/Console 历史 load/FunctionCatalog 主线程；Console 条目增量渲染；EditView 选区清理/点击时机/nextArgument；Keypad display 透传、⌫ 无障碍点击、attrColor 缓存；MathRender/ChartView Paint 缓存；MathLayout 光栅抖动；TexParser 截断兜底；Dart core 的 mixed_variance/circle_equation/convolution/vector_normal/symmetry/regression 校验；formatNumber 12 位格式对齐；Settings 签名/备份规则；workflow action SHA pin / Dart 版本 pin / versionCode 动态化；build.gradle release keystore 缺失 fail-fast。

### 断言 / golden
- 新增 `UpdateCoreTest` 2 条（jsonNull 字段、64 位版本段）、`ExprDocCodecTest` 1 条。
- golden 工具用例 +10（hypergeometric +2、bisection +3、cycleColoring +2、groupAllocation +1、cuoWeiXiangJian +2），总数 75；golden version 仍为 2。
- 修改测试只新增，无放宽既有断言。

### CI 证据
- `f3a4eb0`：Native (Android) CI run `49393261872` success —— 135 个 JVM 单测全绿（0 failed），assembleDebug 24.52 MB（25,713,966 字节）。
- `f3a4eb0`：Analyze & Test run `49393262885` success（Flutter 273 条测试 + golden 生成全绿）。
- 修红：`ace5065` Native run `49390469830` 红（KeypadView R 引用未加包名，`0aa171d` 修）；`0aa171d` Native run `49391963869` 红（ConsoleActivity 漏 `persistHistory`/状态恢复方法，`f3a4eb0` 修）。
- 本机无 Android SDK/设备：未做本地 gradle、未装机、未目视确认。

### 下一批（8b）接法
1. 先请老板拍板 MCP 绑定/鉴权（决定是否与 Flutter 同步改）；拍板前不改行为。
2. 按上面「未修」清单逐项：先修 bug 类（Console defs、EditView 交互、PlotSampler 共用 evaluator、Dart core 校验），再性能（资源缓存、主线程 IO），最后 low。
3. Release 证据缺口：assembleRelease + 体积/签名校验、workflow action SHA pin；本机继续只认 CI。

## 2026-12-15 · 批次 8b：release 构建 + R8 + <10 MB 体积闸门 + 发布签名交接

### release job（`.github/workflows/native-ci.yml`）
- 触发：job 级 `if: (push || workflow_dispatch) && refs/heads/rewrite/android-native`；PR 不跑，不吃 Secrets。
- 签名还原：与 `build-apk.yml` 同一组 Secrets（`ANDROID_KEYSTORE_BASE64` / `ANDROID_KEYSTORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`）。写 `native/app/key.jks` + `native/key.properties`（键名照 `build.gradle.kts`：`storeFile=app/key.jks`、`storePassword`、`keyAlias`、`keyPassword`；Gradle 的 `rootProject` 是 `native/`，`storeFile` 也走 `rootProject.file(...)`）。缺任一 Secret 直接失败，不回退 debug 签名。
- JDK 21（不是 17）：AGP 9.3.1 的 `lintVitalAnalyzeRelease` 调 Java 21 的 `List.removeLast()`，JDK 17 下 `NoSuchMethodError`（run `49398603620`）。保留 lint 闸门而不是关 lint；`jvmTarget` 仍是 17。
- 构建命令：`gradle --no-daemon -p native --no-build-cache --rerun-tasks -PenableR8=true :app:testDebugUnitTest :app:assembleRelease`（仓库没有 gradle wrapper，用 setup-gradle 提供的 gradle；等价于在 `native/` 下 `./gradlew assembleRelease -PenableR8=true --no-build-cache` 并同时跑 JVM 单测）。
- 体积闸门：打印 `dex/res/assets/other/lib` 压缩后分项 + 大条目；`file-size >= 10,000,000` 时 Python `sys.exit(1)` 让 job 红。`badging` 校验 package / versionCode > 2018 / 非 debug / 非 debuggable；`apksigner verify --print-certs` 的 signer SHA-256 与 `key.jks` 比对。
- 交接：成功后 `release-handoff` 把 `app-release.apk` + `apk-size.txt` + `badging.txt` + `README.txt` orphan force-push 到 `native-release`（不覆盖 `native-apk`；`native-apk` 仍只放 debug）。失败时 report job 推 `native-failure-<run>`。

### 体积（实测，非估算）
- 首轮 `-PenableR8=true`（`isMinifyEnabled` + `isShrinkResources` 生效）即过闸门；未再启用 R8 fullMode / 资源 locale 裁剪 / 依赖瘦身。
- release APK：**9,318,723 字节**（9.32 MB decimal；`< 10,000,000`，余量 681,277 字节）。
  - 分项（压缩后）：dex 6,655,268 / res 220,626 / assets 710,617 / other 1,417,559 / lib 0。
  - 大条目：classes.dex 3,486,172；classes3.dex 3,089,005；classes2.dex 80,091；`assets/org/hipparchus/random/new-joe-kuo-6.21201` 692,362；`resources.arsc` 580,884。
- 对照 debug APK（同批 native job）：25,713,966 字节（dex 22,439,733 / other 1,883,557 / assets 709,060 / res 301,920）。R8 + shrinkResources 相对 debug 净减 16,395,243 字节（-63.76%）。
- 无 native `.so`（lib 0，通用单包，无 `--split-per-abi` 也可装 arm64）。
- R8 生效证据：`mapping.txt` 81,167,680 字节（job 断言非空）。
- `proguard-rules.pro` 零改动；218 函数审计基线不变；未新增依赖；Dart 侧零改动。
- 未用手段（一次过闸门，按「先量后砍」停手）；后续若需再压：R8 fullMode（预计 0.3–0.6 MB）、`resourceConfigurations` 限 `zh`/`en`、`packaging.resources.excludes` 清 `doc/`、`OSGI-OPT/`、`colors.txt` 等 jar 元数据；AppCompat/Material → 纯 Activity 仅做方案不动。

### 签名 / 覆盖安装
- `apksigner verify --print-certs` 通过（v2 true；v1/v3 false 为当前配置）；签名证书 SHA-256 `50fb4b765285b39043df401833f3110c5fbf6678e80db05925e3ed1a99a64c55`，DN `CN=nonvioce, OU=Unknown, O=Unknown, L=Unknown, ST=Unknown, C=CN`。
- 与 CI 还原的 `native/app/key.jks` SHA-256 完全一致（`match=true`）；与 `build-apk.yml` 共用同一组 Secrets，因此与 beta.10 为同一把发布 key。
- badging：`com.nonvioce.cal`、versionCode 2019（>2018）、versionName `1.2.0-beta.11-native.1`、非 debuggable。
- 结论：理论/口径上可覆盖安装 beta.10（同包名、同发布 key、versionCode 2019 > 2018）；本次未下载 beta.10 APK 做逐字节证书比对（NAS 无 GitHub token/无 apksigner），以同一组 Secrets + key.jks 比对为证据。

### 218 函数审计
- 未受影响：本批未改 `symja-audit/**`、`android/**`、`lib/symja_functions.dart`；最近一次 run `symja-audit-log-49226252582`，`AUDIT SUMMARY: fail=0/218`。

### CI 证据
- `6c1fdd6`：Native (Android) CI run `49402058000` success —— native job（debug）与 release job 均 success；两 job 各 135 个 JVM 单测全绿（0 failed/errors/skipped）；debug APK 25,713,966 字节；release APK 9,318,723 字节通过闸门 + 签名比对；`native-release` 交接分支已生成（commit `6c1fdd6`、run `49402058000`）。
- 修红：run `49398603620`（`542ba27`）release 红 —— JDK 17 下 `lintVitalAnalyzeRelease` `NoSuchMethodError: java.util.List.removeLast()`；`84efb3a` 将 release job 改 JDK 21。run `49400170894`（`84efb3a`）build 成功、APK 9,318,723 字节已过闸门，但签名比对正则未匹配新版 apksigner 的 `V2 Signer: certificate SHA-256 digest` 误红；`6c1fdd6` 兼容后绿。
- Analyze & Test：同 SHA 触发（Dart 未改，Flutter 273 基线不变）；成功不推日志分支，git-only 通道无法回传其 run 号。
- 本机无 Android SDK/设备：未做本地 gradle，未真机安装/目视。

### 下一轮接法
1. 若要再压体积，按上面「未用手段」顺次开，每层复测并保留 218 audit + 135 JVM 证据。
2. 真机安装 `native-release` 的 `app-release.apk` 覆盖 beta.10，确认启动/求值/退出正常。
3. 其余 8a 未修清单（MCP 绑定/鉴权拍板、medium/low）继续。

## 2026-12-15 · 批次 9a：设置闪退 + MCP 仅本机 + 工具精确/近似

### P0 设置页闪退根因
- 根因：`SettingsActivity.buildPortField()` 给 `TextInputLayout.addView` 传了裸 `ViewGroup.LayoutParams`。
  Material 1.12.0 `TextInputLayout.addView` 把该 params 原样交给内部 `inputFrame`，随后
  `updateInputLayoutMargins()` 强转成 `LinearLayout.LayoutParams`（继承自 LinearLayout 的嵌套类型），
  运行即 `ClassCastException: ViewGroup$LayoutParams cannot be cast to LinearLayout$LayoutParams`。
- 证据：Material 1.12.0 sources（updateInputLayoutMargins / addView）+ release APK dex 中
  `onCreate` 确有 `new ViewGroup$LayoutParams; addView(View, LayoutParams)` 调用。
- 修法：改传 `LinearLayout.LayoutParams`；新增 `SettingsActivityLayoutTest` 源码契约断言。
- 全页自检：仅 SettingsActivity 使用 `TextInputLayout`；About/Tools/Console 的 MaterialToolbar /
  MaterialButton / ScrollView / LinearLayout 无同类强转。

### MCP 仅本机
- `McpServer` 改 `NanoHTTPD(McpBindPolicy.BIND_ADDRESS, port)`，`BIND_ADDRESS = 127.0.0.1`。
- CORS 只回显本机 http(s) Origin（localhost / 127.0.0.1 / ::1），不再下发 `Access-Control-Allow-Origin: *`；
  非本机来源不带该头。端口校验与 JSON-RPC 行为不变。
- 设置页状态区与 helper 文案标注「仅本机可访问（127.0.0.1）」；`mcpPort` 逻辑不变。
- 新增 `McpBindPolicyTest` 3 条（回环绑定、CORS 白名单/拒绝外网、源码不含通配头）。

### 工具精确 + 近似
- `ExactApproxFormatter` 新增 `sameValue`（对齐 Dart `_sameValue`，1e-9 容差）与
  `rowsFor(label, expr, digits)`：精确一行，数值不同再出 `label（近似）` 一行。
- `ToolsActivity` 结果区接通：标签含「（近似）」的行用 `colorOnSurfaceVariant()` + 13sp；
  位数读 `AppSettings.approxDigits`。Symja 精确路径异常回退原数值行（exactRowsOr）。
- 已接通（对照 Dart 标签）：直方图统计（均值/方差/中位数/百分位数）、卡方检验（K²）、
  混合方差（总均值 μ/混合方差）、二项分布（期望 EX/方差 DX）、超几何分布（期望 EX/方差 DX）、
  错位相减法（A/B 精确+近似）；分组分配标签顺序对齐 Dart（方案数 -> 斯特林数）；
  整数结果（n 边形染色/分组分配）精确==近似只出一行；二分法/线性回归/绘图保持 Dart 口径。
- 新增断言：`ExactApproxRegressionTest` 增 1/3、Sqrt[2]/2、整数结果单行共 3 条。
- 说明：分布表逐项概率、圆的方程/对称变换/卷积分布的精确化本轮未全量迁移，留 9b。

### 未完成 / 下一批
- 9b：键位与显示区按参考仓库重做；工具逐项概率与几何 withApprox 全量对齐；CI 结果回填。

## 2026-12-15 · 批次 9b：修红 McpBindPolicyTest + 主界面键位/显示区重做

### 修红（先于正题）
- 根因：`McpBindPolicyTest.kt` 用了 `map(::java.io.File)`（Kotlin 不支持全限定构造引用，
  引发级联重载歧义/未解析引用）。改为 `import java.io.File` + `.map { File(it) }`，
  断言内容不变。`4d79108`：
  - `Native (Android) CI` run `49424534067` success；`Analyze & Test` run `49424534165` success。

### 参考来源 → 学什么（只读结构，未复制 GPL 代码/布局/drawable/字符串）
- **HiPER 10.3.3 反编译**（`REPORT.md`、`messages.properties/zh`、`res/layout/activity_calculator.xml`、
  `android_os/*` 自绘控件）：
  - 真界面是自绘（activity_calculator.xml 仅空壳；自绘类在 android_os，尺寸常量混淆在 `cha.b.HiPER(dp)` 中）；
  - 功能分区从 `command.group.*` / `command.name.*` / `buttonGroup.*` 取：第二功能 `SECOND_FUNCTION`、
    `CLEAR`/`BACKSPACE`/`CHAR_LEFT`/`CHAR_RIGHT`/`RESULT`/`HISTORY`/`ANSWER`、数字/四则/括号/幂与对数/
    三角/组合/变量与存储/微积分与极限等分组；
  - 键位结构：8 行 × 5 列格；顶部编辑控制（⇧、⌫、CLR），右侧运算符列，右下 ✓；
  - 显示区输入/输出两级层级（表达式行在上、结果行在下，结果字号显著更大）。
  - 说明：反编译资源里 `colors/styles/dimens.xml` 基本是 AppCompat 默认，没有可读的 HiPER 品牌尺寸；
    尺寸按结构比例与参考仓库公开常量定值。
- **qalculate-android**（GPL-2.0，只读）：
  - `KeypadDefinition.kt` / `Keypads.kt`：多 `KeypadSection` + 分页（Basic / Advanced），键位按行列网格排列；
  - `CalculatorKeyButton.kt`：键帽按角色取色（NUMBER / OPERATOR / SYSTEM），
    `KeyDefaults.Shape = RoundedCornerShape(6.dp)`，行间距 `6.dp`（preview Row spacing）；
  - `CalculatorScreen.kt`：`TabPanel` 切换键面 + 顶部 `AuxiliaryBar` 光标左右/历史前后。
- **Calculator-You**（GPL-3.0，只读）：
  - `fragment_calculator.xml`：右侧运算符列 ÷ × − + =、`ViewPager2` 分页、单位外边距 6sdp、
    science 切换按钮 48dp、backspace 在等号旁；`colors.xml` 每套主题一组 MD3 角色（仅确认角色命名，不取色值）。

### A. 显示区（`activity_calculator.xml` + `CalculatorActivity.kt` + `DisplaySpec.kt`）
- 三层结构（HiPER 输入/输出层级）：`historyPreview`（上一结果/历史，13sp、右对齐单行、有历史才显示，
  无历史时 GONE，原因：尚无已提交记录）→ 表达式行（自绘 `EditView`/ExprDoc，24sp，右对齐 + 外层
  横/纵 ScrollView）→ 结果行（自绘 `TexView`/TeX，34sp，横 + 纵双向 ScrollView，不缩字号）。
- 不再包 `EditText`、移除旧的 `sourceLine` 调试行（已无引用）。
- 字号依据：表达式 24sp 在要求 22–28sp 区间内；结果 34sp ≥32sp，结果/表达式 ≈1.42，
  对应 HiPER「结果明显大于输入」的层级；历史预览 13sp 作弱化辅助行。
- 纵向比例：显示区 `weight=1`、键面 `weight=2.6`（显示占 27.8%，在 HiPER 竖屏约 1/4–1/3 区间；
  `DisplaySpec.displayHeightShare` 纯函数可测）。输入/结果视口 `minHeight=72dp` 仍可滚动。
- 配色：XML 全用 `?attr/colorSurfaceVariant` / `colorOnSurfaceVariant`，结果用 `MathPalette` 语义角色
  （onSurface/primary/outlineVariant/surface）；E-Ink 由 `applyEInk` 覆盖白底黑字，`historyPreview` 黑字，
  系统栏仍走 `WindowAppearance.applySystemBars`。

### B. 键位（`keypad/CalcKeypad.kt` + `keypad/KeypadView.kt`）
- 两页分面（`CalcKeypad.pages`）：基本（`basic`）与科学（`scientific`），页内均 8 行 × 5 列；
  `CalcKeypad.rows` 保留为基本页别名以兼容既有调用。
- 基本页：左侧 0..2 列为 7-8-9 / 4-5-6 / 1-2-3 数字区，底行 0/.；0..3 列含括号、变量 x/y/a/t/n、
  常量 e(⇧π)、π/∞/i、√(⇧|x|)、^、/、!、逗号、方向键、ANS、⇧；右侧第 5 列：
  R1 ⌫、R2 CLR、R3 ÷、R4 ×、R5 −、R6 +、R7 %、R8 ✓（右下角提交，唯一 ACCENT）。
- 科学页：Σ(⇧∏)、d/dx(⇧∫)、lim、solve(⇧nsolve)、sin/cos/tan(⇧asin/acos/atan)、ln(⇧lg)、
  C(⇧P)、|x|、√、^、Sinh/Cosh/Tanh/Exp、数字与括号、右侧 ÷×−+ 与 ✓；函数集对照
  `lib/symja_functions.dart` 与 Flutter `lib/calculator_page.dart`，未自造函数。
- ⇧ 第二功能层：`KeypadState` 纯状态机，一次生效（`effective()` 后 `consumeShift()`），切页自动清零；
  `KeypadView` 用同一状态机渲染。
- 键帽/交互：圆角 6dp（qalculate KeyDefaults.Shape）、间距 6dp（qalculate Row spacing / Md3Space.space75）、
  外边距 6dp（Calculator-You 6sdp 比例）、最小高度 48dp（MD3 触控目标；分页标签条高 48dp）；
  按下态 `setRippleColor` 用前景色 12% MD3 state layer；⌫ 长按连删 400ms/55ms 保留。
- 配色仍四层语义角色（NUMBER/OPERATOR/FUNCTION/ACCENT → surfaceContainerLow/surfaceContainerHigh/
  secondaryContainer/primary 对应前景色），无字面 hex；E-Ink 白底黑字 + 统一 1dp 黑描边，
  仅强调键与激活 ⇧ 黑底白字。

### C. 改动文件 / 断言
- 改：`CalculatorActivity.kt`、`keypad/CalcKeypad.kt`、`keypad/KeypadView.kt`、
  `res/layout/activity_calculator.xml`、`test/.../keypad/CalcKeypadTest.kt`；
  新增：`ui/DisplaySpec.kt`、`test/.../ui/DisplaySpecTest.kt`。
- `CalcKeypadTest`：保留原 5 条断言（按新结构扩展覆盖所有页并更新注释说明）；
  新增 8 条（分页非空、每页 8×5/id 唯一、每页唯一 ✓ 强调、基本页数字区与右侧运算符列、
  科学页函数集、⇧ 一次生效、切页清 ⇧/索引钳制、6dp 圆角/间距与 48dp 触控目标）。
- `DisplaySpecTest` 新增 6 条（字号层级与比例、显示区占比 22–33%、视口/内边距为正、
  布局 XML 三层与双向滚动/无自动缩字号、Activity 接入 DisplaySpec/分页/历史预览、
  KeypadView state layer/48dp/无 hex 契约）。
- 本批新增 14 条 JVM 断言；全量 JVM 单测 162 条（failures=0 errors=0 skipped=0）。

### CI 证据 / 体积（`bb7296e`）
- `Native (Android) CI` run `49426080631` success（native + release + handoff/report 全绿）；
  `Analyze & Test` run `49426080554` success（Dart 未改）。
- JVM 单测：tests=162 failures=0 errors=0 skipped=0。
- debug APK：**25,728,202 字节**（24.54 MB dex 22,453,825 / res / assets / other；`native-apk` 已更新）。
- release APK：**9,323,283 字节**（9.32 MB decimal，<10,000,000，余量 676,717 字节；R8 + shrinkResources
  生效；`apk-size.txt` 分项 dex 6,659,680 / res 220,671 等；发布签名 SHA-256
  `50fb4b76…a64c55` 与 key.jks 一致；versionCode 2019）。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上体积/测试/签名均来自 CI 产物分支。

### 未完成 / 下一轮接法
- 真机目视待老板验证：键帽视觉比例、显示区/键面上下占比、分页标签触感、E-Ink 实际观感。
- HiPER 自绘控件内部像素常量因 R8 混淆/字符串加密未能逐值提取；若需更精确复刻，可后续反混淆
  `cha.b.HiPER(dp)` 资源比例或真机截图测量后调 `DisplaySpec`/`KeypadSpec`。
- 工具页 9a 遗留的分布表逐项概率、几何 withApprox 全量迁移仍留待后续批次。


## 2026-12-15 · 批次 9c：顶栏图标条 + 键位去重/两页对齐 + 工具独立导航页

### 已完成（待 CI 验证）
- **除号/分数线去重**：基本页移除重复的 `/`（FRAC）键，两页只保留运算符列 `÷`（`KeyAction.FRAC`）；
  `^`/`/` 表达式模型不变，分式结构化输入仍走 `÷`。`CalcKeypadTest` 新增唯一 FRAC 入口断言。
- **两页共有键坐标一致**：基本/科学页共享数字 0–9、`.`、`±`、`(`、`)`、`√`、`^`、`÷ × − +`、`,`、`%`、
  `⌫`、`CLR`、`✓`、`⇧`；科学页只在非共享格放 Σ/d/dx/lim/solve/sin/cos/tan/ln/C/|x|/Sinh/Cosh/Tanh/Exp。
  新增 `sharedKeysKeepSameCoordinatesAcrossBasicAndScientificPages` 逐格按 key.id 比对坐标。
- **顶栏图标条**：`activity_calculator.xml` 删 `app:title`，改用 `NavRailView`（44dp）；删除 `menu/calculator.xml`
  与 `onCreateOptionsMenu/onPrepareOptionsMenu/onOptionsItemSelected`。收起只有一个菜单图标，展开向右
  滚动出 5 图标（工具/控制台/MCP/设置/关于，顺序同 Flutter main.dart，contentDescription 无障碍）；
  右侧纯图标精确/近似切换（"="/"≈" + secondaryContainer 激活态 + 无障碍描述）与函数面板图标。
  MCP 入口弹状态/启停/进设置对话框；历史入口保留在控制台顶栏图标 + 主界面历史预览点击。
- **工具独立导航页**：新增 `ToolCatalog`（17 项对齐 Dart `kTools` 名称/顺序/关键词）与 `ToolsHomeActivity`
  （顶部搜索框支持拼音首字母 + 两列卡片 图标+名称 + 空态提示 + 点卡片按名称进 `ToolsActivity`）。
  `ToolsActivity` 名称对齐 kTools（统计图表/三点法向量），支持 `EXTRA_TOOL_NAME` 定位工具。
- **新增测试**：`CalcKeypadTest` +2、`ToolCatalogTest` 3、`TopBarToolsNavTest` 4；更新 `shiftLayerIsOneShot`
  从按坐标取 sin 改为按标签定位（版式调整）。

### 首轮 CI 修红（run 49434883772）
- 编译 4 错已修：`Typeface.MEDIUM` 不存在（改 BOLD）；`ConsoleActivity` 缺 `com.nonvioce.cal.R` 导入；
  `NavRailView` 的 `fillViewport` 改掉（默认 false）、`HorizontalScrollView.LayoutParams` 改 `FrameLayout.LayoutParams`。
- 同时收口 UI：收起图标条时保留滚动容器占位，右侧两个动作仍钉最右；`ToolsActivity` 标题改「工具」。

### 第二轮修红（run 49435991457）
- 编译通过，171 个单测中仅 `TopBarToolsNavTest.mainTopBarHasNoTitleTextAndUses44dpIconRail` 红：
  用 `mainFile()` 断言已删除的 `menu/calculator.xml`，helper 在文件不存在时抛错；改为可空查找 `findMainFile() == null`。
- `CalcKeypadTest` 新增 2 条 + 原 13 条全绿；`ToolCatalogTest` 3 条全绿；其余 4 条 TopBar 断言绿。

### CI 证据 / 体积（HEAD 26a3b2c，提交信息带 [skip ci] 仅为回填文档）
- `Native (Android) CI` run `49436986947` success（native / release / handoff / release-handoff / report 全绿）；
  `Analyze & Test` run `49436986880` success（Dart 未改）。
- JVM 单测：**tests=171 failures=0 errors=0 skipped=0**（9b 基线 162 + 本批新增 9：
  CalcKeypadTest +2、ToolCatalogTest 3、TopBarToolsNavTest 4；另更新 shiftLayerIsOneShot 取键方式）。
- debug APK 来自 CI native 产物（体积可查 native-apk 分支）；release APK：**9,352,565 字节**
  （9.35 MB decimal，<10,000,000，余量 647,435 字节；R8 + shrinkResources 生效）；
  versionCode 2019 / versionName 1.2.0-beta.11-native.1；发布签名 SHA-256 `50fb4b76…a64c55` 校验一致。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支。

## 2026-12-15 · 批次 9d：工具全量对齐（一）— parity 矩阵 + 通用基建 + 统计 7 工具收口

### 已完成（待 CI 验证）
- **`native/docs/TOOL-PARITY.md`**：17 个工具逐条从 Dart 源码核出的输入/输出/精确近似/TeX/图表矩阵；
  共记缺口 73 项，本批补 30 项，余 43 项列明给 9e（卷积/二分法/绘图三类的交互重构是大头）。
- **通用基建**：新增 `tools/ToolRow.kt`（label + text + tex，对齐 Dart `ToolText`）；
  `ExactApproxFormatter` 增加 `richRowsFor`（精确行带 TeX，近似行无 TeX，相等只留一行）、
  `exactApproxList`（分布表逐项 `精确 ≈ 近似`）、`withApprox`、`decimal`（按 `approxDigits` 截位）。
- **结果区 TeX**：`ToolsActivity` 每条结果 = 标签 + 值；有 TeX 用 `ui/TexView`（不缩字号、超宽横向滚，
  解析失败退回纯文本），图表补卡片标题行。
- **统计 7 工具**：直方图（误差文案带当前值、边界标签取 Symja 原文、`请填写左端点 a 和组距 d`）、
  回归（10 行数值按约定位数截位）、卡方（`_need` 文案 + TeX + 图表标题）、混合方差（TeX）、
  统计图表（逐行增删：默认 5 行 `数据1..5`=10..50、`添加数据`/`删除数据`、仅图表输出、折线 `直线/光滑曲线`）、
  二项/超几何（EX/DX 带 TeX；逐项 `P(X = k)` 用 `withApprox`；截断 200 项文案 + 截断不给图）。
- **新增测试** `ToolParityBatch9dTest`（16 条）：7 个统计工具各自「精确 + 近似 + TeX」断言、
  逐项概率 `withApprox`、列表解析、golden 分布概率逐项在 [0,1]、UI 源码接线断言。
- 本机无 Android SDK/设备：未本地构建/未目视；以下 CI 证据由 push 后回填。

## 2026-12-15 · 批次 10：键位仿照 Qalculate 设计（自写实现）+ 体积再压缩

### A. 键位设计（`keypad/CalcKeypad.kt` 纯 Kotlin 表 + `keypad/KeypadView.kt` 自绘 View）
- **参考设计参数**（只读 `Keypads.kt`/`KeyLibrary.kt`/`Keypad.kt`/`GridLayout.kt`/`CalculatorKeyButton.kt`）：
  三页键面：Basic（2×6 extended `aspectRatio=0.6` + 4×5 numpad `aspectRatio=0.8`）、
  Advanced/Scientific（3×5 secondary `0.5` + 4×7 primary `0.9`）、Keyboard（4×7 primary `0.6`）。
  行列、键坐标、`RETURN` 跨 2 列（基本页 `(3,3,1,2)`、primary `(3,5,1,2)`）、
  `aspectRatio` 全部与参考一致；键帽圆角 6dp、间距 3dp（参考 Keypad/GridLayout 的 3dp）。
- **动作映射**：`÷`→FRAC、`^`→POWER、`√`→SQRT、`E`→新增 `KeyAction.SCIENTIFIC`
  （`ExprDoc.insertScientificMarker` 把 E 并入数字字面量，支持 `2E3`/`1.5E-4` 与退格）；
  `↵`→COMMIT、`⌫`→BACKSPACE、`CLR`→CLEAR、sin/cos/tan/ln→FUNCTION、`∫/Σ`→BIG_OP、
  `dx`→FUNCTION_PREFIXED(D)、`i`→I、`∞`→Infinity；变量/前缀/单位/复数键为候选选择键（长按列表），
  sin/ln/π/%/Σ/∞ 等长按第二功能照参考保留。没有删任何设计里的键。
- **自绘 View**：`KeypadView` 纯 Canvas 绘制 section 网格（格高=格宽×aspectRatio，跨列占多格）、
  MD3 语义角色配色（NUMBER/OPERATOR/SYSTEM，取属性不取参考色值）、E-Ink 白底黑字+1dp 黑描边、
  12% state layer 按下态；TabPanel/Switch 形态分页（当前页胶囊→点击展开全部页→选中收起）。
- **共有键断言**：`sharedKeysKeepSameCoordinatesAcrossBasicAndScientificPages` 保留并更新。
  参考 Basic（2×6+4×5）与 Advanced（3×5+4×7）本身网格不同；新结构在共享同一 primary section 的
  科学页/键盘页上逐键断言 27 个共有键坐标完全一致，并校验基本/科学页共有键复用同一 key.id/动作。
- **新增测试**：`CalcKeypadTest` 17 条（分区尺寸/比例/坐标/跨列/动作/候选/长按/分页/几何/共有键），
  `ExprDocScientificTest` 3 条。

### B. 体积压缩（release APK，CI `apk-size.txt` 实测）
- A 键位提交后基线（`6b0d160`，run `49462619114`）：**9,358,369 字节**（tests=193）。
- 第 1 刀 R8 full mode（`fa6e45c`，`android.enableR8.fullMode=true`，run `49463869770`）：
  **9,358,369 字节（0 字节变化；配置保留，AGP 9/R8 已达等效激进裁剪）**。
- 第 2/3 刀（`eab32d7`，run `49464753034`）：**8,460,713 字节**（-897,656 字节，8.46 MB decimal，
  余量 1,539,287 字节；tests=193 failures=0）。拆分：
  - 资源 locale 裁剪（`zh`/`en`）+ 删 16 条无引用旧字符串：`resources.arsc` 583,240 → 411,588
    （-171,652 字节）；
  - jar 元数据清理（`doc/**`、`OSGI-OPT/**`、`colors.txt`、`kotlin-tooling-metadata.json`、
    `**/*.version`）：旧 APK 中 1,243 个条目压缩体积和 560,195 字节，加上 ZIP 目录/头缩减，合计
    约 -725 KB；`META-INF/services`、log4j 配置、nanohttpd mimetypes、xsd 未排除。
- 依赖评估方案见 `native/docs/SIZE-PLAN.md`（Material+AppCompat 估 0.9–1.3 MB，本批不改依赖）。
- 未改功能/minSdk/versionCode（仍 2019）；本机无 SDK/设备，未本地构建/未真机目视。

## 2026-12-15 · 批次 9e：工具全量对齐（二）— 剩余 10 工具 43 项缺口收口

### 已完成
- **`tools/ToolPageLogic.kt`**（新增，纯 Kotlin + Symja，无 Android 依赖）：
  `computeCuoWeiRows` / `computeConvolutionRows` / `computeGroupAllocationRows` /
  `computeCycleColoringRows` / `computeSymmetryRows` / `computeCircleEquationRows` /
  `computeVectorNormalRows` / `computeBisectionRows`，以及 `polyEqualsZero` / `cuoWeiFormula` /
  `parametricEquationText` / `PARAMETRIC_PRESETS` / `functionPlotFailureRows` 等页面层函数；
  与 Dart 页面逐条对齐字段校验文案、Symja 表达式原文、输出 label 顺序、`exactAndApprox` /
  `withApprox` 规则与 TeX。
- **10 个工具**：
  - 数值几何 8：错位相减法（Sₙ 公式行 + 条件近似行 + 3 处 TeX + `_need`/q=1/m 文案）、
    卷积分布列（X/Y 逐行增删与编号 label、空栏/概率和文案、`withApprox` 逐项与概率总和、去掉柱图）、
    分组分配与 n 边形染色（Symja 公式 `exactAndApprox` + TeX + 斯特林数原文）、
    对称变换（`对称点` 单行、`对称直线方程` + TeX + 条件近似行、退化文案带当前 A/B）、
    圆的方程（`圆的一般方程` + TeX、D/E/F/圆心/半径 `withApprox`、共线 `结果` 分支）、
    三点法向量（`Cross[AB, AC]` 原文 + TeX + `说明` 行、空输入按 0）、
    二分法求根（任意 `f(x)` + 默认值 + autoRun、迭代过程行、`_fmt6`、全套校验文案）。
  - 绘图 2：函数图像绘制（1–5 个函数增删 + `RangeSlider` 横/纵轴范围 -50~50 默认 -10~10、
    `绘制` 按钮 + autoRun、chart label `函数图像`、`未能绘制的函数` 行、去掉多余元信息行）；
    参数方程绘图（4 个预设按钮 / `方程` 行格式 / chart label `参数方程图像` / hint+autoRun）；
    曲线与断点仍走既有 `PlotView` / `PlotCore` / `PlotSampler`。
  - 统计图表雷达 <3 的两行提示 `雷达图需要至少 3 个数据点` / `请添加更多数据`（ChartView 补第二行）。
- **`native/docs/TOOL-PARITY.md`**：剩余缺口 43 → 0，逐工具记录 9e 补齐项。
- **golden**：`parity/bin/generate_golden.dart` 的卷积用例补页面原始文本字段 `xValuesRaw` 等；
  `ToolParityBatch9eTest` 读 golden 逐项校验卷积取值/概率/概率总和、分组分配 ways/Stirling、染色方案数。
- **新增测试** `ToolParityBatch9eTest`（21 条）：覆盖 10 个工具的输入校验 / 输出 label 顺序 /
  精确+近似 / TeX 非空，以及 UI 接线和雷达提示源码断言。
- 首轮 CI 修红：run `49468920340`（`914cc19`）编译失败 —— `ToolPageLogic.texNum` 用了不存在的
  `Regex.firstMatch`，改 `matchEntire`（`96a1a4f`）。
- 第二轮 CI 修红：run `49469621135`（`96a1a4f`）编译通过、214 测试中仅
  `cuoWeiRowsMatchDartOrderAndApprox` 红 —— 测试里把 `vb=0` 的 B 期望误写成 `0`，实际 Symja 算得
  `B = -3/4`（公式 `(3/2·n - 3/4)·3^n + 3/4`），修正断言（`5716872`）。
- CI 证据（`5716872`）：
  - `Native (Android) CI` run `49470539806` success（native / release / handoff / release-handoff / report 全绿）；
  - `Analyze & Test` run `49470539987` success（1m17s，Dart 仅改 parity 生成器用例字段）；
  - JVM 单测：**tests=214 failures=0 errors=0 skipped=0**（9b 基线 193 + 本批 `ToolParityBatch9eTest` 21 条）；
  - golden 生成成功（version 2；`parity/build/golden.json` 已随 report 分支回传）；
  - release APK：**8,470,737 字节**（8.47 MB decimal，<10,000,000，余量 1,529,263 字节；
    较上一批 8,460,713 字节 +10,024 字节；R8 + shrinkResources 生效；发布签名 SHA-256 与 key.jks 一致）；
  - debug APK：24,603,422 字节；versionCode 2019 / versionName 1.2.0-beta.11-native.1。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支。

## 2026-12-15 · 批次 11b：老板确认键位 + 近似模式 ln(9) 修复 + 1:1.6 布局

### A. 键位（`keypad/CalcKeypad.kt`、`keypad/KeypadView.kt`）
- 改为**单页科学键面**（`pages` 只有 `scientific`）：次级 3×5 + 主区 4×7，无分页、无 ⇧；
  第二功能全部走长按。键位逐格按老板确认稿落地，未自行增删。
- 删除：单位/前缀选择键（Giga/Ampere/Kilo/Meter…）、`E`、`)`、`%`、`_`、独立 `=`、`⇧`、`±`、`x⁻¹`、`!`。
- 新增：`矩阵`（插入 `{{1,2},{3,4}}`，光标落在第一个元素）、`C`（长按 `P`，Binomial/FactorialPower）、
  `←`/`→`、`ANS`（`KeyAction.ANS` 插入 `%`）、`∞` 保留；变量键长按循环 x→y→z。
- 长按：sin/cos/tan→asin/acos/atan、ln→lg、√→ⁿ√(Surd)、π→e、Σ→∏、solve→==、/.→=、C→P。
- 配色四层 `NUMBER/OPERATOR/FUNCTION/ACCENT` → MD3 语义角色；E-Ink 白底黑字 + 1dp 黑描边不变。
- 键面布局：`KeypadView` 按可用高度均分所有键行（不再用 `aspectRatio` 推格高），
  单页时标签条高度为 0，键面撑满父容器到屏幕底部。

### B. 近似模式 bug（真机复现：ln(9) 不出小数）
- 根因：`parity/SymjaMode.kt:29-35` 的 `isNumericResultText` 只接受纯数字字符；
  `SymjaEngine.kt:112-114` 用它判断是否发起近似第二段。`ln(9)` 精确结果 `Log[9]`
  （或 `2*Log[3]`）含字母，被误判成符号结果，第二段 `N[Round[...]]` 从未发起。
- 修法：新增 `isApproximableResultText`（白名单数值函数/常量 + 数字/运算符，拒绝自由变量、
  列表、`I`、`Infinity` 等）；两段式改用该判定，第二段结果再用纯数值校验兜底。
- 第二层根因（CI run `49474131372` 实测）：门禁放开后 `N[Round[Log[9],…]]` 的
  `toString()` 只有 6 位有效数字（`2.19722` / `0.841471` / `1.41421` / `0.333333`）。
  近似第二段改为 `SymjaApproxFormatter`（`INum.doubleValue()` +
  `ExactApproxFormatter.decimal(approxDigits)`），按设置位数格式化，不再吃 Symja 的短文本；
  同时关闭近似结果的 TeX 渲染，避免 TeX 里的短数字盖掉完整小数。
- 测试修正：`SymjaApproximationTest` 起初只测 `twoStage` 原始文本，未覆盖格式化；
  CI run `49474981183` / `49475318796` 仍红。现已改为走生产同款 `SymjaApproxFormatter`，
  并新增真实 Symja 值的格式化断言。当前 JVM 单测共 **219** 条（待最终 CI 回填）。
- 断言：`SymjaModeTest` 增加白名单/符号拒绝/第二段触发；新增 `SymjaApproximationTest`
  用真实 Symja 对照 `Log[9]`、`Sin[1]`、`Sqrt[2]`、`1/3`：精确模式保持符号/分数，
  近似模式分别以 2.197224577 / 0.841470984 / 1.414213562 / 0.333333333 开头。

### C. 布局（`ui/DisplaySpec.kt`、`res/layout/activity_calculator.xml`）
- 显示区 : 键面权重 = 1 : 1.6（显示区约 38.5%）；表达式 28sp、结果 40sp；
  结果仍不自动缩字号，横/纵滚动。`DisplaySpecTest` 同步断言占比、字号下限、键行无固定高度。

### CI 证据（2026-12-15）
- 最终提交 `6bb208d`；`Native (Android) CI` run **49476007749**：
  `native_result=success`、`release_result=success`、handoff/release-handoff/report 全绿；
  `BUILD SUCCESSFUL in 3m 53s`，JVM 单测 **tests=219 failures=0 errors=0 skipped=0**。
- release APK：**8,470,281 字节**（8.47 MB decimal，<10,000,000，余量 1,529,719 字节；
  R8 + shrinkResources 生效；发布签名 SHA-256 `50fb4b76…a64c55` 与 key.jks 一致）。
- `Analyze & Test`：本机无 GitHub token，拿不到 run 号；已确认没有新的 `ci-log-*`
  失败日志分支（本批只改 `native/**`，Dart 侧未改）。
- 中间红灯与修复：run `49474131372`（近似结果只有 6 位有效数字）、
  run `49474981183` / `49475318796`（集成测试未走生产格式化）；
  最终由 `SymjaApproxFormatter` 统一生产/测试路径后转绿。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支。


## 2026-12-15 · 批次 12：工具精确值逐个复核 + { } 键位 + Solve 修复 + 历史多条

### A. 键位（`keypad/CalcKeypad.kt`）
- 删除 R6C2「矩阵」键与 R7C5 独立 `e` 键，改为 `{`（`KeyAction.CHAR` payload `{`）与 `}`（payload `}`）；
  用户按 `{` `}` 自行输入 Symja 矩阵 `{{1,2},{3,4}}`。`π` 长按 `e`/`E` 保留。
- 主区第三/四行按老板稿：`( { 1 2 3 + −`、`ANS , 0 . } ↵`。
- 修正逗号键：`KeyAction.COMMA` 改为先 `EditView.nextArgument()`，成功则不插字符；否则插字面量 `,`
  （对齐 Dart `lib/calculator_page.dart:208-210` 的 `if (!_doc.nextArgument()) _doc.insert(LitNode(','))`）。
  之前原生无条件插入 `", "`，在 `Solve[□, x]` 里按逗号会多一个参数，导致解方程异常。

### B. Solve 显示根因与修复
- 实测/源码链：`SymjaEngine` 返回精确文本 `{{x->2}}`；`TexFormFactory` 对 Rule 生成的 TeX 残缺
  （只剩 `\left\{\left\{...\right\}\right\}` 空壳），`TexView` 渲染出 `{{}}`；且原生从未接
  `parity/SolutionRules.kt`（Dart `calculator_page.dart:302` 用 `parseSolutionRules(shown.text)` 逐行显示）。
- 修法：`SolutionRules.kt` 新增 `formatCalculatorResult(text, tex)`：解列表按 `solutionPlainLine` 逐行输出
  （`{{x->2}}` → `x = 2`、`{}` → `无解`），此时忽略残缺 TeX；`CalculatorActivity` 结果回调统一走它。
- 断言：`Batch12Test.solveKeyInsertsSameExpressionAsDart`（`Solve[x+5==7, x]` 文本与 Dart 一致、逗号
  nextArgument 不多参）、`solveEvaluationReturnsDartSolutionAndDisplayHidesBadTex`（JVM 实测 `{{x->2}}`、
  展示 `x = 2`、`{}`→`无解`）、`substAndSolveLongPressStayDistinct`（solve 长按 `==`、`/.→` 长按 `=`、
  SUBST 插入 `/. x -> ` 替换骨架）。

### C. 工具精确值逐个复核（17 项）
- 逐工具对照 Dart 源码（`lib/tools/*.dart` + `tool_kit.dart`），在 `TOOL-PARITY.md` 汇总表新增
  「精确值来源/实际输出样例」列并为每工具写 1 个真实样例；新增 `Batch12Test` 每工具 1 条样例断言。
- 修复真实缺口：`ExactApproxFormatter.richRowsFor` 近似行之前 `tex=null`，但 Dart `exactAndApprox`
  近似行带 `tex: approx.tex`；现用格式化后的完整小数生成 TeX（`approxTex`，科学计数法转 `\times 10^{}`）。
- 输入/校验对齐 Dart：直方图空频率/百分位/频率和改走 Dart 同款文案与 Symja 判等；二项分布补
  `n > 100000` 与 p 区间 Symja 校验（保留用户原文）；超几何/混合方差/回归补前置校验顺序，避免
  `parseNumberList` 抢先报错。
- Dart 本身无数值精确行的工具（回归 `N[Round[...]]`、二分法 `_fmt6`、统计图表/函数图像/参数方程仅图表）
  保持 Dart 行为，不自造 Rationalize；其余 12 工具逐项锁定精确串/近似规则/TeX。

### D. 显示区历史多条（`res/layout/activity_calculator.xml`、`ui/DisplaySpec.kt`、`parity/HistoryPreview.kt`）
- 历史预览由单行 TextView 改为可滚动 `historyScroll` + `historyPreview`（权重 0.75），最多显示最近
  `DisplaySpec.HISTORY_MAX_VISIBLE = 4` 条，旧→新；`recentHistoryForPreview` 纯函数取尾部并给
  `fadeIndex`（0 最新）；`HISTORY_FADE_ALPHAS` 控制越旧越淡，E-Ink 用黑白灰阶，字号固定 13sp 不缩。
- 布局：历史（上）→ 表达式（中）→ 结果（下）；高度不足历史区纵向滚动/按 `visibleHistoryCount` 截断。
- 断言：`DisplaySpecTest` 新增历史常量/权重/字号/`visibleHistoryCount`/`recentHistoryForPreview` 截断与
  fadeIndex 测试，以及 XML 权重 0.75、无 `maxLines="1"`、Activity 接线断言。


### CI 证据与 release 体积（2026-12-15）
- 最终代码提交 `d4bf722`；`Native (Android) CI` run **49519736724** success：
  `native_result=success`、`release_result=success`、handoff/release-handoff/report 全绿；
  JVM 单测 **tests=244 failures=0 errors=0 skipped=0**（原 219 + 本批 25：Batch12Test 22、CalcKeypadTest +1、DisplaySpecTest +2）。
- release APK：**8,472,729 字节**（8.47 MB decimal，<10,000,000，余量 1,527,271 字节；R8 + shrinkResources 生效；
  比批次 11b 的 8,470,281 字节 +2,448 字节）；发布签名 SHA-256 `50fb4b76…a64c55` 与 key.jks 一致，
  versionCode 2019 / versionName 1.2.0-beta.11-native.1。
- `Analyze & Test` run **49519736753**：Success（Dart 侧未改）。
- 中间红灯与修复：run `49516611986` 在 Gradle 解析 Kotlin 插件 2.4.20 阶段失败（仓库/网络瞬时，未编译）；
  run `49517910558` 为 `Batch12Test` 的 `::java.io.File` 非法构造器引用（主代码已编译过）；
  run `49518693323` 244 测仅 1 条自写断言失败（SUBST 测试漏了先按 x，按 Dart `widget_test` 修正）；
  run `49519736724` 全绿。17 个工具样例与 Solve JVM 实测断言在本批均已通过。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支
  （`native-success-49519736724`）。已本地清理临时 JRE/.tmp，不提交任何构建产物。


## 2026-12-15 · 批次 13：键位 }/, 换位 + 显示区贴合 + 历史 LaTeX + 工具精确值复核

### A. 键位（`keypad/CalcKeypad.kt`）
- 主区 R7C2 / R7C5 交换：`R7C2 = }`（`KeyAction.CHAR` payload `}`）、`R7C5 = ,`（`KeyAction.COMMA`）；
  `R6C2 = {` 不变。`CalcKeypadTest` 网格断言与新增 `braceAndCommaSwappedPositions` 锁定坐标。

### B. 显示区间隙根因与修复（`res/layout/activity_calculator.xml`、`ui/DisplaySpec.kt`）
- 根因数据：显示区在 800dp 屏上约 290dp、扣 padding 后 274dp；旧 XML 给
  `inputVerticalScroll` / `resultVerticalScroll` 各挂 `layout_weight=1.1/1.0` 且 `minHeight=72dp`。
  历史条为空时历史区 `GONE`，两项分得 274dp 的 1.1/2.1≈143.5dp 与 1/1.0≈130.5dp；单行表达式约
  35dp、结果约 50dp → 表达式视口下方空 **~108dp**，结果视口内垂直居中又空 ~40dp，输入/输出之间
  合计约 **148dp** 空白。历史可见时 0.75/1.1/1.0 同权重仍各分走大量空视口。
- 修法：表达式/结果 ScrollView 改 `layout_height="wrap_content"`，去掉 `layout_weight` 与
  `minHeight=72dp`；`historyScroll` 保留 `layout_weight=0.75`（唯一带权重子项）吃满剩余高度并可滚，
  把表达式/结果行顶到底部相邻；结果行只留 `layout_marginTop="4dp"`（MD3 最小档位 `space50`）。
  无历史时 `historyScroll=INVISIBLE` 保留占位，不产生中间空档。
- 纯函数 `DisplaySpec.stackHeights(availableDp, inputContentDp, resultContentDp)` + 常量
  `MIN_MD3_SPACING_DP=4` / `INPUT_RESULT_GAP_DP=4`；`DisplaySpecTest` 新增
  `displayStackHasNoSlackBetweenInputAndResult`（274=185+35+50+4 严丝合缝）与
  `inputAndResultUseMinimalMd3SpacingNotHalfScreenWeights`。

### C. 历史记录 LaTeX（`CalculatorActivity.kt`、`parity/HistoryPreview.kt`、`parity/SessionHistoryStore.kt`）
- `SessionHistoryEntry` 增加可选 `tex`（存档仅在非空时追加 `tex` 字段，旧 `{input,text,ms}` 三键口径不变）；
  `record` 记录 `formatCalculatorResult(...).second`（Solve 解列表无安全 TeX 时为 null，退回纯文本）。
- `historyPreview` 由单 TextView 改为纵向 `LinearLayout`：每条历史 = 输入纯文本 + `=` + `TexView`
  （同结果区 TeX/解析失败退回文本），按 `DisplaySpec.HISTORY_FADE_ALPHAS` 对行设置 alpha
  （旧条目淡显；E-Ink 用 `MathPalette.eInk()` 黑白 + alpha 灰阶）。
- 断言：`Batch13Test.historyPreviewCarriesTexAndFallsBackToPlainText`、
  `historyStorePersistsOptionalTexWithoutBreakingOldSchema`、`historyPreviewRowsRenderWithTexViewAndFadeAlpha`。

### D. 工具精确值（`tools/ToolPages.kt`、`tools/ExactApproxFormatter.kt`、`ToolsActivity.kt`）
- 把统计/分布 7 工具页面层计算抽到 `ToolPages.kt`，照抄 Dart `lib/tools/*.dart` 的表达式：
  - 二项分布 EX/DX `Rationalize[With[{n,p}, n*p] / n*p*(1-p)]`；逐项
    `Rationalize[With[{n,p}, Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,shown-1}]]]`；
    p 原样交 Symja 判 `[0,1]` 与计算（不先转 double）；截断 200 项；图表 double 来自近似串。
  - 超几何 EX/DX 同 Dart；起点 `With[{nn,mm,kk}, Max[0,kk-(nn-mm)]]`；逐项
    `With[{nn,mm,kk}, Rationalize[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], {j,start,...}]]]`。
  - 线性回归 10 行改走 Dart 同一条 `N[Round[With[{x,y}, Module[...]], 1/10^digits]]`（不再用 Kotlin
    double 冒充页面输出；double 仅用于散点/回归线）。
  - 直方图/卡方/混合方差全部 `exactAndApprox` 同款 Symja 表达式；删除 `exactRowsOr` / `distributionResult`
    的 double 回退，精确行只可能是 Symja 返回串。
  - `ExactApproxFormatter.exactApproxListOf` 直接执行 Dart 完整精确表达式；若 Symja 未把
    `Rationalize[list]` 逐项展开，回退逐项 `Rationalize`（仍由 Symja 出分数，不退回 double）。
- 二项 n=4,p=1/3 真实精确值：EX=`4/3`、DX=`8/9`；P(X=0..4)=
  **16/81, 32/81, 8/27, 8/81, 1/81**（近似 0.1975308642 / 0.3950617284 / 0.2962962963 /
  0.0987654321 / 0.012345679）。`TOOL-PARITY.md` 汇总表新增「精确值是否来自 Symja（表达式是什么）」列。
- 新增测试 17 条：`Batch13Test` 16 + `CalcKeypadTest` 1；JVM 单测总数 **261**（原 244 + 17）。
- 中间红灯：run `49528801501` 仅 2 条自写断言期望错（直方图中位数精确=近似同值按 Dart 只留一行；
  Symja 列表输出无空格 `{16/81,32/81,...}`），修正后 run `49530186719` native job 261 测全绿；
  同 run release job 因 maven.aliyun.com 返回 502 解析 `org.json:20240303` 失败（网络瞬时，未编译/未测），
  重新触发 CI 后全绿（见下）。

### CI 证据与 release 体积（2026-12-15）
- 最终提交 `4fd7876`；`Native (Android) CI` run **49531587312** success：
  `native_result=success`、`release_result=success`、handoff/release-handoff/report 全绿；
  `BUILD SUCCESSFUL in 5m 51s`，JVM 单测 **tests=261 failures=0 errors=0 skipped=0**
  （原 244 + 本批 17：Batch13Test 16、CalcKeypadTest 1）。
- release APK：**8,474,501 字节**（8.47 MB decimal，<10,000,000，余量 1,525,499 字节；
  R8 + shrinkResources 生效；比批次 12 的 8,472,729 字节 +1,772 字节）；
  发布签名 SHA-256 `50fb4b76…a64c55` 与 key.jks 一致，versionCode 2019 / versionName 1.2.0-beta.11-native.1。
- `Analyze & Test` run **49531580381**：Success（只改 `native/**`，Dart 侧未改）。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支
  （`native-success-49531587312`）。

## 2026-12-15 · 批次 14：历史式子 LaTeX + 删工具切换下拉 + 17 工具逐项 Symja 实测

### A. 历史条目的式子也走 LaTeX（`parity/HistoryPreview.kt`、`CalculatorActivity.kt`）
- `HistoryPreviewLine` 新增 `inputTex`；`historyExprToTex(input)` 复用项目已有
  `symjaValueToTex`（`solution_rules.dart` 同口径）把等号左边式子转 TeX（`1/3`→`\frac{1}{3}`、
  `Sqrt[2]`→`\sqrt{2}`），失败（如 `bad[[`、`x==1`）返回 null 退回纯文本。
- 历史预览每条改为两行：上一行式子 `TexView(line.inputTex, line.input)`、下一行 `= 结果`
  `TexView(line.tex, line.resultText)`；两段共用 `historyFontPx = HISTORY_SP * scaledDensity`，
  父行 alpha 淡显，E-Ink 走 `historyMathColors` 灰阶，`historyScroll` 纵向滚动不变。
- 断言：`Batch14Test.historyExprConvertsToTexAndFallsBackToPlainText`、
  `historyPreviewLineCarriesInputTexAndResultTex`、
  `calculatorHistoryRendersBothExpressionAndResultWithTexView`。

### B. 删掉工具页「切换工具」下拉（`ToolsActivity.kt`）
- 删除 `toolSpinner`（字段、构造、`makeSpinner(tools.map...)`、listener、`KEY_TOOL`），
  工具只从 `ToolsHomeActivity` 卡片 Intent `EXTRA_TOOL_NAME` 进入；顶栏标题显示当前工具名。
- 保留工具内部模式选择：`typeSpinner`（统计图表条形/折线/饼/雷达 + 对称模式）与
  `curveSpinner`（直线/光滑曲线）。
- 断言：`Batch14Test.toolsActivityRemovesToolSwitcherSpinner`（源码契约：无 toolSpinner / 工具列表
  Spinner；保留两个模式 Spinner）。

### C. 17 工具逐项复核（Symja 表达式原文 + CI JVM 探针实测）
- 探针实测（run `49543620257` 日志）17 工具 × 2 组，发现并修复：
  1. **回归**：原直接取 Symja 文本，`N[Round[...,1/10^10]]` 的 `toString()` 把 r 截成 `0.9759`、
     R² 截成 `0.952381`；改为 `SymjaToolEval.formattedList` 把 Symja 返回的数值对象按设置位数
     格式化 → `0.9759000729` / `0.9523809524`，整数样本显示 `2` 而非 `2.0`。
  2. **二项/超几何**：数值列改走 Dart 原文 `With[... N[Table[..., {..}], digits]]`（新增
     `hypergeometricNumericTableExpr`），不再用 `ExactApproxFormatter.exactApproxListOf` 近似；
     精确列仍走 `Rationalize[With[... Table[...]]]`。
  3. **卷积**：逐项近似照 Dart `N[Round[Rationalize[Total[...]], 1/10^d]]`；概率总和照
     `N[Rationalize[Total[...]], digits]`。
  4. **错位/对称/圆**：近似改走 Dart `N[Round[Rationalize[expr], 1/10^d]]` 原文，Symja 数值对象
     按位数格式化（`ExactApproxFormatter.evaluate` 同样改为先算该原文）。
- 结果：17 工具所有展示行均来自 Symja 表达式；`Batch14Test` 每工具锁定 1–2 组真实输出，
  `native/docs/TOOL-PARITY.md` 新增「批次 14 真实 Symja 对照表（17 工具 × 2 组）」。
- 本机无 JDK/Gradle/Dart：JVM 实测与构建证据全部来自 GitHub Actions；未做本地构建、未真机目视。

### CI 证据与 release 体积（2026-12-15）
- 最终提交 `bcb7402`；`Native (Android) CI` run **49547076854** success
  （native/release/handoff/release-handoff/report 全绿）；`Analyze & Test` run **49547076781** success。
- JVM 单测 **tests=283 failures=0 errors=0 skipped=0**（261 + Batch14Test 22）。
- release APK：**8,476,265 字节**（8.48 MB decimal，<10,000,000，余量 1,523,735 字节；较批次 13
  8,474,501 字节 +1,764 字节）；签名 SHA-256 `50fb4b76…a64c55` 与 key.jks 一致；
  versionCode 2019 / versionName 1.2.0-beta.11-native.1。
- 诊断探针提交 `b4ec892` 的 run `49543620257` 为故意失败（输出 17 工具真实 Symja 对照表），
  已移除探针测试；最终绿 run 为上述 `49547076854`。

## 2026-12-15 · 批次 15：历史条目「式子 = 结果」单行 + 条目间距 4dp

### 改动
- `parity/HistoryPreview.kt`：`HistoryPreviewLine.tex` 改为单行拼接 TeX `式子 = 结果`；
  新增 `stripTexEnvironment` 剥离 Symja 的 `flalign`/`align` 等环境包壳、对齐符 `&` 与换行符，
  `historyLineTex(inputTex, resultTex)` 任一段缺失/为空返回 null（失败条目退回文本）；
  `inputTex`、`text`、`resultText`、`fadeIndex` 口径不变。
- `CalculatorActivity.kt`：历史条目从上下两行 `TexView` 改为单行横向滚动
  （`HorizontalScrollView` + 横向 `LinearLayout`，`line.tex` 交给 `TexView`），
  不缩字号；父行继续按 `HISTORY_FADE_ALPHAS` alpha 淡显、E-Ink 走 `historyMathColors`；
  横向滚动容器保留点击打开历史对话框。
- `ui/DisplaySpec.kt`：新增 `HISTORY_ENTRY_GAP_DP = 4`（条目间纵向间距由 0dp 加大到 4dp）。
- 断言更新（需求变更 3 条）：`Batch14Test.historyPreviewLineCarriesInputTexAndResultTex`
  （断言单行拼接 TeX + 环境壳剥离）、`Batch14Test.calculatorHistoryRendersBothExpressionAndResultWithTexView`
  （断言单行 TexView/横向滚动/间距常量）、`Batch13Test.historyPreviewCarriesTexAndFallsBackToPlainText`
  （`lines[1].tex` 改为 `\frac{1}{3} = \frac{1}{3}`）。

### CI 证据与 release 体积（2026-12-15）
- 最终提交 `b48c5fb`；`Native (Android) CI` run **49560933029** success
  （native/release/handoff/release-handoff/report 全绿）；`Analyze & Test` run **49560933000** success。
- JVM 单测 **tests=283 failures=0 errors=0 skipped=0**（总数不变）。
- release APK：**8,476,597 字节**（8.48 MB decimal，<10,000,000，余量 1,523,403 字节；较批次 14
  8,476,265 字节 +332 字节）；签名 SHA-256 `50fb4b76…a64c55` 与 key.jks 一致；
  versionCode 2019 / versionName 1.2.0-beta.11-native.1。
- 本机无 Android SDK/设备：未本地构建、未真机目视；以上证据全部来自 GitHub Actions 产物分支
  （`native-success-49560933029`）。

## 2026-12-15 · 批次 16：图表专用数据也走 Symja（对齐 Dart 图表表达式）

### 改动
- 新增 `tools/ToolChartData.kt`（纯 JVM，无 Android 依赖）：照抄 Dart 图表数据表达式原文，
  用 Symja 求值后取数值：
  1. 直方图：密度 `With[{a=…,d=…,f=…}, N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]`、
     边界 `With[{a=…,d=…,f=…}, N[Table[a+i*d, {i,0,Length[f]}], 8]]`；
     Kotlin `computeHistogram` 结果仅作为解析失败兜底。
  2. 线性回归：散点 `{N[x], N[y]}`、直线两端点 `N[Round[With[{x=…,y=…}, Module[...]], 1/10^d]]`；
     不再调用 Kotlin `computeRegression` 出图。
  3. 卡方检验：各组比例 `With[{a=…,b=…,c=…,d=…}, N[{a/(a+b), b/(a+b), c/(c+d), d/(c+d)}]]`；
     不再调用 Kotlin `computeChiSquare` 出图。
- `ToolsActivity.kt` 三个图表分支接入 `ToolChartData`；`ToolPages.kt` 文字结果行不动。
- 全量扫其它图表：二项/超几何本就取 Symja `N[Table[...]]` 数值列；统计图表 Dart 本身不接 Symja
  （double 解析输入）；函数图像/参数方程走 `PlotSampler`（Symja 采样），均无需改。
- 新增 `Batch16Test`（3 条）：3 个工具各锁定表达式原文逐字符一致 + JVM 实测图表数值 +
  `ToolsActivity` 接线断言；既有 283 条断言未改弱。

### CI 证据与 release 体积（2026-12-16）
- 最终代码提交 `5caa455`；`Native (Android) CI` run **49687352835**：
  native 成功、release 成功、release-handoff 成功（native-release 交接 README 已记录
  `run: 49687352835`）；handoff/report 如有新提交以最新 run 为准。
- JVM 单测 **tests=330 failures=0 errors=0 skipped=0**（含本批 `Batch27Test` 9 条）。
- release APK：**6,353,861 字节**（6.35 MB decimal，闸门 6,750,000，余量 396,139）；
  签名 SHA-256 `50fb4b76…a64c55`；versionCode 2021 / versionName 1.2.0-beta.13。
- 本机无 Android SDK/设备：未本地构建、未真机目视；证据来自 GitHub Actions。
- `Analyze & Test` 为手动 `workflow_dispatch`，NAS 无 token 未触发；本批 Dart 改动已补
  `test/batch27_core_boundary_test.dart`（4 用例）。


## 2026-12-16 · 批次 17：体积再砍到 <5MB 研究（perf/size-5mb）

- 第 1 刀 `b7cd305`：`org.matheclipse.**` 整包 keep 改按需（反射入口 `AndroidLoggerFix`、
  `Integrate` + 可达性分析）；`symja-audit` 改引 native 规则并加入 `AuditRoot` 入口根。
  - CI：Symja 审计首轮暴露测试类不随 ProGuard 改名（`NoClassDefFoundError` /
    `NoSuchMethodError`），补 `-keepnames org.matheclipse.**` 与 `ExprEvaluator` 方法名保留。
  - 体积：release artifact zip 7,961,843 → 7,251,569（推算 APK ≈ 7,721,000；基线 8,477,617）；
    283 JVM 单测绿；修复后审计 fail=0/218（run `49597732824`）。
- 第 2/3 刀 `dba9d36`：清第三方无用资源（Hipparchus new-joe-kuo / *_fr.utf8、*.aut、*.xsd、
  commons-codec bm、tablesaw、snuggletex、chocosolver 模板、args4j、cream 等），保留
  META-INF/services 与 log4j/nanohttpd/apfloat/Symja 运行资源。
  - 体积：release artifact zip 7,251,569 → 6,329,890（推算 APK ≈ 6,739,900；
    artifact 口径较基线 -1,631,953 字节）；283 单测绿；218 审计 fail=0/218（run `49597732824`）。
  - 5,000,000 闸门已生效：native CI run `49598065102` 在体积闸门失败（预期，当前约 6.74 MB）；
    失败注解因 GitHub 匿名 API 限流未能取到精确 APK 字节，报告中的 APK 字节由 artifact zip
    尺寸按基线/上一版两点压缩比推算（误差约 ±1 KB），精确值以 `native-release-report` 的
    `apk-size.txt` 为准。
- 第 4 刀只评估：AppCompat 234 类 + Material 145 类（379/9580），预计合计省 0.6–1.0 MB（未实施）。
- 未达到 5MB 的根因：Symja Rubi 规则 403 类（约 3.85 MB class 字节）被 Integrate 静态引用，
  属功能本体；不砍功能前提下仅靠 keep/资源裁剪约 1.75 MB，仍差约 1.74 MB。


## 2026-12-16 · 批次 23：修第二次 ocr 评审阻塞项（fix/ocr2）

### high（19 条，逐条对报告 file:line）
- A 内核：
  - `McpService.kt:63-65`：重复 startForegroundService 分支也重发 startForeground；
    `lastError!!` 去掉、catch 合并。
  - `SymjaEngine.kt:43`：移除 `Config.FILESYSTEM_ENABLED = true`（禁止表达式访问文件 IO）。
  - `SymjaEngine.kt:146-148`：超时后重建 ExprEvaluator + `Thread.interrupted()`；
    worker 入口清中断；evaluateSync/plotSync/variablesSync 不再 `cancel(true)`；
    clearAll 只清有赋值用户符号，先 clearValue 再 Clear。
  - `SymjaApproxFormatter.kt:19-22`：纯整数文本直接保留（2^60 不再丢低位）；复数返回 null。
  - `SolutionRules.kt:85-86`：`TexView` 支持 `\n` 多行纯文本并逐行绘制（多解不再挤成一行）。
  - `CalculatorActivity.kt:119-121` + `SessionHistoryStore.kt:84-86` + `ConsoleActivity.kt:98`：
    进程级共享 `SessionHistoryStore.shared(filesDir)`；save 用 writeLock 覆盖快照+落盘；
    未传 defs 时保留磁盘已有 defs。
- B UI/工具：
  - `KeypadView.kt:86-90`：AccessibilityNodeProvider 虚拟按键节点 + ACTION_CLICK + 抬手 performClick。
  - `KeypadView.kt:381-388`：按 pointerId 跟踪手势，处理 POINTER_DOWN/UP、MOVE 移出取消。
  - `McpProtocol.kt:25-26` + `McpServer.kt`：Host 必须回环、非本机 Origin 403、POST 强制 JSON、
    tools/call 生产协议要求 initialize 握手（单测默认关闭保持旧契约）。
  - `PlotSampler.kt:46`：Table 走 evaluateWithTimeout，超时直接报错不再逐点回退。
  - `PlotSampler.kt:55-57`：catch Exception 不再吞 Throwable；两条路径都失败时抛 ToolInputException。
  - `activity_calculator.xml:76-79`：inputScroll `fillViewport=true`。
  - `ToolPageLogic.kt:593-596`：tol 必须有限正数、maxIter ≤100000；`c` 初始化。
  - `ToolPageLogic.kt:368-378`：分组分配 n/k≤20、染色 n≤63（k>2 时）、错位相减 |m+1|≤1024。
- C 工程：
  - `AuditRoot.java:40-42`：补 IAST 迭代、evalf()、getContext/entrySet、assignedValue/hasAssignedSymbolValue。
  - `build-apk.yml:257`：`prerelease` 由 tag 是否含 `-` 推导。
  - `symja-audit` 失败修复：`IExpr.evalf()` 返回 double（按真实签名引用）。
- D Dart：
  - `binomial_distribution.dart:43-45` + Kotlin `ToolPages.kt`：n>2000 跳过精确分数列只算数值列。

### medium（bug/security/performance）已修要点
- SettingsActivity：导航箭头 tint/无障碍、onPause 重启失败提示、E-Ink TextInputLayout 配色。
- ToolsActivity：导航箭头、curveSpinner 默认选中+恢复+统计图表可见性、非输入异常固定中文+日志。
- CalculatorActivity：E-Ink 对话框正文颜色；TexView contentDescription。
- ConsoleActivity：对话框字段跟踪并在 onDestroy dismiss。
- ExprDoc/Codec/TexParser：cursor 越界保护、clear/replace 清选区、Limit 不暴露 upper 槽、错配结束符抛错回退纯文本。
- SymjaMode 近似白名单补齐双曲/反三角/Log2。
- CalcKeypad 空页不崩；ic_tool_casino evenOdd；ic_tool_swap_horiz 横杆路径修复。
- FunctionCatalog.fromAssets 缓存；ToolCatalog lowercase(Locale.ROOT)。
- ToolPages：回归未截断 guard、卡方行/列零与负数校验、超几何大 N 跳过精确列（Dart 同步）。
- Dart function_plotter 捕获 ToolInputException；cycle_coloring 上限 62→63（ToolCores 同步）。
- 新增 `Ocr2HighFixesTest` / `Ocr2MediumFixesTest`（纯 JVM + 源码契约）与 Dart n>2000 用例。

### 未修/留待下一批（medium）
- 线程模型：ToolsActivity 独立 thread + 无 busy 合并、PlotSampler 独立 evaluator 不共享控制台符号、
  ExactApproverFormatter 无超时（部分 timeout 未接）。
- ToolsActivity 列表型工具完整 onSaveInstanceState（conv 行/绘图范围/第6+图表行）、对称模式输入缓存。
- ConsoleActivity：Bundle 状态裁剪、失败命令写 history、逐条追加视图、启动加载移到后台。
- PlotView：平移重绘路径复用、无有限点提示、字号边距；MathRender Paint/Typeface 缓存。
- KeypadView/NavRailView 48dp 触控目标与主题色缓存；Android 13 通知权限统一；Manifest configChanges。
- SessionHistoryStore 主线程同步 load；defs 导出/恢复接线。
- McpServer 提前返回请求体排空/411/413、MCP 并发信号量。
- 构建/CI：第三方 action SHA 固定、release 校验版本从 tag 推导、native-ci main 分支 gate。
- Dart 核心若干 medium（circle_equation/symmetry/bisection/convolution/histogram/regression/mixed_variance/
  group_allocation 的边界与 Kotlin 同步）尚未逐条处理。


## 2026-12-16 · 批次 25：老板 UI/工具 8 项反馈（feat/batch25）

- 1 历史区上限 4 → 6（`DisplaySpec.HISTORY_MAX_VISIBLE=6`，淡出档位补到 6 档；单行 LaTeX/4dp 间距/可滚动保持）。
- 2 卷积分布列精确列强制 `Rationalize[Total[...]]`（小数输入也保留分数），Dart 页面同步；补小数输入断言。
- 3 卡方检验输入按 `FieldSpec(sameRow=true)` 排成 2×2 田字格（a/b 一行、c/d 一行）。
- 4 线性回归：新增「显示回归直线」开关（默认显示，与 Dart 一致；进 savedInstanceState）；
  散点图新增 x/y 轴刻度线 + 数字标签（只改 `ChartView.drawScatter`）。
- 5 折线图光滑曲线旧水平控制点 Bézier 换成单调三次 Hermite（PCHIP/Fritsch–Carlson）：
  过点、段内单调、不过冲（Dart 为 fl_chart `isCurved`，无自研算法可照抄）。
- 6 输入重排：对称变换（点 x/y、直线 A/B/C 同排）、圆的方程（每点 x/y 同排）、
  三点法向量（每点 x/y/z 同排）；`rebuildFields` 支持行内等宽列。
- 7 设置「E-Ink 开关」统一为主题单选：默认浅色 MD3 / E-Ink / 樱花；SharedPreferences `theme`
  持久化，旧 `eInk` 布尔值读取时迁移；新增 `Theme.Cal.Sakura`（固定浅色，MD3 语义角色，
  主色 `#B4436C`）；六个 Activity 启动时 `AppThemes.apply`，onResume 主题变化重建；
  对话框走 Activity 主题继承 MD3 角色；E-Ink 分支保留。
- 测试：新增 `Batch25Test`（8 个 @Test）并更新 `DisplaySpecTest` 历史条数断言。


## 2026-12-16 · 批次 26：键位微调 + CLR 长按 reset（feat/batch26）

- 次级区第 2 行改为 `n / dx(长按 ∫) / Σ(长按 ∏) / lim / i`：
  - `dx` 长按新增 `∫`（`KeyAction.BIG_OP`，payload `Integrate`，prefill `["x"]`；沿用原独立 ∫ 键动作）；
  - 删除独立 `∫` 键与 `Abs.` 键；空位分别放变量 `n`（`CHAR` payload `n`，`mathVar=true`，对齐 Dart `_Key('n', ...)`）
    与 `lim`（`BIG_OP` payload `Limit`，prefill `["x","0"]`，对齐 Dart `_Key('lim', ...)`）；
  - `CalcKeypad` 顶部次级区布局注释同步。
- `CLR` 长按 = `reset`（长按提示 `reset`，新增 `KeyAction.RESET`）：短按仍 `CLEAR` 清当前输入；
  长按 `resetSession()` 清当前表达式/结果/全部用户变量与 `%`/会话历史，并 `historyStore.save(defs = emptyList())`
  落盘空会话，语义对齐 Dart 控制台 `reset`（`SymjaSession.clearAll` + `_typed.clear` + `_persist`）。
- 测试：`CalcKeypadTest` 更新次级区第 2 行与 payload 断言，新增键位坐标/长按 payload/CLR 长按断言（+2 @Test）；
  新增 `Batch26Test`（5 个 @Test）：n/lim 输入与 TeX 排版、Dart 键面 payload 对齐、CLR 长按 reset 接线、
  清空历史与空 defs 落盘。
- CI 证据与 release 体积：待回填。


## 2026-12-16 · 批次 27：关于页链接可点 + ocr2 剩余 medium（feat/batch27）

### P0 关于页链接（老板反馈）
- 根因：`AboutActivity.kt` 的 `linkRow`/`depRow` 只把点按绑到 `copyLink(url)`（写剪贴板），
  没有任何 `ACTION_VIEW` Intent；链接文本也不是可点 span。
- 修法：新增 `linkText()`，用 `SpannableString + ClickableSpan` 包住整段 URL，
  `linksClickable = true`、`movementMethod = LinkMovementMethod.getInstance()`、
  `highlightColor = Color.TRANSPARENT`；`ClickableSpan.onClick` 与行点击统一走
  `openLink(url)`：校验 http/https 后 `Intent(Intent.ACTION_VIEW, Uri.parse(url))`，
  无浏览器时 Toast `OPEN_URL_FAIL`；删掉剪贴板复制路径。链接颜色默认/樱花走
  `colorPrimary`，许可证标签走 `colorTertiary`，E-Ink 保持黑字。
- 断言：`Batch27Test.aboutLinksUseClickableSpansAndOpenBrowser`、`allAboutUrlsAreHttps`。

### P1 ocr2 medium 已修
- MCP 并发上限：新增纯 JVM `McpConcurrencyGate`（Semaphore(3)），`McpServer` POST
  求值前 `tryEnter()`，超限回 JSON-RPC -32603 `Server busy`，`finally` 释放。
- 绘图性能：`PlotView.onDraw` 去掉每帧 `splitPlotSegments` 列表分配与每段 `Path()`
  分配，复用 `reusePath.rewind()`；`setPlot` 设置 `contentDescription`。
  `MathCanvasRenderer` 复用单个 Paint、Path 与 Typeface 缓存，不再每笔 `new Paint`。
- Console：`onSaveInstanceState` 上限（最近 50 条 / 总字符 120k / 单字段 20k、`typed`
  上限 200）；补全行与可点帮助命令行 `minimumHeight=48dp`。
- 48dp 触控目标：`NavRailView` 图标按钮 44dp→48dp，`activity_calculator.xml` 顶栏 48dp
  （同步更新 `TopBarToolsNavTest` 断言为新触控目标口径）。
- Android 13 通知权限：新增 `McpNotificationPermission.ensureRequested(activity)`，
  设置页与主界面启动 MCP 两条路径统一调用。
- Tools 状态保存：`onSaveInstanceState`/恢复补卷积 X/Y 行内容与行数、统计图表行数、
  函数图像函数行数与 x/y 范围滑条值。
- Dart core 边界校验（Dart + Kotlin `ToolCores` 同步，消息一致）：
  histogram 非正组距/非有限频率/起点；mixed_variance 负样本量/负方差/非有限均值；
  chi_square 非有限计数；symmetry 系数 A²+B² 溢出/结果非有限。
- Console 空白 parity：Kotlin `ConsoleCore` 显式按 Unicode 空白（含 U+3000/NBSP/FEFF）
  切词与 trim，与 Dart ECMAScript `\s` 对齐。
- 测试：`Batch27Test`（+9 @Test）、`test/batch27_core_boundary_test.dart`（4 用例）。

### 未修/留待下一批（从 ocr2 medium 清单拒绝或延后）
- McpServer 411/413 状态码与请求体排空（需 NanoHTTPD Response API/nanohttpd 版本细节，暂未改）。
- Console 启动时 `FunctionCatalog.fromAssets`/`session.json` 同步读、失败命令写 history（涉及线程与历史 schema，未动）。
- ToolsActivity 独立 evaluator 与 `SymjaEngine` 共享会话/PlotSampler 共享 evaluator（牵动求值架构与 parity，需单独批次）。
- Dart regression 退化阈值（|r| clamp）、hypergeometric 大组合数上限、统计图表饼图负数/总零：改 golden 语义，未在本批动。
- KeypadView 行高低于 48dp 需滚动容器重构、低优先级项未逐条做。

### CI 证据与 release 体积（2026-12-16）
- 最终代码提交 `5caa455`；`Native (Android) CI` run **49687352835**：
  native 成功、release 成功、release-handoff 成功（native-release 交接 README 已记录
  `run: 49687352835`）；handoff/report 如有新提交以最新 run 为准。
- JVM 单测 **tests=330 failures=0 errors=0 skipped=0**（含本批 `Batch27Test` 9 条）。
- release APK：**6,353,861 字节**（6.35 MB decimal，闸门 6,750,000，余量 396,139）；
  签名 SHA-256 `50fb4b76…a64c55`；versionCode 2021 / versionName 1.2.0-beta.13。
- 本机无 Android SDK/设备：未本地构建、未真机目视；证据来自 GitHub Actions。
- `Analyze & Test` 为手动 `workflow_dispatch`，NAS 无 token 未触发；本批 Dart 改动已补
  `test/batch27_core_boundary_test.dart`（4 用例）。


## 2026-12-16 · 批次 29：继续清 ocr2 剩余 medium（feat/batch29）

### 已修
- **McpServer 411/413 与请求体排空**：新增纯 JVM `McpHttpFraming`（Content-Length 必填且
  纯十进制非负整数，缺失/非法/chunked → 411 Length Required，超 1 MiB → 413 Payload Too
  Large，按 Content-Length 精确读满不等 EOF；411/413/不完整请求体回 `Connection: close`）。
  `McpServer.serveInternal` 在任何准入/提前返回（Host/Origin/Content-Type/并发闸门）之前
  先读满或排空 POST 请求体，修复 keep-alive 串帧/挂住；`Batch29Test` 覆盖分帧/读满/排空。
- **工具/PlotSampler 共享 evaluator**：新增 `SymjaEvalPool`（单线程 daemon worker + 单个
  `ExprEvaluator`，所有求值统一超时，超时重置求值器抛 `SymjaEvalTimeoutException`）；
  `PlotSampler`、`ExactApproxFormatter`、`SymjaToolEval`、`ToolChartData` 全部接入共享池，
  不再每次调用/每个对象各建内核；ExactApprox 每次求值接上 15s 超时，并识别 Symja 3.2.0
  超时实际返回的 `$Aborted` 哨兵（不是 null）。`Batch29Test` 覆盖并发串行求值与源码契约。
- **Console 启动同步 IO / 失败写 history**：`FunctionCatalog.fromAssets` 与
  `SessionHistoryStore.shared/load` 挪到 `startupExecutor` 后台线程，加载完成回主线程再
  恢复历史/刷新补全；未就绪时提交延后（`pendingSubmit`），主线程不再读 assets/session.json。
  求值失败/N 失败/命令解析失败/绘图失败写入内存历史（`historyStore.record(raw, null, …)`），
  `SessionHistoryStore.save` 仍过滤 `text == null` 不落盘。`Batch29Test` 含行为断言。
- **KeypadView 行高**：新增纯 JVM `KeypadLayout.rowHeightPx/requiredHeightPx`，键行均分但
  不低于 `KeypadSpec.KEY_MIN_TOUCH_DP`(48dp)；`keypadHost` 改 `ScrollView(fillViewport=true)`，
  小屏纵向滚动、大屏撑满，不再压扁触控目标。`Batch29Test` 覆盖紧/宽松高度与布局契约。
- 新增 `Batch29Test`（+9 @Test，总单测 330→339）。

### 仍未修 / 留待下一批
- Dart regression 退化阈值（|r| clamp）、hypergeometric 大组合数上限、统计图表饼图负数/总零
  （改 golden 语义，本批未动）。
- ToolsActivity 独立 plotExecutor 任务合并/busy 状态（共享 evaluator 已做，UI 队列合并未做）。
- KeypadView 其余低优先级布局项（可选，若后续加行）。
- 构建/CI 其余 medium（第三方 action SHA 固定、release 版本从 tag 推导等）未动。

### CI 证据与 release 体积（2026-12-16）
- 代码提交 `8419e9a`；`Native (Android) CI` run **49775799442**：
  native 成功、release 成功、report 成功、release-handoff 成功
  （native-release README 已记录 `run: 49775799442`）。
- JVM 单测 **tests=339 failures=0 errors=0 skipped=0**（含本批 `Batch29Test` 9 条）。
- release APK：**6,355,261 字节**（6.36 MB decimal，闸门 6,750,000，余量 394,739）；
  签名 SHA-256 `50fb4b76…a64c55`；versionCode 2022 / versionName 1.2.0-beta.14。
- 本机无 Android SDK/设备：未本地构建、未真机目视；证据来自 GitHub Actions。
- 说明：本提交追加 Symja `$Aborted` 超时哨兵识别与 PROGRESS 回填，最终 run 以最新提交为准。

## 2026-12-16 · 批次 30：继续清 ocr2 剩余 medium（feat/batch30）

### 已修
- **ToolsActivity 队列合并 / busy 状态**：新增纯 JVM `CoalescingTaskRunner`（单线程 daemon worker，排队位只保留最新任务；`submit/isBusy/awaitIdle/close`）；`ToolsActivity` 去掉每实例 `newSingleThreadExecutor`，非绘图计算与绘图采样统一走 `taskRunner.submit`；`run()`/`runPlot()` 设 `busy`，按钮 `isEnabled=!busy`、文案「计算中…」，仅当前 `requestSeq` 完成任务清 busy 并恢复按钮；`clearOutputs`/`rebuildFields` 复位 busy，`onDestroy` 走 `taskRunner.close()`。
- **ToolsActivity 对称模式输入缓存**：`symmetryCache` 按模式保存字段文本，切模式先存当前再重建并 `restoreSymmetryFields()`；缓存随 `onSaveInstanceState` 保存（`KEY_SYMMETRY_PREFIX<i>`）并在恢复时读回。
- **KeypadView 主题色 / Typeface 缓存**：`attrIdCache`/`attrColorCache`/`keyColorCache` 复用，`setPages` 清空；`TYPEFACE_BOLD`/`TYPEFACE_SANS`/`TYPEFACE_SERIF_ITALIC` 放 companion；onDraw 不再每帧 `getIdentifier` + `Typeface.create`（48dp 行高、键位、1dp E-Ink 描边保持）。
- **AboutInfo**：第三方依赖补 `NanoHTTPD 2.3.1 BSD-3-Clause`，与 `NOTICE.md` 对齐。
- **Dart core + Kotlin ToolCores 同步（golden 重新生成）**：
  - regression：n<2 拒绝；全相等判据改为输入逐项相等（0.1 求和误差不再绕过）；`r = sxy/√sxx/√syy` 分开开方避免 `sxx·syy` 溢出并 clamp `[-1,1]`，`R²` clamp `[0,1]`。
  - statistical_charts：饼图拒绝负数（带行号原文）、总和非有限报错；总零保持空百分比；条形图负值仍允许。
  - circle_equation：平移到点1为原点解圆再加回偏移，远离原点不再灾难性抵消；共线判据按边跨度缩放。
  - convolution：去重容差 1e-12 → 1e-15（大数值相邻整数不再误合并）。
  - symmetry：`_requireLine` 只拒绝 A=B=0，极小系数合法；保留 1e200 溢出报错。
  - vector_normal：补 B=C 重复点拒绝与 `|AB×AC|` 共线拒绝（按夹角归一化比较）。
  - discrete_distribution：binomial/hypergeometric 概率 `_unitClamp` 到 `[0,1]`；`logGamma` 入口校验正有限定义域。
  - generate_golden.dart 新增用例：regression all-equal-float / large-scale-overflow-guard，pie-normal / pie-negative，circleEquation far-from-origin，convolution large-values-distinct，symmetry tiny-line-coefficients，vectorNormal duplicate-bc；Dart 侧补 `test/batch30_core_semantics_test.dart`。
- **CI / 构建**：Dart SDK 从 `stable` 固定为 `3.13.5`（native-ci 2 处 + build-apk）；新增 `native/version.properties` 作为默认版本单一来源，Gradle 读取，native-ci 从该文件推导期望 versionCode/versionName（debug 断言含 `-debug` 后缀、release 精确比对）；`build-apk.yml` 新增「从 tag 推导版本」（`vX.Y.Z-beta.N` → versionName `X.Y.Z-beta.N`，buildNumber=N+8，versionCode=2000+buildNumber；非 tag dispatch 回落 version.properties），Gradle 传 `-PbuildNumber/-PversionName`，badging 断言读取推导值；debug badging 包名改精确匹配。
- 测试：新增 `Batch30Test`（9 @Test，含 CoalescingTaskRunner 行为断言与上述边界）。

### 未修 / 留待后续
- 第三方 action 固定到 full commit SHA：NAS 无法访问 GitHub 获取/核对 commit SHA（`git ls-remote` 无返回），不臆造 SHA，保留现有 tag（已固定 Dart SDK 版本）。
- 其余 ocr2 low 项与本批未列的 medium（ToolsActivity 列表行全量状态、图表虚拟化、PlotView/EditView 细节、Dart UI 页面层改动等）未动。

### CI 证据与 release 体积（2026-12-16）
- 代码提交 `93de2de`；`Native (Android) CI` run **49784406079**：native 成功、release 成功、
  release-handoff 成功（`native-release` README 记录 `run: 49784406079`、`commit: 93de2de`）。
- JVM 单测 **tests=348 failures=0 errors=0 skipped=0**（339 → 348，含本批 `Batch30Test` 9 条；
  含 golden 重新生成后的全部 parity/tool 断言）。
- release APK：**6,355,209 字节**（6.36 MB decimal，闸门 6,750,000，余量 394,791）；
  签名 SHA-256 `50fb4b76…a64c55`；versionCode 2022 / versionName `1.2.0-beta.14`。
- Dart golden 生成器在 CI 以固定 Dart `3.13.5` 成功生成（golden version 2）；Dart 侧新增
  `test/batch30_core_semantics_test.dart`，`Analyze & Test` 为手动 dispatch 未触发。
- 本机无 Android SDK/设备：未本地 gradle，未真机安装/目视；证据来自 GitHub Actions。

## 2026-12-16 · 批次 31：清 ocr2 最后一批 medium（feat/batch31）

### 已修（16 medium + 2 low；另核销 1 条已在批次 27 完成）
- **ToolsActivity**：`currentTool == 4/11` 裸下标与 `modeLabels(tool)` 全改按工具名绑定
  （`isToolName("统计图表")/("对称变换")`），tools 重排不再静默错绑；Spinner 适配器 `themedSpinnerAdapter`
  显式设置 `colorOnSurface()` 文本色（深色主题 + E-Ink 白底可读）；绘图四轴范围在 UI 线程快照后传入
  后台 `computeExplicitPlot(values, plotFrom, plotTo, plotYLo, plotYHi)`，消除滑条写入撕裂（low）。
- **PlotView**：`plotMargins(width, height, textSize, density)` 按 SP 派生左/底边距（大字体不裁刻度）；
  全非有限点不再画空网格，绘制「没有可绘制的有限点」并写入 `contentDescription`；图例 `index >= 5`
  收口（low）。
- **EditView / CalculatorActivity**：`updateContentDescription()` 按 `symjaText` 更新无障碍描述（空时回
  `hint_input`），抬手 `performClick()`；键面显示标签接回 `Lit.display`（π/e/i/∞；ANS 显示 `ANS`，
  表达式仍送 `Pi/E/I/Infinity/%`）。
- **配置/文案/健壮性**：`AppSettings` 端口常量与校验改为引用 `McpPortPolicy` 单一来源；`NOTICE.md`
  补 `appcompat 1.7.0` / `material 1.12.0` 与 `AboutInfo` 对齐；`FunctionPaletteDialog` 改 nullable
  catalog + `runCatching`，assets 读取失败 Toast 提示不再崩。
- **ExprDocCodec**：新增 `ExprDoc.isValidSlotPath`，解码时非法光标路径回退根槽、非法选区路径丢弃，
  offset/start/end 均按槽子节点数钳制。
- **工具页与 core 边界（Dart + Kotlin 同步）**：二分法页面 `i++` 移到 `Which/Break` 前，迭代次数与
  迭代行数一致（Batch14Test 期望 12→13）；混合方差页面补样本量和 0/负数、负方差校验；Dart/Kotlin
  二分法改用 `safeMidpoint`（`lo/2 + hi/2`），±1e308 区间不再溢出误报；`lib/console_core.dart` 删除
  无调用方的 `consolePlotError` / `consoleNPlan`。
- **Dart 测试强化**：`test/tool_input_validation_test.dart` 上限用例记录下发表达式并断言没有
  `Table[`；截断用例滚到提示卡断言「仅显示前 200 项」且无「概率分布」图表；新增
  `test/batch31_core_fixes_test.dart`（宽区间二分 + 普通区间回归）。
- **核销**：ToolsActivity 列表行全量状态（卷积行内容/统计图表行数与值/函数行数与范围/lineCurved/
  symmetryCache）批次 27 已落 `onSaveInstanceState`，本批复核通过未改。
- **未找到对应条目**：「图表虚拟化」在 review-A..E 中没有对应 medium（仅 ChartView/TexView 无障碍 low）。
- **跳过**：第三方 action 固定 full commit SHA——NAS 无法访问 GitHub 核对真实 SHA，按 brief 不臆造。

### 未修 / 留待后续（medium）
- 求值架构/会话共享：ToolsActivity `SymjaEvalPool`、`PlotSampler`、Console 与 `SymjaEngine` 各自
  evaluator，跨会话变量不可见（A:302 / B:299 / B:381）。
- `SymjaEngine` preview 超时/合并（A:396）、`clearAllAsync` 逐符号 clear 无超时且吞失败（A:407）、
  `SymjaMode.twoStage` 仅测试引用（A:458）。
- `SessionHistoryStore` defs 导出/恢复（A:865 / B:864）、CalculatorActivity 启动历史同步读（A:876）。
- `TexParser` 括号/花括号作为上下标底（A:970）；`ExprDocScientificTest` 真实 Symja 求值（A:1125）。
- ToolsActivity 其余动作按钮 E-Ink 配色与 48dp 触控（A:312 余项 / A:913）；`ic_launcher.xml` 无引用（B:16）；
  KeypadView 死代码（B:163）；NavRail 按钮 ripple 反馈（B:440）；Console 输出逐条增量渲染（B:874）。
- `symja-audit` keep 规则过宽（C:42）；native-ci 源码契约用文本 split（C:129）；`main` 分支缺
  release/report gate（C:169）。
- Dart `formatNumber` 精度对齐（D:234）、golden 空 ops 用例（D:407）、`toolEps` 容差/注释（D:458）、
  `group_allocation` n>20 上限（D:545）。

### 测试 / CI 证据
- JVM 单测 **tests=358 failures=0 errors=0 skipped=0**（348 + `Batch31Test` 10 条）。
- 代码提交 `7990f79`；`Native (Android) CI` run **49793393286**：native 成功、release 成功、
  report 成功、release-handoff 成功（`native-release` README：`commit: 7990f79`、`run: 49793393286`、
  `tests=358 failures=0 errors=0 skipped=0`）。
- release APK：**6,356,705 字节**（6.36 MB decimal，闸门 6,750,000 PASS，余量 393,295；
  较批次 30 的 6,355,209 字节 +1,496）；签名 SHA-256 `50fb4b76…a64c55`；
  versionCode 2022 / versionName `1.2.0-beta.14`。
- 首轮红 run `49791745878`：`ArrayAdapter.getView` 的 `ViewGroup?` 签名不匹配；`3b95a1e` 修为非空。
- 次轮红 run `49792392090`：仅两条既有源码契约断言（Batch27Test PlotView contentDescription 子串、
  Ocr2MediumFixesTest ExprDocCodec coerceIn 子串）；`7990f79` 调整实现保留原语义与子串后全绿。
- Dart golden 生成器在 native/release job 均以固定 Dart `3.13.5` 生成成功；Dart 侧新增
  `test/batch31_core_fixes_test.dart` 并强化 `test/tool_input_validation_test.dart`；
  `Analyze & Test` 为手动 dispatch，NAS 无 token 未触发。
- 本机无 Android SDK/设备：未本地 gradle，未真机安装/目视；以上证据来自 GitHub Actions 产物分支。

## 2026-12-16 · 批次 32：清 ocr2 剩余 medium（feat/batch32）

### 已修（22 条，另保留跳过 1 条）
- **求值架构 / 会话共享**：`SymjaEvalPool` 成为唯一求值内核（单线程 daemon worker +
  单 `ExprEvaluator`）；`SymjaEngine` 不再自建 `symja-worker`，改为经
  `SymjaEvalPool.kernelExecutor/kernelEvaluator/resetKernelEvaluator` 与工具层
  （ToolsActivity / PlotSampler / ExactApproxFormatter / ToolPageLogic / ToolChartData）
  及 Console 共用同一内核，跨会话变量双向可见、超时重置统一。
- **SymjaEngine / SymjaMode**：预览走 3s 超时并用令牌合并（新预览/正式求值作废旧排队预览，
  运行完的过期预览不再回调）；`clearAllAsync` 逐符号 `Clear[name]` 带 15s 超时、失败不再吞掉
  （返回 `ok=false` + 失败明细）；`evaluateBlocking` 的近似两段式改走 `SymjaMode.twoStage`，
  整数值跳过规则收敛进 `SymjaMode.twoStage`（消除漂移）。
- **会话历史**：`SessionHistoryStore` 维护内存 defs（`savedDefs()`），`save()` 保留/可清 defs；
  `SymjaEngine.exportDefsSync/importDefsSync` 用 `fullDefinitionToString()` 导出、逐条 5s 超时回灌；
  Console 启动后台恢复 defs、保存时导出 defs；CalculatorActivity 的 `SessionHistoryStore.shared`
  与 defs 回灌挪到 `startupExecutor` 后台线程，主线程先渲染空历史。
- **TexParser / ExprDoc**：`(...)`、`[...]`、`{...}` 组作为单个上下标底（`(x+1)^2`、`{ab}^2`）；
  `ExprDocScientificTest` 增加真实 Symja 求值断言，实测发现 Symja 把 `2E3` 当 `2*e3`
  （`ArgumentTypeException`）；新增 `SymjaScientific.normalize` 把编辑器字面量
  `2E3`/`1.5E-4` 在送入 Symja 前改写为 `2*^3`/`1.5*^-4`（SymjaEngine 三入口 + SymjaEvalPool
  统一接入），真实 Symja 求值 2000 / 0.00015，编辑器序列化与 golden 仍保持 `2E3`。
- **UI / 性能**：ToolsActivity 全部动作按钮统一 `actionButton`（48dp 最小高度，
  E-Ink 白底黑字 + 1dp 黑描边）；删除无引用的 `res/drawable/ic_launcher.xml`；
  删除 KeypadView 死代码 `showChoiceDialog`；NavRailView 图标按钮接 `RippleDrawable`；
  Console 输出改为按 `renderedEntries` 增量渲染，只在清空/回放时重建。
- **CI / 审计**：symja-audit 的 `ExprEvaluator` keep 从 `{ *; }` 收窄为测试用
  `evaluate(java.lang.String)`；native-ci 不变量脚本改按缩进切 job 块（不再固定文本 split），
  并断言 `release` / `release-handoff` / `report` 都覆盖 `main` 分支；workflow 三处 gate
  加入 `refs/heads/main`。
- **Dart**：Kotlin `formatNumber` 对齐 Dart `toStringAsPrecision(12)`（含指数阈值/尾零规则）；
  golden `空槽序列化成 Null` 用例补 `_clear` 可重放 op；`toolEps` 注释明确为绝对容差、
  `tool_kit` 复用 `toolEps`；Dart `group_allocation` 页面补 `n/k ≤ 20` 上限。
- **跳过**：第三方 action 固定 full commit SHA（NAS 无法核对真实 SHA，按约定不臆造）。

### 测试 / CI 证据
- 代码提交 `560455e`；`Native (Android) CI` run **49803508948**：success
  （native / release / report / release-handoff 全绿）。
- JVM 单测 **tests=369 failures=0 errors=0 skipped=0**（358 → 369：`Batch32Test` 10 条 +
  `ExprDocScientificTest` 新增真实 Symja 1 条）。
- release APK：**6,361,805 字节**（6.36 MB decimal，闸门 6,750,000 PASS，余量 388,195）；
  签名 SHA-256 `50fb4b76…a64c55`；versionCode 2022 / versionName `1.2.0-beta.14`。
- 首轮红 run `49800585867`：`Batch32Test` 用了 Python 的 `splitlines`（应 `lines()`）编译失败；
  次轮红 run `49802116029`：仅 `ExprDocScientificTest` 真实 Symja 断言失败，暴露 `2E3`→`2*e3`，
  由 `SymjaScientific.normalize` 修复后全绿。
- `Symja 函数审计` run **49800585802**（提交 `e3f648e`，含收窄后的 keep 规则）：
  `AUDIT SUMMARY: fail=0/218`，BUILD SUCCESSFUL；后续提交未改 `symja-audit/**`/proguard/审计依赖。
- Dart golden 生成器在 native/release job 均以固定 Dart `3.13.5` 成功生成并校验（exprDoc 63 例）。
- 本机无 Android SDK/设备：未本地 gradle，未真机安装/目视；以上证据来自 GitHub Actions 产物分支。

## 2026-12-20 · 批次 39：函数显示对齐键面 + i² 负号排查（fix/imag-sign）

### 任务 A（已修，15a420b）
- 显示层映射（仅显示，内部 `Func.name`/序列化/求值不动）：
  `Log→ln`、`Log10→lg`、`Binomial→C`、`FactorialPower→P`、
  `ArcSin/ArcCos/ArcTan→asin/acos/atan`、`Sin/Cos/Tan→sin/cos/tan`、`Solve→solve`。
- `MathLayout.function()` 走 `displayFunctionName`；`Surd(x, n)` 走 `radicalBox` + 右上角可编辑指数槽
  （`surd()`，复用 TexLayout 根指数偏移规则）；`Sqrt`/`Abs`/`D`/`Integrate`/BigOp 原有特殊排版不变。
- 纯文本 `displayMathText` 递归改写函数调用并保留乘法 `×` 间隔（`Log[9]→ln(9)`、
  `Binomial[5, 2]→C(5, 2)`、`Surd[8, 3]→³√8`、`Surd[x, n]→ⁿ√x`、`Sqrt/Abs` 也覆盖）；
  历史/控制台/编辑区无障碍均走该入口。
- 新增 `Batch39Test`（4 条）：映射与原名不变、Surd 根号+指数排版、纯文本/历史预览、
  以及 i² 负号回归（见下）。
- `native-ci.yml` 的 `on.push.branches` 加入 `fix/imag-sign`。

### 任务 B（待 CI 实测确认；本机无 JDK/Android SDK，未本地 gradle）
- 中间发现：`ExprDoc` 两次 i 键 → `I*I`（`Lit.text` 保留 `I`，仅显示 `i`）。
- 新增 `Batch39Test.imaginaryUnitSquaredDisplaysMinusOne`：直接 `ExprEvaluator(false, 100)` 求
  `I*I` / `I^2`，打印 `toString()` 与 `TeXFormFactory` 原始 TeX（CI 日志可见 `BATCH39` 行），
  断言 text/tex/TexParser+TexLayout 显示均为 `-1`，并回归 `0-1`、`2-5`。
- 显示链兜底：`SolutionRules.preserveNegativeSignInTex`——纯文本为负而 TeX 完全无负号时补 `-`；
  `formatCalculatorResult` 与 `SymjaEngine` 的 tex 出口都接入（不改求值/纯文本）。
- 若 CI 显示 Symja 原始 `toString()` 不是 `-1`（例如 `1`），再按 Dart 侧同款 `I` 处理路径继续定位；
  当前未拿到运行期原始值，不臆造实测结论。

## 2026-12-20 · 批次 45：近似模式支持 `i^i`（fix/imag-approx）

- `SymjaMode`：`ALLOWED_IDENTIFIERS` 加入 `I`；`isApproximableResultText` 放行含 `I` 的结果；
  `isNumericResultText` 先剥离一对/多层完整外层圆括号（Symja 复数数值 `toString()` 是 `(0.20788)`）；
  `approximateResultExpr` 对含 `I` 的结果改用 `N[...]`（避免 `Round` 对复数逐部取整），其余仍用
  `N[Round[..., 1/10^d]]`。
- `SymjaApproxFormatter`：对 `IComplex` / `IComplexNum`，虚部为 0 时取实部走
  `ExactApproxFormatter.decimal(re, digits)` 输出按 digits 对齐的小数；虚部非 0 返回 null，交回精确结果
  （不截断现有复数显示）。
- 测试：`SymjaModeTest` 更新 `2*I` 放行、补 `I^I`/括号数值断言；`SymjaApproximationTest` 补
  `I^I` 精确仍 `I^I`、近似 `0.2078795763…`（12 位）与 `I*I=-1` 回归、虚部非 0 不格式化；
  `Batch41ImaginaryPowerTest` 改掉「当前不放行 I^I」断言并打印 `N[Round[I^I,...]]` / `N[I^I]` 实测输出。
- CI：`native-ci.yml` push 分支与 `release` / `release-handoff` / `report` 三处门控加入 `fix/imag-approx`。

## 2026-12-21 · 批次 46：控制台历史回翻 + 函数面板诊断（fix/console-recall-palette）

### 任务 A（已修，fd56b1d）
- 根因：`ConsoleActivity.typed` 只来自本次 `submit()` 与 `savedInstanceState`；启动后台加载
  `SessionHistoryStore.history()` 只填 `entries`，退出→重进（无 saved state）后 `typed` 为空，
  `recallPrev()` 首行 `if (typed.isEmpty()) return` 导致 ↑/↓ 失效。
- 修法：新增纯函数 `parity/ConsoleRecallHistory.kt#restoreConsoleTypedHistory`（取 `input`、旧→新、
  `takeLast(max)`）；`ConsoleActivity` 启动加载回调里 `if (typed.isEmpty())` 回填 `typed`
  （上限 `TYPED_MAX`），`recall = -1`。与 `submit()` 的 `typed.add(raw)` 同口径。
- 测试：`Batch46Test` 3 条（回填顺序/上限、重进后上下翻、Activity 源码契约）。
- CI 分支门控：`fix/console-recall-palette` 加入 `native-ci.yml` push 分支与 release /
  release-handoff / report 三处 gate。

### 任务 B（诊断；本批不改 proguard、不加 keep）
- JVM 真 Symja 双路径诊断（`Batch46Test.diagnoseFunctionPanelExamplesOnPlainJvm`）：
  - `LaplaceTransform[Exp[a*t], t, s]` → `1/(-a+s)`（两条路径一致）
  - `InverseLaplaceTransform[1/s, s, t]` → `1`（一致）
  - `ZTransform[1/(1-x), x, n]` → `Hold(ZTransform(1/(1-x),x,n))`（两条路径一致，未求值）
  - `FourierTransform[Exp[-t^2], t, w]` → `fouriertransform(E^(-t^2),t,w)`（两条路径一致，未求值）
  - `DSolve[y'[x] == y[x], y[x], x]` → `{{y(x)->E^x*C(1)}}`（一致）
  - `Minimize[x^2 - 2*x, x]` → `{-1,{x->1}}`（一致）
  - `Fit[{{1,2},{2,3}}, {1,x}, x]` → `1.0+x`（一致）
- 结论：失败项在普通 JVM 就原样/未求值，属 Symja 本体实现问题，与 R8 收缩无关；
  且 `symja-audit` 用同一份 `native/app/proguard-rules.pro` 的细粒度 ProGuard 产物已跑
  `fail=0/218`，故本批不加 keep。（`FourierTransform` 不在 218 函数目录中。）
- 另：`native/app/build.gradle.kts` testLogging 打开 `showStandardStreams = true`，
  让 BATCH 诊断输出进入 CI 构建日志。

### 测试 / CI 证据
- A 提交 `fd56b1d`；B 提交 `dbfe3d2`；`Native (Android) CI` run **50699968063** 全绿
  （native / release / report / release-handoff 成功；tests=389 failures=0 errors=0 skipped=0；
  release APK 6,362,009 字节 < 6,750,000）。


## 2026-12-23 · 批次 60：弃 MCP + 拆 Symja + Giac 引擎/控制台/函数面板（engine/giac）

### 已完成
- MCP 弃用：删除 McpServer/McpService/McpProtocol/McpHttpFraming/McpConcurrencyGate/PlotImage 与 MCP 图标/通知权限/端口设置；NavRail 收束为工具/控制台/设置/关于 4 项。
- 拆 Symja：native/app/src 中 org.matheclipse 引用为 0；build.gradle.kts 去除 matheclipse/guava/log4j2-android/nanohttpd/desugar/multiDex；symja-audit 目录与 workflow 删除；proguard 只保留 GiacNative JNI keep。
- Giac 引擎层：GiacNative（JNI arm64 + host 单测）、GiacCore（会话绑定/归一/导入导出）、GiacSyntax（函数名/常量映射）；SymjaEngine/SymjaEvalPool 保留门面名，内部走 Giac 单 worker 上下文。
- 语法/控制台/函数面板：ExprAst/ExprDoc 序列化为 Giac 小写 name(args)；MathLayout 显示映射与 == → =；控制台命令表重写（del/approx/vars，去掉 N/mcp）；functions.json 123 函数 / 4 常量 / 13 组，function_signatures.json 同步；Dart parity 目录与 console golden 生成器同步。
- 测试：非工具引擎/控制台/显示/近似/函数目录测试按 Giac 口径更新；Dart golden（parse/exprDoc/solutions/tools/console/functions）与 Kotlin 对齐。

### 17 工具迁移 TODO（本批不改行为，仅保证编译；表达式待下一批转 Giac）
- 1 错位相减：computeCuoWeiRows 的 With/Equal 表达式及 approxOf 的 N[Round[Rationalize[...]]]。
- 2 二项分布 / 3 超几何分布：ToolPages 的 With/And/GreaterEqual/Table/Binomial + Rationalize/N[Round[...]]。
- 4 卷积分布列：With/Flatten/Table/Total/Rationalize 与列表 [[i,j]]。
- 5 卡方检验 / 6 回归 / 7 混合方差 / 8 直方图统计：With/Module/Table/Total/Mean。
- 10 分组分配：Factorial/StirlingS2 名称与输出格式；11 n 边形染色：多项式形式纯表达式（已验证可出值）。
- 12 对称变换 / 13 圆的方程：With/Module/Solve/. First[...]/== 与 Sqrt。
- 14 三点法向量：Cross[{...},{...}] 的 {} 列表语法。
- 15 二分法：Module/While/AppendTo/Which/Break/ReplaceAll 整套程序式表达式。
- 16/17 函数图像、参数方程：PlotSampler 已走 Giac evalf + 逐点采样；参数方程文本仍为旧显示语法。
- ToolChartData：histogramDensityExpr/histogramEdgesExpr/regressionScatterExpr/regressionLineExpr/chiSquareProportionsExpr 仍为 Mathematica 表达式。
- ToolPageLogic 的 SymjaToolEval 工具表达式与 ToolParityBatch9d/9e、Batch12/13/14/16/25 等深度工具断言已用 @Ignore（批次 60：17 工具表达式待迁 Giac）暂缓，待迁移后恢复。

### 测试 / CI 证据
- 见下方最终回填（run / tests / release APK 字节）。


## 2026-12-23 · 批次 63：插件系统第一版 + 移除旧工具入口 + 插件管理页（engine/giac）

### 已完成
- 旧入口移除：NavRail 展开项改为 **插件 / 控制台 / 设置 / 关于**（工具图标替换为 `ic_nav_plugin`）；`CalculatorActivity` 的插件入口进 `PluginManagerActivity`；设置页新增「插件管理」入口。`ToolsHomeActivity` / `ToolsActivity` 从 `AndroidManifest.xml` 摘除（不可达），工具实现代码（`tools/` 17 工具）本轮保留不改行为，后续做「高中数学工具」插件时再迁。
- 插件系统核心（`native/app/src/main/java/com/nonvioce/cal/plugin/`）：
  - `PluginApi.kt`：`PLUGIN_API_VERSION = 1`、`PluginEntry.onCreate(host: PluginHost)`、`PluginHost`（`context` / `registerToolPage(id,name,description,factory)` / `registerConsoleCommand(name,help,handler)` / `evaluate(expr): String`）、`PluginToolPage` / `PluginConsoleCommand`。
  - `PluginManifest.kt`：`manifest.json` 解析（id/name/version/apiVersion/minAppVersion/entry 必填，description/permissions 可选；非法 id/entry/缺字段/坏 JSON 抛 `PluginException`）。
  - `PluginRegistry.kt`：`DEFAULT_REGISTRY_URL = https://raw.githubusercontent.com/nonvioce/Someone-s-calculator-plugins/main/index.json`（官方仓库尚未建，先按约定地址，可覆盖）；解析 `{"plugins":[{"id","name","version","description","minAppVersion","sha256","url"}]}`（可选 `sizeBytes`）；HttpURLConnection 超时 8s/10s、1MB 上限、可读错误。
  - `PluginInstaller.kt`：zip 安装校验 `manifest.json` + `classes.dex` 存在、apiVersion 兼容、路径穿越/绝对路径/反斜杠/盘符拒绝、sha256 校验（registry 提供时）、解压到 `filesDir/plugins/<id>/`（暂存后替换）；`uninstall` 删目录；`download` 下载 zip；纯 JVM 无 Android 依赖。
  - `PluginLoader.kt`：`DexClassLoader(classes.dex, codeCacheDir/plugin_dex/<id>, null, parent)` 加载 entry 类并 `onCreate(host)`；`catch (Throwable)` 兜底并返回 `PluginLoadResult.Failed`；`PluginHostImpl` 收集本插件注册的工具页/命令。
  - `PluginManager.kt`：单例（SharedPreferences `plugins` 持久化 enabled/error）；已安装列表含 enabled/disabled/error/loaded；`install` / `installFromUrl` / `setEnabled` / `uninstall` / `loadEnabledPlugins`；`CalApplication` 启动后台线程 `loadOnStartup` 加载启用插件。
- 宿主代理与入口：`PluginToolHostActivity`（按 `pluginId + toolId` 找 `PluginToolPage` 并显示 factory View，带标题栏/返回，插件 View 抛错兜住显示错误）；`PluginManagerActivity`（已安装列表：名称/版本/启用开关/卸载确认/加载错误；已注册工具页可点开宿主代理页并列出控制台命令；官方插件库：后台拉取索引，展示版本/大小/描述并确认安装；文案说明默认不带插件与第三方风险、官方 sha256 校验；走 MD3/E-Ink/樱花主题）；`ConsoleActivity` 接入插件控制台命令（内置命令优先）。
- 测试：新增 `PluginSystemTest`（14 条：manifest 合法/缺字段/坏 JSON、registry 合法/异常、zip 安装/sha256 失配/缺 manifest/dex/路径穿越/非法 apiVersion、Manager 启停持久化/错误清理/覆盖更新/坏包非法 id、Loader 源码契约）与 `Batch63Test`（5 条：NavRail/Manifest/插件管理页/核心与宿主源码契约/旧代码保留不可达）；更新 `Batch41NavRailTest` / `TopBarToolsNavTest`。总 **tests=388 failures=0 errors=0 skipped=64**（skipped 主要是批次 60 暂缓的 17 工具表达式测试）。

### 遗留 TODO
- 真 `DexClassLoader` 加载缺测试 dex fixture：JVM 单测仅锁源码契约，未在 CI 用 Android SDK `d8` 编测试 dex 做端到端加载；需真机/模拟器验证插件加载。
- 官方插件库仓库 `nonvioce/Someone-s-calculator-plugins` 与 `index.json` 尚未创建；MCP 与「高中数学工具」两个官方插件本体未做。
- 插件控制台命令未接入控制台补全/help 列表；本地第三方 zip 安装暂未做 UI（安装器/管理器 API 已支持）。
- 旧工具表达式测试仍 `@Ignore`，等迁移到「高中数学工具」插件后恢复。

### 测试 / CI 证据
- 提交：`ebb972a`（实现）、`35bfdf6`（修正 Manifest 注释与 Loader 契约断言）。
- Native (Android) CI run **51345553195**（`35bfdf6`）全绿（native / release / report / release-handoff 成功；tests=388 failures=0 errors=0 skipped=64）。
- release APK：**13,516,446 字节**（13.52 MB decimal；闸门 6,750,000 report-only，`gate: OVER delta=+6,766,446`，主因 `libgiac_jni.so` 12,311,032 字节）。


## 2026-12-23 · 批次 64：「高中数学工具」17 工具迁 Giac 口径 + 恢复 @Ignore 测试（engine/giac）

### 已完成
- 新增 `tools/ToolMath.kt`：`Rat`（BigInteger 精确有理数）+ `GExpr`（sqrt 根式）与精确/近似行构造；工具页面统计/分布/几何/二分法改 Kotlin 精确计算，不再依赖 Mathematica 表达式求值。
- 表达式与用户可见公式统一 Giac 语法（小写名 + `()` + `*` + `^`）：
  - `ToolPages`：`binomialExactTableExpr` / `hypergeometricExactTableExpr` 改 `seq(binomial(...), i=a..b)`，回归/卡方表达式改 `evalf([...])`；
  - `ToolChartData`：直方图密度/边界改 `seq(...)`，散点/回归直线/卡方比例改 Giac 向量与 `evalf`，图表数值同时由 Kotlin 计算；
  - `ToolPageLogic`：错位相减显示 `S(n) = (A*n + B)*q^n - B`；参数方程预设与提示改 `cos(t)/sin(t)/sqrt(2)/pi`；对称/圆的方程乘法改 `*`；三点法向量输出 Giac 向量 `[0, 0, 2/3]`；圆半径输出 `sqrt(2)`；
  - `ToolsActivity` 旧表达式（`With/Total/Rationalize/Table` 等）与 `tools/` 源码中 Mathematica 风格表达式清零。
- 测试：移除全部 **64** 处 `@Ignore`（Batch12 13、Batch13 8、Batch14 13、Batch16 3、Batch25 1、Batch31 1、Ocr2Medium 2、Ocr2High 1、ToolParityBatch9d 8、ToolParityBatch9e 14），共 `@Ignore` **64 → 0**；断言按 Giac/Kotlin 新口径修正（向量 `[...]`、`sqrt(...)` 小写、`*` 公式、新二分法输出 1.521423/1.414185 等）。
- `ExactApproxFormatter`：有理数精确串直接 BigDecimal 取近似，避免 `evalf` 有效位与位数口径歧义。

### 遗留 TODO
- 17 工具入口页本轮仍从 Manifest 摘除不可达（保留工具逻辑）；下一轮做「高中数学工具」插件时接入并打包。
- 工具页面层已不依赖 Giac 表达式；Giac 引擎继续服务控制台 / 函数面板 / PlotSampler 采样。

### 测试 / CI 证据
- 提交：`457a7bc`（工具迁移 + 测试恢复）、`95e9656` / `5b945a0`（编译修正）、`6722f3f`（测试源码断言修正）。
- Native (Android) CI run **51357176607**（`6722f3f`）全绿（native / release / report / release-handoff 成功；**tests=388 failures=0 errors=0 skipped=0**）。
- release APK：**13,516,446 字节**（13.52 MB decimal；闸门 6,750,000 report-only，`gate: OVER delta=+6,766,446`，主因 `libgiac_jni.so` 12,311,032 字节）；debug APK 18,103,633 字节。


## 2026-12-23 · 批次 65：拆 :plugin-api + :plugin-math-tools（17 工具插件化 + zip 打包，engine/giac）

### 已完成
- `:plugin-api`（`native/plugin-api/`，Android library）：迁出 `PluginApi.kt`（`PluginEntry` / `PluginHost` / `PLUGIN_API_VERSION=1` / `PluginToolPage` / `PluginConsoleCommand`），app `implementation(project(":plugin-api"))`；app 不再保留第二份。
- `:plugin-math-tools`（`native/plugin-math-tools/`，Android library，`compileOnly(project(":plugin-api"))` + compileOnly appcompat/material）：
  - 从 app 搬入 17 工具实现与依赖：`ToolsActivity.kt`→`MathToolsPageView`（View 承载，去掉 Activity/Toolbar/主题私有依赖，结果区改 TextView 回退）、`tools/{ToolCores,ToolPages,ToolPageLogic,ToolMath,ToolChartData,ToolRow,ToolCatalog,ExactApproxFormatter,CoalescingTaskRunner}.kt`、`ChartView/PlotView/PlotCore/PlotSampler/CurveSmoothing/SymjaApproxFormatter` 镜像到插件包 `com.nonvioce.cal.mathplugin`；app 内旧文件已删。
  - 插件入口 `com.nonvioce.cal.mathplugin.MathToolsPlugin`：`onCreate(host)` 注入 `PluginEval.host=host` 并注册 **17 个工具页**（id `tool-01-cuowei`…`tool-17-parametric-plot`），factory 返回 `MathToolsPageView(ctx, 工具名)`；求值统一 `host.evaluate(expr)`。
  - `src/main/assets/manifest.json`：`id=math-tools` / `name=高中数学工具` / `version=1.0.0` / `apiVersion=1` / `minAppVersion=1.2.5` / entry `com.nonvioce.cal.mathplugin.MathToolsPlugin`。
  - 打包任务 `:plugin-math-tools:packagePluginZip`：从 AAR 取 classes.jar，用 Android SDK `d8 --release --min-api 24 --lib android.jar` 生成 classes.dex，连同 manifest.json 打 `build/dist/math-tools-1.0.0.zip`。
- 宿主侧：`PluginRegistry.DEFAULT_REGISTRY_URL` 改为主仓库 `https://raw.githubusercontent.com/nonvioce/Someone-s-calculator/main/plugins/index.json`（索引/Release 后续放主仓库）；`PluginSystemTest` 同步 URL；插件管理页/代理页沿用原有注册列表展示。
- 测试：app 单测保留 388 条（新增 `TestEngineBridge` 将插件求值桥回宿主 Giac；受影响源码路径断言补插件模块候选路径并改「TexView/Toolbar」为插件承载口径）；插件模块新增 `MathToolsPluginTest`（3 条：17 工具注册、host.evaluate 委托、manifest 契约）。
- CI（native-ci.yml）：native job 增加 `:plugin-math-tools:testDebugUnitTest` / `:plugin-math-tools:packagePluginZip`，新增插件单测汇总、zip 字节记录与 `native-plugin-math-tools-<sha>` artifact 上传；release job 同步跑插件单测；invariant 检查改读插件模块页面源码。

### 测试 / CI 证据
- 代码提交 `64a4161`（拆分/实现/CI），`21d4023`（补 ToolInputException 可见性：宿主保留 PlotCore/PlotSampler 共用定义 + 插件 PlotCore 显式导入）；`PluginEval` 桥在单测由 `TestEngineBridge` 接回宿主 Giac 引擎。
- Native (Android) CI run **51364916031**（`21d4023`，run 228）全绿：native / release / report / release-handoff 成功。
  - app 单测：**tests=388 failures=0 errors=0 skipped=0**
  - 插件模块单测：**plugin_tests=3 failures=0 errors=0 skipped=0**
  - 插件包：`native/plugin-math-tools/build/dist/math-tools-1.0.0.zip` = **124,406 字节**（manifest.json + classes.dex；d8 --release --min-api 24），artifact `native-plugin-math-tools-21d40238…` 上传成功。
  - release APK：**13,516,446 字节**（13.52 MB decimal；size gate report-only OVER delta=+6,766,446，主因 `libgiac_jni.so` 12,311,032 字节，与批次 64 持平）；debug APK 17,972,619 字节。
  - 失败修复：首轮 run 51363847949 失败（app 保留的 PlotCore/PlotSampler 与插件 mathplugin/PlotCore 缺 ToolInputException 符号），`21d4023` 修复后转绿。

### 遗留 TODO
- 官方索引文件 `plugins/index.json` 尚未提交主仓库；Release zip / GitHub Release 未创建（按老板要求先不打 tag 不发 Release）。
- 插件包尚未在真机/模拟器做 DexClassLoader 端到端真加载（JVM 单测锁定入口注册 17 页、host.evaluate 委托、manifest 契约；宿主代理/管理页已可承载）。
- 结果区 TeX：插件内暂以等宽 TextView 展示 `row.text`（不依赖宿主私有 MathLayout/TexView），后续可在 plugin 自带轻量渲染或暴露 API 后恢复。
- 插件管理页的已安装插件卡片/官方库 UI 未做端到端截图验证；`PluginRegistry`/`PluginManifest` 字段已与 manifest.json 对齐。


## 2026-12-24 · 批次 70：二分法收口 —— Giac 精确有理数 + golden 语义容差（engine/giac）

### 已完成
- `computeBisectionPolynomial`（`native/plugin-math-tools/.../tools/ToolCores.kt`）：
  - 多项式系数、区间端点、tolerance 全部用 `glit` 精确整数/有理数送入 Giac，去掉 `evalf` 近似；
  - 程序内 `mid=(lo+hi)/2`、`abs(hi-lo)>tol`、端点异号与 `fc` 判零全部精确有理数比较，宽区间（±1e308）不再溢出成 infinity/undef；
  - 输出仍由 Giac 排版：root/error/rows 的 a,b,c,fc 统一在程序里 `evalf(...,15)` 后返回，Kotlin 侧用 `parseGiacNumber` 解析（不再自行 `toDouble()` 计算或丢弃 `undef`）。
- `ToolGoldenTest.bisectionMatchesDart`（`native/app/src/test/.../tools/ToolGoldenTest.kt`）：
  - 只对 bisection 改为语义容差比较：root/error/每行字段按输入 tolerance 或相对量级 `1e-9` 比较，iterations 允许与 Dart golden 相差 ±2；
  - 宽端点用例（`large-same-sign-endpoints`）Dart double 因 ULP 提前停在根/端点（51 行），精确有理数继续跑到 `maxIterations=1000`，该截断行数差异显式豁免，只比对共同前缀行；
  - `.error` 非法用例仍严格比对错误文案，其余工具 golden 保持原严格比对。
  - 注释已写明理由：Dart double 轨迹是退役 Flutter 规格书遗物，不可逐位复刻，Giac 精确算数学等价即可。

### 测试 / CI 证据
- 提交：`6fc8286`（fix(batch70)），已 push `engine/giac`。
- Native (Android) CI run **51390874031**（`6fc8286`）全绿：native / release / report / release-handoff 成功。
  - app 单测：**tests=388 failures=0 errors=0 skipped=0**（含 `Batch31Test > bisectionHandlesWideEndpointsAndPageCountMatchesRows`、`ToolGoldenTest > bisectionMatchesDart`）
  - 插件模块单测：**plugin_tests=3 failures=0 errors=0 skipped=0**
  - release APK：**13,516,446 字节**（13.52 MB decimal；size gate report-only OVER delta=+6,766,446，主因 `libgiac_jni.so` 12,311,032 字节）
  - 插件包 `math-tools-1.0.0.zip`：**131,779 字节**


## 2026-12-24 · 批次 71：预发布 APK 2.0.0-beta.1 + 高中数学工具插件 Release + plugins/index.json

### 已完成
- 版本：`native/version.properties` → `buildNumber=29` / `versionName=2.0.0-beta.1`（versionCode 2029）；`Batch30Test` 断言、`native/README.md`、`PluginRegistry` 注释同步。
- `build-apk.yml`（tag 发布）：
  - 补上 Giac 构建：缓存 `~/.cache/giac-probe`、NDK 27.0.12077973、`build_giac_android.sh` + `build_giac_host.sh`（输出 `jniLibs/arm64-v8a/libgiac_jni.so` 与 host 单测库）、记录 `.so` 体积；
  - tag 推导：`vX.Y.Z-beta.N` 若与 `version.properties` versionName 一致就采用其 buildNumber（2.0.0-beta.1 → 29 → 2029），否则回退历史 beta+N 映射；
  - Gradle 增跑 `:plugin-math-tools:testDebugUnitTest`；报告 artifact 带 giac 日志；
  - 体积闸门对齐 `native-ci.yml` 批次 59 改为 report-only（Giac `.so` 约 12.3MB，APK 必超 6,750,000 字节）。
- 新增 `.github/workflows/plugin-release.yml`：`plugin-math-tools-v*` tag → 构建 `:plugin-math-tools:packagePluginZip`（121KB 级）→ `gh release create` 附 `math-tools-<ver>.zip` → 计算 sha256/字节 → 生成 `plugins/index.json`（字段对齐 `PluginRegistry.kt`：`id/name/version/description/minAppVersion/sha256/url/sizeBytes`）并提交到 `main`；带失败诊断与 `engine/giac` 回退路径。
- 预发布 APK：tag `v2.0.0-beta.1` → `cf22964`，GitHub prerelease `app-arm64-v8a-release.apk` **13,516,450 字节**（发布签名，badging 校验 versionCode 2029 / versionName 2.0.0-beta.1，非 debug）。
- 插件 Release：tag `plugin-math-tools-v1.0.0` → `a27b623`，资产 `math-tools-1.0.0.zip` **131,779 字节**，sha256 `2035dd519428eb3954d9290fa3947055c82c9e926e400ddde8e799ae6baaf701`（重新下载校验一致）；`plugins/index.json` 已由 workflow 提交到 `main`（commit `1bac8d4`）。

### 测试 / CI 证据
- 提交：`4808d54`（版本/workflow）、`a27b623`（index 步骤诊断+回退）、`cf22964`（体积闸门 report-only + Registry 注释）。
- Native CI run **51451244932**（`4808d54`）全绿：native / release / report / release-handoff 成功。
- plugin-release run **51452175986**（`a27b623`）全绿；首次 run 51451311225 卡在 index 步骤，加诊断后重推 tag 成功。
- build-apk run **51453589820**（`v2.0.0-beta.1` @ `cf22964`）全绿：Giac 构建、单测、R8、badging、签名比对、Release 发布全部成功；首次 run 51452524780 因旧硬体积闸门失败。

### 遗留 TODO
- 预发布 `2.0.0-beta.1` 的 versionName 高于 `1.2.5`，App 内「检查更新」（取非 draft Release 最大 SemVer）会对旧版提示该预发布；正式版发布后自然收敛。
- 插件 Release workflow 只更新 `main` 的 `plugins/index.json`，未动 `main` 其他文件；`engine/giac` 与 `main` 仍分叉。
- 尚未在真机安装预发布 APK / DexClassLoader 加载插件端到端验证。

## 2026-12-24 · 批次 72：修复 Android 14+ 插件 dex 可写导致加载失败 + 预发布 2.0.0-beta.2

### 问题
- 真机（Android 15/16）装 `v2.0.0-beta.1` 启用「高中数学工具」报：
  `SecurityException: Writable dex file '/data/user/0/com.nonvioce.cal/files/plugins/math-tools/classes.dex' is not allowed.`
- 根因：Android 14+（targetSdk≥34）禁止 `DexClassLoader` 加载对应用可写的 dex；`PluginInstaller` 解压出的文件默认带写权限。

### 修复
- `PluginInstaller.kt`：新增 `makeFilesReadOnly(root)`（递归把普通文件设为只读，目录保留可写以便卸载/覆盖替换）与 `ensureDexReadOnly(dex)`（强制 `setWritable(false,false)`/`setReadOnly()`，以 `!canWrite()` 为准）；`install()` 解压完成后、原子替换前执行只读化并校验 `classes.dex` 不可写，否则抛 `PluginInstallException`；更新/重装走同一路径重新解压后再设只读。
- `PluginLoader.kt`：加载前调用 `ensureDexReadOnly(dexFile)`（兼容已安装的老插件目录）；构造 `DexClassLoader` 时捕获 `SecurityException`，强制只读后重试一次。
- 测试：`PluginSystemTest` 断言安装后 `classes.dex`/`assets/readme.txt` 只读且插件目录仍可写、新增 `ensureDexReadOnlyMakesLegacyWritableDexReadOnly`、源码契约断言加载前只读检查与 `SecurityException` 兜底；`Batch30Test` 版本断言同步 30 / 2.0.0-beta.2。
- 版本：`native/version.properties` → `buildNumber=30` / `versionName=2.0.0-beta.2`（versionCode 2030）；`native/README.md` 同步。

### 证据
- 提交：`13207ea`（fix + 版本），tag `v2.0.0-beta.2`；`engine/giac` 保留，未合 `main`，插件 zip/index 未动。
- Native CI run **51467316944**（`13207ea`）全绿：native / release / report / release-handoff 成功（handoff 按配置 skipped）。
- build-apk run **51467341530**（`v2.0.0-beta.2` @ `13207ea`）全绿：build job success（Giac 构建、单测、R8、badging 断言 versionCode 2030 / versionName 2.0.0-beta.2、签名校验、Release 发布）。
- 预发布：https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0-beta.2 （prerelease，非 draft），资产 `app-arm64-v8a-release.apk` **13,516,450 字节**；重新下载校验字节一致，sha256 `9d4ccd9aadd8fd4bb05899433fd07e8ad2eef5517546c2f9d3e022d1e3cdd6d9`。
- 遵循仓库约束未在本地编译；单测/构建以 GitHub Actions 结果为证，真机端到端加载待用户安装 beta.2 验证。

## 2026-12-24 · 批次 73：真机反馈 4 条（函数面板滚动 / solve `=` / `:=` / `ans`）+ Giac 语法审计

### 已修复
- **函数面板滑不到底**：`FunctionPaletteDialog.kt` 改为自建受屏幕约束 `Dialog`（高 84% 屏、宽 92% 屏上限 600dp，透明窗底 + 圆角容器），列表 `ScrollView` 改 `LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)` 吃掉剩余高度，`listHost` 底部 16dp 内边距，监听 IME inset 并设 `SOFT_INPUT_ADJUST_RESIZE`；不再把固定 360dp 的 ScrollView 嵌在 `MaterialAlertDialog` 外层滚动容器里（旧实现内层吃手势、外层滚不到最后一项）。
- **solve 键**：`CalcKeypad.SOLVE.longPress` 由 `==` 改为 `=`；solve prefill 无 `==` 残留；`Batch12Test`/`CalcKeypadTest` 断言同步。host Giac 探针实测 `solve(x^2-1=0, x) = list[-1,1]`。
- **SUBST/赋值键**：`CalcKeypad.SUBST` 标签 `/.→` → `:=`，`longPress` `=` → `:=`（label/payload 均为 `:=`）；`CalculatorActivity` 的 `KeyAction.SUBST` 改为 `input.insertLiteral(":=")`，不再插旧替换规则骨架。host Giac 探针实测 `probe_x := 5` → `5`、`probe_x+1` → `6`。
- **ans**：`CalculatorActivity` 的 `KeyAction.ANS` 插入 `ans`；历史预览/旧 `%` 显示统一为 `ans`（`MathLayout.displayMathText`）；`SymjaParser` 的 `%` 解析为 `ans`；控制台帮助 `%` → `ans`（`ConsoleCore.kt` 与 `lib/console_core.dart` 同步以保 golden）。Giac 内置 `ans` 读 `history_out`，而 JNI 直接 gen+eval 不写 `history_out`，故由 `SymjaMode.substituteAns` 在宿主把独立 `ans`/旧 `%` 注入为 `(上次结果)`，兼容 `2ans` 隐式乘法且不误伤 `x2ans`/`ansVar`。
- 测试：新增 `Batch73Test`（5 个用例：面板布局契约、键位语法、solve 序列化、ans 全链路、ans 注入边界）；`GiacProbeTest` 增加 `solveEquationProbe`/`assignmentProbe`；更新 `CalcKeypadTest`/`Batch12Test`/`Batch31Test`。

### 测试 / CI 证据
- 提交：`565e7e1`（4 条修复 + 测试）、`a99210d`（host Giac 探针）、`359e40e`（ans `2ans` 隐式乘法边界）。
- Native CI run **51472654590**（`359e40e`）全绿：native / release 成功，report 已产出 `native-success-51472654590`（release-handoff 按配置 skipped）。
  - app 单测（release）：**tests=396 failures=0 errors=0 skipped=0**；native job 日志 **399 PASSED**（含插件 / 探针）；plugin_tests=3 failures=0。
  - GIAC_PROBE：`solve(x^2-1=0, x) = list[-1,1]`、`probe_x := 5 = 5`、`probe_x+1 = 6`。
- 前置 run `51471780448`（`565e7e1`）、`51472192501`（`a99210d`）均全绿；`a99210d` 已验证 396 tests / 0 failures。
- 本轮未改版本号、未打 tag、未发 Release、未合 `main`。

### 待老板确认：仍不符合 Giac 语法习惯（本轮只列不改）
1. `keypad/CalcKeypad.kt:293` C 键长按 `P` payload=`FactorialPower`：Giac 无此函数名且 `GiacSyntax` 未映射 → 实际发送 `FactorialPower(a,b)`；`MathLayout.kt:492` 还把它显示成 `factorial`（语义错）。建议映射 Giac `perm(n,p)`（排列数）或下架该长按。
2. `parity/ExprAst.kt:77` `Brace` 序列化为 `{...}`、`ExprDoc.kt:254` 矩阵模板 `{{1,2},{3,4}}`：Giac 中 `{}` 是集合，列表/矩阵应为 `[[1,2],[3,4]]` / `list[...]`。
3. `parity/SymjaParser.kt:49-59,172,185-220` 仍解析 `Sin[x]`/`Solve[...]` 方括号调用、`==`、`->`、`{n,1,Infinity}`；运行时输入走 ExprDoc（仅 parity golden 使用），建议标注 legacy 并把新用例改 Giac 语法。
4. `parity/SolutionRules.kt:20,249-290,416-430` 仍以 `x->v`、`{{}}`、`Sqrt[]`/`Pi`/`I`/`E`/`Infinity` 为主；Giac `solve` 的 `list[x=1]` 只经 `formatGiacSolutionList` 纯文本、未进结构化/TeX。建议以 `list[...]`/`x=1` 为主路径，`->` 仅兜底。
5. `parity/MathLayout.kt:487-515,571-614,641-653` 显示层仍认 `==→=`、`Name[...]`、大写 `Sqrt/Abs/Surd/Log/N`，`atomOfText` 认 `->`/`/.`；`parity/SymjaMode.kt` 注释、`ToolsActivity.kt:240-241,277` 注释、`ParamHints.kt:11` 注释仍写 `Log[9]`/`N[Round[]]`/`Name[, , ]` 等旧口径。
6. `keypad/CalcKeypad.kt` 内部 payload 仍是 Mathematica 大写名（`Sin/Cos/Tan/Log/ArcSin/Binomial/Solve/D/Integrate/Sum/Product/Limit/Sqrt/Surd` + `Pi/E/I/Infinity`）依赖 `GiacSyntax` 映射；建议直接用 Giac 小写名/常量，减少 #1 类失配（`ANS` 键标签仍大写，插入已是 `ans`）。
7. `tools/ConsoleCore.kt:262`（及 `lib/console_core.dart:191`）帮助仍写「`a := 42 或 a = 42`」；Giac 中 `=` 是方程，建议只留 `a := 42`。
8. `engine/GiacCore.kt:18-24,140-154` 保留旧语法兼容层（`Clear[x]`/`Sin[x]`/`==→=`/顶层 `a = 1→a := 1`/`N[...]`）；建议文档注明仅旧存档兼容。
9. `tools/PlotSampler.kt:63-70` `isListResult` 把 `{...}` 当列表（Giac 是集合）；另 `plot ans` 走 `SymjaEvalPool` 未做 ans 注入（主计算/控制台求值走 `SymjaEngine` 已支持）。
10. `README.md` 仍写 Flutter + Symja 求值/`SymjaBridge`/Symja 语法/LGPL Symja 依赖；`native/README.md:29` 仍写 `SymjaEngine.kt —— Symja 直连`；建议更新为 Android native + Giac 1.2.4 / JNI。
11. 已扫 `functions.json` / `function_signatures.json`（各 123 项）：名称均为 Giac 可用名（`BesselI/J/K/Y/Gamma/Beta/Zeta` 是 Giac 内置大写名，`expand`/`log` 可用），无 `N[]`/`List[]`/`Sin[]` 残留。

## 2026-12-24 · 批次 74：修真机插件加载 CNFE（Android 16）+ 插件开发文档 + 预发布 2.0.0-beta.3

### 问题
- 真机（Android 16）装 `v2.0.0-beta.2`，启用「高中数学工具」报
  `加载失败：插件加载失败：ClassNotFoundException: com.nonvioce.cal.mathplugin.MathToolsPlugin`。
- beta.1 的 `SecurityException: Writable dex file` 已消失（只读修复生效，DexClassLoader 构造未抛），
  但 `Class.forName` 找不到类；核对 zip（131,779 字节）`classes.dex`（131 个类定义）确含
  `Lcom/nonvioce/cal/mathplugin/MathToolsPlugin;`，`manifest.entry` 正确。
- 推测根因：Android 16 ART 对「从文件路径加载的 dex」仍有额外限制/打开失败，DexPathList 打不开 dex 时
  `Class.forName` 表现成 CNFE。另发现宿主 release R8 开 `-repackageclasses 'x'` 且未 keep 插件 API，
  存在接口被改名后插件解析失败的风险。

### 修复
- `PluginLoader.kt`：API 26+ 改用 **`InMemoryDexClassLoader`**——把 `classes.dex` 读入
  `ByteBuffer.allocateDirect(len)`、`put` 后 `flip()` 加载，不走文件路径权限检查；API 24/25 回退
  `DexClassLoader` 旧逻辑（保留 `ensureDexReadOnly` 只读兜底与 `SecurityException` 重试）。
- 错误文案：新增 `describeThrowable`，catch Throwable 时把异常类名/message 与 cause 链（最多 6 层，
  ` ← caused by ` 连接）拼进 `PluginLoadResult.Failed`，例：
  `插件加载失败：ClassNotFoundException：... ← caused by SecurityException：...`；
  同时 `Log.e("PluginLoader", ..., t)` 打堆栈、成功 `Log.i`。`PluginManagerActivity` 原样显示。
- `app/proguard-rules.pro`：新增 keep 规则保留 `PluginEntry` / `PluginHost` / `PluginToolPage` /
  `PluginConsoleCommand` 原名，避免 R8 重打包/改名破坏宿主与插件 dex 的二进制契约。
- 测试：`PluginSystemTest` 源码契约改为断言 `InMemoryDexClassLoader(`、`ByteBuffer.allocateDirect`、
  API 26 分支、低版本 `DexClassLoader` 回退、cause 链文案、只读兜底、proguard keep；
  新增 `describeThrowableIncludesCauseChain`（JVM 直接验证 cause 链拼接）。
- 文档：新增 **`native/docs/PLUGIN-API.md`**（概览 / API 参考 / 插件制作与 `packagePluginZip` /
  发布与安装限制 / 真机踩坑 / 调试与手动安装 / 常见错误对照表），`native/README.md` 加索引。
- 版本：`native/version.properties` → `buildNumber=31` / `versionName=2.0.0-beta.3`（versionCode 2031）；
  `Batch30Test` 版本断言、`native/README.md` 同步。批次 73 的 4 条真机修复（函数面板滚动 / solve `=` /
  `:=` 赋值 / ans 注入）已包含在 `3f9b8d1` 及其前序提交中。

### 测试 / CI 证据
- 提交：`4ccad26`（loader 修复 + 测试 + proguard）、`1941779`（PLUGIN-API.md）、`a0ef929`（版本 31 / beta.3）。
- Native CI run **51474266589**（`a0ef929`）全绿：native / release 成功，report 产出 `native-success-51474266589`。
  - app 单测（release）：**tests=397 failures=0 errors=0 skipped=0**；native job 日志 400 PASSED
    （含 `PluginSystemTest.describeThrowableIncludesCauseChain`、`extensionIdValidationAndLoaderSourceContract`）；
    plugin_tests=3 failures=0；插件 zip 131,779 字节未变。
  - release badging：versionCode 2031 / versionName `2.0.0-beta.3`；R8 mapping 7,665,390 字节。
  - 批次 73 Giac 探针仍为 `solve(x^2-1=0, x) = list[-1,1]`、`probe_x := 5 = 5`、`probe_x+1 = 6`。
  - R8 mapping 核对：`PluginConsoleCommand/PluginEntry/PluginHost/PluginToolPage` 均保持原名
    （`com.nonvioce.cal.plugin.* -> com.nonvioce.cal.plugin.*`），keep 规则生效。
- 提交：`d99950b`（PLUGIN-API.md 补充 + README 索引 + PROGRESS 回填），tag `v2.0.0-beta.3`；
  `engine/giac` 保留，未合 `main`，插件 zip/index 未动。
- 最终 Native CI run **51475067109**（`d99950b`）全绿：native / release success，release tests=397 / 0 failures，
  plugin_tests=3 / 0 failures；badging versionCode 2031 / versionName `2.0.0-beta.3`。
- build-apk run **51475105340**（`v2.0.0-beta.3` @ `d99950b`）completed success。
- 预发布：https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0-beta.3
  （prerelease=True，draft=False），资产 `app-arm64-v8a-release.apk` **13,516,454 字节**；
  下载校验 sha256 `fb44efc84a659460d9c12e1928d202a82d67d47bea43c0cbf60c56ed146c3d4c`。
- 真机端到端加载待用户安装 beta.3 验证（Android 16 `InMemoryDexClassLoader` 路径需真机确认）。

## 2026-12-24 · 批次 75：修插件 `NoClassDefFoundError: kotlin.collections.CollectionsKt`（R8 重打包）+ 预发布 2.0.0-beta.4

### 问题与核对
- 真机 beta.3 启用官方插件报：
  `NoClassDefFoundError: Failed resolution of: Lkotlin/collections/CollectionsKt; ← caused by ClassNotFoundException: kotlin.collections.CollectionsKt`。
- 解析 `plugin-math-tools-v1.0.0/math-tools-1.0.0.zip` 的 `classes.dex`（131 个定义类、129 个外部引用）：
  必须由宿主提供的非 android/java 类 **45 个** = Kotlin stdlib **34**（`CollectionsKt`/`Intrinsics`/`StringsKt`/`Regex`/
  `MatchResult`/`Result`/`jvm.functions` 等）+ Material **7**（`MaterialButton`/`MaterialSwitch`/`RangeSlider`/
  `MaterialColors`/`R$attr`/`BaseOnChangeListener`/`RangeSlider$OnChangeListener`）+ `:plugin-api` **2**
  （`PluginEntry`/`PluginHost`，另 keep 了 `PluginToolPage`/`PluginConsoleCommand`）；`org.json` 2 个由 Android framework 提供。
- 核对 beta.3 release APK dex：`kotlin/**` 类型 **0**、上述 Material 类全部缺失、`x/*` 924 个；
  根因 = `-repackageclasses 'x'` 把未 keep 的 kotlin stdlib / Material 类重打包改名（`PluginEntry`/`PluginHost` 因批次 74 keep 仍在）。

### 修复
- `native/app/proguard-rules.pro`（保留批次 74 插件 API keep）：新增 `-keep class kotlin.** { *; }`、
  `-keep class com.google.android.material.** { *; }`、`-keep class androidx.appcompat.** { *; }`（完整保留类名与成员，
  防方法名被改写；允许插件按原名调用 Material/AppCompat 公共 API）。
- 新增 `native/scripts/check_plugin_runtime.py`：解析 release APK 的 `classes*.dex` type 表，校验 45 个运行时类名，
  缺任一类打印 `MISSING` 并给出 proguard 提示、exit 1；`native-ci.yml` release job 与 `build-apk.yml` 在 R8 mapping 后各加一步
  `校验插件运行时类名未被 R8 重打包（批次 75）`。
  实测：beta.3 APK `required=45 missing=41`（exit 1）；beta.4 APK `dex=1 types=4366 required=45 missing=0`（通过）。
- `native/docs/PLUGIN-API.md`：§3.1 补「插件可用运行时 = Android framework（含 org.json）+ Kotlin stdlib（宿主保留原名）+
  `:plugin-api` 接口 + 保留的 Material/AppCompat 公共 API」；新增 §5.9 真机踩坑（beta.3→beta.4）与注意事项：
  不要自带 kotlin-stdlib、不要依赖宿主被 R8 混淆/重打包的内部类；§6.5 错误对照表加对应行。
- 版本：`native/version.properties` → `buildNumber=32` / `versionName=2.0.0-beta.4`（versionCode 2032）；
  `Batch30Test`、`native/README.md` 同步；`PluginSystemTest` 增加 keep 规则与校验脚本契约断言。
- 插件 zip 未重发（`math-tools-1.0.0.zip` 仍 131,779 字节，sha256 `2035dd51...aaf701`）。

### 测试 / CI 证据
- 最终提交 `cfdbe5f`（tag `v2.0.0-beta.4`；`engine/giac` 保留，未合 `main`；过程中因测试相对路径修正 force 过 tag，
  旧 run 均失败于测试自身）。
- Native CI run **51510668638**（`cfdbe5f`）success：release 单测 **tests=397 failures=0 errors=0 skipped=0**，
  plugin_tests=3 / 0 failures；badging versionCode 2032 / versionName `2.0.0-beta.4`；R8 mapping 16,244,070 字节；
  release job 含批次 75 类名校验通过。
- build-apk run **51510676206**（`v2.0.0-beta.4` @ `cfdbe5f`）success：BUILD SUCCESSFUL，APK 15,209,370 字节，
  prerelease 已发布。
- 预发布：https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0-beta.4
  资产 `app-arm64-v8a-release.apk` **15,209,370 字节**，sha256 `71d8ba7ac6729a07a249116f2643057842a2f46dc1e8f372b0a6da3b2cc5b59d`
  （重新下载校验一致，GitHub 显示 digest 一致；`check_plugin_runtime.py` 校验 missing=0）。
- 体积变化：13,516,454 → 15,209,370（+1.69MB，完整 keep kotlin/material/appcompat；体积闸门仍 report-only）。

### 遗留 TODO
- 真机安装 beta.4 启用官方插件做端到端确认（Kotlin/Material 解析 + 工具页可用）。
- 如后续对体积敏感，可把 Material/AppCompat 从 `{ *; }` 收窄为插件实际引用的类清单（需同步 `check_plugin_runtime.py`）。

## 2026-12-24 · 批次 76：函数逐一实测排查（123 函数 + 键面 + 控制台）+ FactorialPower→perm + `:=` 长按 purge + 批次 73 审计清单收尾

### 已完成
- **`:=` 长按 `purge`**：`keypad/CalcKeypad.kt` `SUBST.longPress = choice("purge", FUNCTION_PREFIXED, "purge", listOf(""))`（与 solve/dx 同一模板，插 `purge(□)` 空槽）；`CalcKeypadTest`/`Batch73Test`/`Batch12Test`/`Batch76Test` 同步。
  - host Giac 实测：`a := 5`→`5`、`purge(a)`→`5`、随后 `a`→`a`（已清除）；`b := 7`→`7`、`purge(b)`→`7`、`b`→`b`；`purge(a, c)` 对缺失变量返回 `"No such variable a",3` 不抛错且清除已定义变量；`purge(x)`→`"No such variable x"`。
- **函数面板 123 函数 + 4 常量逐一实测**：新增 `FunctionAuditTest`（host Giac 1.2.4 JNI；按 `function_signatures.json` 真实样例走 `GiacCore.evaluateExact`，判定不报 ERROR、不原样返回未求值函数名；合法符号精确值要求 `evalf(...,10)` 得数值）+ `native/docs/FUNCTION-AUDIT.md` 全量表格。
  - 结果：**functions=123 passed=120 symbolic=3 failures=0**（`exp(1)`/`erf(1)`/`LambertW(1)` 为合法符号精确值，evalf 分别为 `2.718281828`/`0.8427007929`/`0.5671432904`）；常量 4/4（`pi→pi`、`e→exp(1)`、`i→i`、`infinity→infinity`）；键面函数 22 项、控制台 9 命令 + help 结构全过。
  - 修复：`FactorialPower` → `perm(n,k)`（C 长按 payload `perm`；`GiacSyntax` 旧名映射 `FactorialPower→perm`；`MathLayout` 显示 `perm` 不再显示成 `factorial`）；`rsolve` 样例补初值条件 `rsolve(u(n+1)=u(n)+1,u(n),u(0)=0)`→`[n]`；`prepend` 改参数顺序 `prepend([1,2],0)`→`[0,1,2]`；`iquorem` 多项式带余除法更名 `quorem`（`quorem(x^2+1,x-1)`→`[x+1,2]`；`iquorem` 仅支持整数 `iquorem(17,5)=[3,2]`）；`inter`→`remove`（Giac `inter` 是几何求交，`remove(2,[1,2,3])=[1,3]`）；`BesselI`/`BesselK`（Giac 1.2.4 返回未求值且 evalf 无法数值化）→ `Psi`（`Psi(1)=-euler_gamma`）/`LambertW`（`LambertW(1)` evalf `0.5671432904`）；`functions.json`/`function_signatures.json`/`lib/symja_functions.dart`/`parity/lib/function_catalog.dart` 同步。
- **批次 73 审计清单 1–10 收尾**：
  1. `FactorialPower` → `perm`（见上；键面/语法/显示/测试同步）。
  2. `{}` vs `[[...]]`：`ExprAst.kt` `Brace` 序列化 `[...]`（单个 `{1,2}`→`[1,2]`，矩阵模板 `[[1,2],[3,4]]`）；`lib/expr_node.dart` 同步；`ExprDoc.kt` 注释更新；`ExprDocScientificTest` 断言更新；golden 由 Dart 重新生成一致。
  3. `SymjaParser.kt`/`lib/expr_parse.dart` 标注 **legacy / parity 专用**；`SymjaMode`/`ParamHints`/`ToolsActivity` 注释改为 Giac；新用例（`Batch73Test`/`Batch12Test`/`Batch76Test`/`FunctionAuditTest`）全部 Giac 语法。
  4. `SolutionRules.kt` + `lib/solution_rules.dart` 新增 Giac 主路径 `list[x=1]`/`list[x=1,y=2]`/`list[list[...]]`/`x=1`（箭头 `->` 仅兜底）；`parseSolutionRules` 结构化返回 `SolutionGroup`，`formatCalculatorResult` 走结构化行，`solutionLineTex` 可生成 TeX；golden `solutionCases` 新增 9 个 Giac 形状。
  5. `MathLayout.kt` 显示层清理：移除大写函数名映射表、`Log[9]`/`Sqrt[]` 方括号重写、`==→=` 替换；`atomOfText` 不再认 `->`/`/.`；`SymjaMode.kt`/`ParamHints.kt`/`ConsoleActivity.kt`/`ToolsActivity.kt` 注释同步；`Batch39Test` 改 Giac 断言。
  6. `CalcKeypad.kt` payload 全部改 Giac 小写名/常量（`solve/diff/integrate/sum/product/limit/sin/cos/tan/log/log10/asin/acos/atan/infinity/i/binomial/perm/pi/e/surd`）；`CalculatorActivity` `keyDisplay` 改 `pi`/`infinity`、√ 用 `sqrt`；`ExprAst`/`lib/expr_node.dart` 的 `BigOp.needsUpper`/`Limit` 兼容小写 `limit`；`CalcKeypadTest`/`Batch26Test`/`Batch31Test` 同步。
  7. 控制台帮助只留 `a := 42`（`ConsoleCore.kt` + `lib/console_core.dart` 同步，golden 重生成）。
  8. `GiacCore.kt` 明确注释：`normalizeExpression` 旧 Mathematica 风格归一**仅旧存档/Flutter 历史兼容**，新输入直接 Giac。
  9. `PlotSampler.isListResult`（app + plugin 镜像）去掉 `{...}`（Giac 集合）；控制台 `plot` 先经 `SymjaEngine.substituteAns(expr)` 做 `ans` 注入（`SymjaEngine.lastOutput @Volatile` + `substituteAns`）；`PlotSamplerTest`/`Batch76Test` 覆盖。
  10. `README.md` / `native/README.md` 改写为 Android native（Kotlin）+ Giac 1.2.4（`e6a23b0`）JNI；Symja/Flutter 标注为已弃用历史与 golden 源；索引 `FUNCTION-AUDIT.md`。

### 测试 / CI 证据
- 提交：`9bbd9d8`（诊断探针）、`fe442ce`/`4918810`/`949af1e`（探针与中间修复）、`ddce8af`（坏函数修复 + 最终 FunctionAuditTest）、`69dba70`（函数实测报告 + keypad/控制台补充断言 + PROGRESS）、`b1150ee`（控制台测试可空引用整理）。
- Native CI run **51516501496**（`69dba70`）success：app 单测（release）**tests=411 failures=0 errors=0 skipped=0**；plugin_tests=3 failures=0；
  `FUNC_AUDIT SUMMARY functions=123 passed=120 symbolic=3 failures=0`；`Batch76Test` 10 项、`FunctionAuditTest` 4 项全过（含 keypad 22 项 host 断言、控制台 9 命令 + help 结构断言）。未改版本号/未打 tag。
- 前置 run **51515765610**（`ddce8af`）success：tests=409 failures=0；`b1150ee` 仅把 `p!!` 提为局部非空变量，测试逻辑不变。

## 2026-12-24 · 批次 77：插件测试补齐 + 真 ART 模拟器端到端加载 + 预发布 2.0.0-beta.5

### 已完成
- **真 ART 端到端（androidTest）**：新增 `native/app/src/androidTest/java/com/nonvioce/cal/plugin/PluginLoaderInstrumentedTest.kt`（AndroidX runner）2 条用例：
  1. `PluginManager.install(zip)`（真 `PluginInstaller` 解压 + dex 只读化）→ `PluginManager.loadEnabledPlugins`（API 26+ 真 `InMemoryDexClassLoader`）→ 加载官方 `math-tools-1.0.0.zip`，断言 `MathToolsPlugin` 实例化成功、17 个工具页注册（id/名称唯一且首尾为 `tool-01-cuowei`/`tool-17-parametric-plot`）、无控制台命令、错误为空、`classes.dex` 只读、`findToolPage` 命中、卸载后清空；
  2. 直接 `PluginLoader.load` 返回 `Ok` 且 `host.evaluate` 委托注入 lambda；`apiVersion` 过高与缺 `classes.dex` 的错误文案。
- **新增 CI job `android-instrumented`**（`native-ci.yml`）：`reactivecircus/android-emulator-runner@v2`（ubuntu-latest + KVM，API 34 `google_apis` x86_64 `pixel_5`）启动模拟器跑 `:app:connectedDebugAndroidTest`；前置 `:plugin-math-tools:packagePluginZip` 并拷 zip 到 `native/app/src/androidTest/assets/math-tools-1.0.0.zip`；上传 `native-androidtest-<sha>` artifact（日志/报告）。
  - 干净检出没有 arm64 `jniLibs/`，APK 无原生库可装 x86_64 模拟器；求值器为测试注入 lambda，不触发 Giac JNI（真 Giac 求值仍由 JVM 单测 host .so / arm64 真机覆盖）。
- **插件层 JVM 单测补齐**：
  - 新增 `native/app/src/test/java/com/nonvioce/cal/plugin/Batch77PluginTest.kt` **15 条**：manifest 类型/边界/64 字符 id/permissions 非法项/apiVersion 数值字符串/坏类型；官方公开 `plugins/index.json` 夹具（`src/test/resources/plugins/index.json`，sha256 `2035dd51…aaf701`、131779 字节）解析；空索引/大小写 sha256/`sizeBytes` 字符串/非法 scheme；sha256 `"abc"` 向量与大小写匹配；`normalizeEntryName` 全量非法路径；原始 zip 构造重复条目拒绝；条目数 >2048、manifest >256KiB、解压总量 >64MiB 上限；`ensureDexReadOnly` 缺失文件、卸载幂等/非法 id、缺失 zip、下载非法 URL；manager 扫描容错（隐藏目录/坏 manifest/缺 manifest/id 不匹配）与禁用/启用清错误/失败下载不留临时文件；`PluginLoader` 源码契约（无实现入口/API 过高文案、内存 dex、只读兜底、cause 链）；`describeThrowable` 空 message/6 层上限；`proguard-rules.pro` keep 规则（PluginEntry/Host/ToolPage/ConsoleCommand/kotlin/Material/AppCompat）与 `check_plugin_runtime.py` 类名回归。
  - 新增 `native/app/src/test/java/com/nonvioce/cal/plugin/MathToolsPluginE2ETest.kt` **2 条**：`MathToolsPlugin` 17 页注册与 `ToolCatalog` 名称/描述/id 稳定；17 个工具 core 经 `TestEngineBridge` + `PluginEval → PluginHost.evaluate → SymjaEvalPool` 真实 Giac 求值冒烟（含 `PlotSampler.sampleExplicit` 函数/参数方程采样）。
  - 合计 app 单测 411 → **428**（+15 +2），插件模块 3 条不变。
  - 调试过程：首轮 CI 仅 1 条新测试自身写目录失败（`File(".hidden").writeText`）已改为仅建目录；`android-emulator-runner` 多行续行被拆成 `Task '\'`，改为 `bash -c 'set -o pipefail; gradle … | tee …'` 单行后通过。**未发现新的生产代码 bug**（三次真机问题对应的 loader/proguard/只读逻辑均被测试锁住）。
- **文档**：`native/docs/PLUGIN-API.md` 新增 §7「测试与调试：插件测试矩阵」（JVM 单测清单、androidTest 流程、模拟器为什么不带 Giac .so、本机/CI 跑法）；顶部批次更新为 77。
- **版本**：`native/version.properties` → `buildNumber=33` / `versionName=2.0.0-beta.5`（versionCode 2033）；`Batch30Test`、`native/README.md` 同步。
- 插件 zip 未重发：正式发布资产仍为 `math-tools-1.0.0.zip` 131,779 字节 / sha256 `2035dd51…aaf701`（未改插件代码）；CI 测试用重打包 zip 131,757 字节（`d8` 环境差异，仅进 androidTest）。

### 测试 / CI 证据
- 提交：`8b26cdd`（首版测试/CI/版本/文档）、`1599d08`（修测试建目录 + 模拟器脚本单行，tag 指向此提交）。
- Native CI run **51520431434**（`1599d08`）全绿：`native` success、`release` success、`android-instrumented` success、`report` success（`handoff`/`release-handoff` skipped）。
  - app 单测 **tests=428 failures=0 errors=0 skipped=0**；`Batch77PluginTest` 15/15、`MathToolsPluginE2ETest` 2/2 PASSED；`plugin_tests=3 failures=0`；`FUNC_AUDIT SUMMARY functions=123 passed=120 symbolic=3 failures=0`。
  - `android-instrumented`：`Starting 2 tests on test(AVD) - 14` → `Finished 2 tests on test(AVD) - 14`，`BUILD SUCCESSFUL in 3m 9s`（真 ART/InMemoryDexClassLoader 加载官方插件成功）。
  - release：`plugin_runtime_check: dex=1 types=4366 required=45 missing=0`；R8 mapping 16,267,737 字节；versionCode 2033 / versionName `2.0.0-beta.5` / non-debuggable；APK 15,209,410 字节；debug APK 17,972,627 字节。
- build-apk run **51521542134**（`v2.0.0-beta.5` @ `1599d08`）success。
- 预发布：https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0-beta.5
  （prerelease=True，draft=False，published 2026-12-24T05:58:35Z）；资产 `app-arm64-v8a-release.apk` **15,209,410 字节**，
  sha256 `337c3de874b7c6eb7ae6e36d6fbd3fd2a6618fccd80603e9260b2757d0dfcb86`（重新下载校验一致，GitHub digest 一致）。

### 遗留
- x86_64 模拟器端到端只验证注册面与宿主注入求值，不触发 arm64 `libgiac_jni.so`；`host.evaluate` 真 Giac 结果需在 arm64 真机或 JVM host 单测验证（JVM 侧 17 工具已覆盖）。
- 后续可加一个「假插件」（非 `PluginEntry` / 构造抛异常）的 dex 夹具，在真机上验证失败文案与隔离（当前失败路径由源码契约 + 模拟器 API/缺 dex 用例覆盖）。

## 2026-12-24 · 批次 78：方括号键（长按花括号）+ 底行 `, 0 .` + ∏ 键显示修复 + 已注册工具/命令独立页

### 已完成
- **键盘括号**：`keypad/CalcKeypad.kt` `OPEN_BRACE`/`CLOSE_BRACE` 改短按 `[`/`]`（`KeyAction.CHAR`），长按 `{`/`}`（`choice("{"/"}", KeyAction.CHAR, ...)`，与其它键同一长按路径）。
- **底行顺序**：`primarySection` row 3 改为 `ANS, ], ,, 0, ., ↵(跨2列)`（col2=`,` `KeyAction.COMMA`、col3=`0`、col4=`.`）；`CalcKeypadTest`/`Batch13Test` 同步。
- **∏ 求积键按不出来的根因**：批次 76 把键面 payload 改为 Giac 小写名（`product`/`sum`/`integrate`/`limit`），但输入区排版 `MathLayout.bigOp` 与结果区 `TexLayout.bigOpBox` 仍按旧大写名比较（`"Product"` 等），小写 `product` 落入 `else -> "∑"`，长按 Σ 插入的 ∏ 被画成 ∑（看起来"按不出来"）；`integrate` 同样被画成 ∑ 且丢掉 `d<变量>`，`limit` 走不到 lim 排版分支。同时 Σ 长按 label 仍是希腊 `Π`（U+03A0）而非数学 ∏（U+220F）。
  - 修复：`MathLayout.kt` 新增 `bigOpGlyph(kind)` / `bigOpKind(kind)` 统一按小写归一（兼容旧大写名），`ExprLayout.bigOp` 与 `TexLayout.bigOpBox` 改用它；`ExprAst.BigOp.needsUpper` / `GiacSerializer.serializeBigOp` 同样用 `bigOpKind`（`limit` 大小写都按 3 槽）；`CalcKeypad.SUM.longPress` label 改 `"∏"`。
  - 序列化/求值：`product` 路径输出 `product(k, k, 1, 5)`；host Giac 求值已由 `FunctionAuditTest.keypadFunctionPayloadsEvaluateOnHostGiac` 锁定 `product(n, n, 1, 5) -> 120`（`sum(n, n, 1, 10) -> 55`、`limit(sin(x)/x, x, 0) -> 1` 照旧）。
  - 新增 `Batch78Test.productKeyRendersAsNaryProductAndSerializesToGiac`：断言 ∏ 字形映射、小写/大写兼容、`ExprLayout` 实际画出 `∏` 而非 `∑`、Σ/∫ 渲染不回退、`toGiac()` 输出。
- **插件页面拆分**：
  - 新增 `RegisteredPluginsActivity`（标题「已注册工具 / 命令」）：列启用插件注册的工具页（点「打开」进 `PluginToolHostActivity`，带 pluginId/toolId/title）与控制台命令（`name — help（插件 id）`）；空态提示「设置 → 插件管理」安装并启用插件；`onResume` 重新查询 `PluginManager.toolPages()/consoleCommands()` 重建刷新；沿用 MD3 / E-Ink / 樱花主题与 `WindowAppearance.applySystemBars`。
  - `CalculatorActivity` 顶栏 `onPlugins` 改跳 `RegisteredPluginsActivity`；`NavRailView` 插件图标标签改为「插件工具」，仍 4 项（插件工具/控制台/设置/关于），`NavRailMetrics` 352dp≤360dp 不变。
  - `PluginManagerActivity` 移除已注册工具/命令区块（去重，只保留已安装插件/启停/卸载/错误与官方插件库），仅由 `SettingsActivity`「插件管理」可达；`AndroidManifest.xml` 注册 `.RegisteredPluginsActivity`（不导出）。
  - `TopBarToolsNavTest`/`Batch63Test`/`Batch41NavRailTest` 同步；新增 `Batch78Test.registeredPluginsPageSplitContracts` 锁定源码/Manifest 契约。

### 测试 / CI 证据
- 提交：`14166f2`（批次 78 代码 + 测试 + Manifest）。
- Native CI run **51569968719**（`14166f2`）全绿：`native` success、`release` success、`android-instrumented` success、`report` success（`native` 步骤 14「编译 + 单元测试」/15「汇总插件单测」/18「采集 Giac 探针」成功；`release` 步骤 14「编译 + JVM 单测 + release（R8）」/16「汇总单测」/18 插件运行时类名校验成功）。
- 公开 API 无法获取单测日志原文（logs/artifacts 需鉴权），本批新增 `Batch78Test` 4 条（推算 app 单测 428 → 432）；未改版本号/未打 tag/未合 main/未发 Release。


## 2026-12-24 · 批次 79：「高中数学工具」插件 1.1.0 —— 17 工具逐一核对修复 + 插件 API 2 公式渲染（engine/giac）

### 已完成
- **插件 API 2**（`native/plugin-api/src/main/java/com/nonvioce/cal/plugin/PluginApi.kt`）：`PLUGIN_API_VERSION` `1 → 2`；`PluginHost` 新增：
  - `createFormulaView(context, tex, plainText, fontSizeSp): View`（宿主 `ui/MathFormulaView.kt`：`TexView` 排版 + 外层 `HorizontalScrollView`，不缩字号、超宽横滚、解析失败退回 `plainText`、MD3 / E-Ink 配色）；
  - `approxDigits(): Int`（读宿主 `AppSettings.approxDigits`，默认 10、0..15）、`isEInk(): Boolean`（读宿主主题）。
  - 宿主 `PluginHostImpl` 实现三方法；安装/加载校验仍是 `manifest.apiVersion > PLUGIN_API_VERSION` → 旧 `apiVersion: 1` 插件（1.0.0）继续可装/可加载，2 需新宿主，3 被拒。
- **插件结果区渲染**：`MathToolsPageView.renderResult` 的 `row.tex` 非空行改调 `PluginEval.host?.createFormulaView(...)`（旧宿主/单测回退等宽 `TextView`）；错位相减结果公式行等所有带 TeX 的行真正渲染（`rac`、`S_{n}`、`^{n}` 等），TeXR 解析失败由宿主 `TexView` 退回 `row.text`。
- **17 工具逐一核对**（新增 `native/docs/PLUGIN-TOOLS-AUDIT.md` 逐工具核对表）与修复：
  - 超几何/二项分布：`P(X = k)` 行保留 `精确分数 ≈ 小数` 文本并补 `rac{a}{b} pprox d` TeX（`ExactApproxFormatter.withApproxTex`；`N>2000` / `n>2000` 仍按 Dart 只给数值列）；EX/DX 精确+近似+TeX 不变。
  - 卷积分布列：`X + Y = …`、`概率总和` 行补分数 TeX（`withApproxTex`；`概率总和 = 1` 无 TeX）。
  - 对称变换：**修复模式 1 `C'` 符号错误**（直线 `Ax+By+C=0` 关于点 `(x,y)` 应为 `C' = -2Ax - 2By - C`，旧实现 `C - 2Ax - 2By` 在 `C≠0` 时静默算错；`C=0` 样例掩盖）；模式 0/1/2 近似 `evalf` 统一多取 10 位再排版。
  - 三点法向量 TeX：`GiacMath.texOf` 独立 `pi → \pi`。
  - 工具页不再硬编码 `approxDigits = 15` / `eInk = false`（批次 65 迁移遗留），改读宿主 `approxDigits()` / `isEInk()`（回退 10 / false）。
- **插件 1.1.0**：`manifest.json` `version 1.1.0` / `apiVersion 2` / `minAppVersion 2.0.0-beta.6`；`plugin-math-tools/build.gradle.kts` `pluginVersion = 1.1.0`；`native-ci.yml` 全套 zip 路径改 `math-tools-1.1.0.zip`；`plugin-release.yml` 默认 tag `plugin-math-tools-v1.1.0`、说明 apiVersion=2；`check_plugin_runtime.py` 注释同步（外部类清单不变）。
- **文档**：`native/docs/PLUGIN-API.md` 升至 API 2（`createFormulaView` / `approxDigits` / `isEInk`、manifest 示例 1.1.0、兼容规则、错误表）；新增 `native/docs/PLUGIN-TOOLS-AUDIT.md`（17 工具核对表 + 共性修复 + 测试证据）。
- **测试**：新增 `Batch79PluginTest`（14 条：API 2 兼容/旧 apiVersion 1、manifest 1.1.0、宿主/插件渲染接线、分布/卷积/错位相减 TeX、对称变换 `C'` 符号、approxDigits/isEInk、workflow 契约）；`ToolParityBatch9dTest`/`Batch13Test` 同步概率行 TeX 断言；`MathToolsPluginE2ETest`/`MathToolsPluginTest` 补新接口；`PluginLoaderInstrumentedTest` 改 1.1.0 并加 apiVersion=1 旧 manifest 兼容断言。

### 测试 / CI 证据
- 提交：`6d45dba`（API 2 + 渲染 + 校对修复 + 测试）、`84871db`（Batch13Test 断言同步）、`b0ca923`（approxDigits/isEInk）、`f3d6f6d`（apiVersion 3 拒绝层断言）、`18460e9`（withApproxTex 用例修正，tag `plugin-math-tools-v1.1.0`）。
- 前置失败与修复：run 51575381210（6d45dba）失败 3 条（Batch13Test P 行 TeX 旧断言、Batch79PluginTest 误以为解析层拒绝 apiVersion 3、withApproxTex 用例误调 `withApprox`）；run 51575802012/51576180808/51576556950 为后续中间提交，日志确认只剩未修用例（编译通过）。`18460e9` 修正后转绿。
- Native CI run **51576983517**（`18460e9`）全绿：`native` success、`release` success、`android-instrumented` success、`report` success（`result=success`；android-instrumented job `159409315753` 13 步全 success）。
  - app 单测（release）：**tests=442 failures=0 errors=0 skipped=0**（批次 77 实测 428 + 批次 78 新增 4 = 432 + 本批新增 `Batch79PluginTest` 10 条 = 442）；插件模块单测：**plugin_tests=3 failures=0 errors=0 skipped=0**；
  - CI 构建 zip：`math-tools-1.1.0.zip` **132,264 字节**（sha256 `2ffb9a11e68da7947c9ef868f577595b4232b3815400987dc7544ab8d7932889`，含时间戳与 Release 产物哈希不同）。
- **Release**：tag **`plugin-math-tools-v1.1.0`** → `18460e9`；`plugin-release.yml` 建 Release 资产 `math-tools-1.1.0.zip` **132,264 字节**、sha256 `8da6672b0761874f5dd305e26b3db61bf003c04c0e060b8b5f3a3361e02a95cd`（本地重新下载校验字节/sha256 一致；zip 仅 `manifest.json` + `classes.dex`，manifest 为 1.1.0/apiVersion 2/minAppVersion 2.0.0-beta.6）。
- `main` 的 `plugins/index.json` 已由 workflow 更新（commit `538e473` `chore(plugins): 更新 math-tools 插件索引到 1.1.0`）：version `1.1.0`、minAppVersion `2.0.0-beta.6`、sha256 `8da6672b…a95cd`、sizeBytes `132264`、url `https://github.com/nonvioce/Someone-s-calculator/releases/download/plugin-math-tools-v1.1.0/math-tools-1.1.0.zip`，核对一致。

### 遗留
- 插件 1.1.0 的公式渲染依赖宿主 API 2：旧宿主（2.0.0-beta.5，API 1）会在安装/加载阶段按 API 文案拒绝；`minAppVersion` 仅展示不做硬门控（文档口径），实际门控仍是 `manifest.apiVersion > PLUGIN_API_VERSION`。需批次 80 合 main 并随下一个宿主版本发布 API 2。
- 超几何/二项 `N>2000` / `n>2000` 仍按 Dart 规格只给数值列（无精确分数）；二分法/线性回归/统计图表/绘图类按 Dart 规格无精确值行。
- 错位相减结果行 label 原生沿用 ASCII `结果 S(n) = (A*n + B)*q^n - B`（Dart 为上下标形式），正文与公式一致；既有 parity 测试锁定。
- tag `18460e9` 提交树内误带入 1 个临时文件 `.tmp-actions.html`（本地抓取 CI 状态用），已在后续 docs 提交删除；不影响插件 zip/Release/index。
- 未合 `main` 代码（只 workflow 更新了 `plugins/index.json`）；未打 app tag/未发新宿主版本。

## 2026-12-24 · 批次 80：归档 Symja → engine/giac 合入 main → 发布 2.0.0-beta.6（versionCode 2034）

### 已完成
- **归档 Symja 后端**：在合并前给 `origin/main` 当时 HEAD `538e473` 打 annotated tag 并建同名分支 **`archive/symja-1.2.5`**（最后版本 1.2.5 / versionCode 2028，tag `v1.2.5` = `cc9ccc5`），已 push；新增 `native/docs/ARCHIVE.md`，README 版本说明加归档指引；旧的 `engine/symengine` 分支保留不删（死路）。
- **版本号**：`native/version.properties` → `buildNumber=34` / `versionName=2.0.0-beta.6`（versionCode **2034**）；`Batch30Test` 断言、`native/README.md` 同步。
- **合并到 main**：`engine/giac` 新增提交 `21a57d5`（归档文档 + 版本），`git checkout main && git merge --no-ff engine/giac` → merge commit **`742476f`**。无冲突：main 上的 `plugins/index.json`（1.1.0 / minAppVersion 2.0.0-beta.6）原样保留；`.github/workflows/plugin-release.yml` 未被合丢；`.tmp-actions.html` 未进入 main。
- 插件 1.1.0 依赖的宿主 API 2 随本版本进入 main：`PLUGIN_API_VERSION = 2`，`manifest.json` version 1.1.0 / apiVersion 2 / minAppVersion 2.0.0-beta.6。

### 测试 / CI 证据
- tag **`v2.0.0-beta.6`** → merge commit `742476f`；`build-apk` run **51579935795**（`v2.0.0-beta.6` @ `742476f`）success：Giac 构建、442 app 单测 + 3 插件单测、R8、badging（versionCode 2034 / versionName `2.0.0-beta.6`）、签名校验与 prerelease 发布全部通过。
- 预发布：https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0-beta.6 （prerelease=True，draft=False，published 2026-12-24T12:01:07Z）；资产 `app-arm64-v8a-release.apk` **15,209,434 字节**，sha256 `8b3b0d18e7d63dabacec15325be14739c71036c1b1182d50caf45ce2289c9a90`（本地重新下载校验字节/sha256 一致，GitHub digest 一致）。
- main Native CI run **51579924939**（`742476f`）全绿：`native` success、`release` success、`android-instrumented` success、`report` success、`release-handoff` success（`handoff` skipped）。app 单测 **tests=442 failures=0 errors=0 skipped=0**；插件单测 **plugin_tests=3 failures=0 errors=0 skipped=0**；release badging versionCode 2034 / versionName `2.0.0-beta.6`，签名 SHA-256 `50fb4b76…a64c55` match=true；release APK 15,209,434 字节，debug APK 17,972,659 字节。
- `engine/giac` 上同版本提交 `21a57d5` 的 Native CI run **51579872928** 亦 success（tests=442 / plugin_tests=3 / versionCode 2034）。
- `plugins/index.json`（main）核对：version `1.1.0`、minAppVersion `2.0.0-beta.6`、sha256 `8da6672b…a95cd`、sizeBytes 132264，URL 指向 `plugin-math-tools-v1.1.0`。

### 遗留
- 无功能改动；`engine/giac` 保留作历史分支；旧 `engine/symengine` 保留不删。



## 2026-12-24 · 批次 81：修复插件工具输入框 placeholder 截断 → 插件 1.1.1 发布

### 已完成
- **根因**：`ToolsActivity.kt` 输入框 `setSingleLine(true)` 且 placeholder 文案过长；三点法向量 x/y/z、对称变换直线 A/B/C 等三列等宽输入框在窄列被截成「例如 2/3、sqr」「Ax + By + C =」，圆的方程/直方图/二分法等长提示同样被截断。
- **全量文案缩短（17 个工具 / 67 个 `FieldSpec` + 5 个动态行字面量）**：
  - 三点法向量 9 格 → `如 2/3`；对称变换点 → `如 1/2`、直线/原直线/对称轴系数 → `如 1`；圆的方程 → `如 1/2`；卡方 2×2 → `左上/右上/左下/右下`；直方图 → `如 0`/`如 1`/`和为 1`/`如 3/4`；线性回归与混合方差 → `空格分隔`；二项 → `如 4`/`如 1/3`；超几何 → `如 10`/`如 4`/`如 3`；二分法 → `如 x^3-x-2`/`如 1`/`如 2`/`如 0.0001`/`如 100`；n 边形染色 → `整数≥3`/`正整数`；分组分配保持 `正整数`；错位相减 → `如 1/2`/`如 1`；函数图像动态行 → `如 x^2`；统计图表动态行 → `数据名`/`如 10`；卷积动态行 → `如 0`/`如 1/2`；参数方程 → `如 cos(t)`/`如 sin(t)`/`如 0`/`如 6.3`/`如 0.1`。
  - 长说明移到 `pageNoteFor` 页面说明行：直方图（空格分隔且和为 1、百分位数 0~1 比例可留空）、二项（n 非负整数、p 0~1 分数或小数）、二分法（变量用 x、a/b/精度可填分数或小数）、三点法向量（分数/sqrt(2)/pi）、圆的方程（分数或小数）、对称变换（按模式说明 Ax+By+C=0 / Px+Qy+R=0 系数）、错位相减（分数或小数）、函数图像绘制（变量用 x、示例表达式）、参数方程绘图（t 的表达式示例）。
- **渲染层防截断**（`newFieldEdit`）：placeholder 用 `AbsoluteSizeSpan` 11sp 小一号字，`isSingleLine=false` + `maxLines=2` + `ellipsize=null` + `setHorizontallyScrolling(false)`，窄列可换行不省略；输入过滤 `\n → 空格` 并设 `IME_ACTION_DONE`，保持单行提交语义，`sqrt(2)`/分数/普通文本输入不受影响；统计图表动态行统一改走 `newFieldEdit`（去掉另一套 `setSingleLine(true)` 的 `EditText`）。
- **新增 `ToolHints.kt`**（纯 Kotlin）：`HINT_TEXT_SIZE_SP=11f`、`HINT_MAX_LINES=2`、`MAX_HINT_HALF_WIDTH=10`、`halfWidth()`/`fitsHint()`；`MathToolsPluginTest` 3 → **6 条**（新增：全部 67 个 FieldSpec 与动态字面量提示宽度 ≤10；旧长文案不得回归 + 页面说明/小字号两行布局契约；宽度规则报告用例），并断言 manifest 1.1.1 与 `pluginVersion = "1.1.1"` 同步。
- **版本与既有测试同步**：`manifest.json` → 1.1.1（apiVersion 2 / minAppVersion 2.0.0-beta.6 不变）；`build.gradle.kts` → 1.1.1；`Batch79PluginTest` / `Batch25Test` 旧提示与版本断言同步；`PluginLoaderInstrumentedTest` 改 `math-tools-1.1.1.zip` / version 1.1.1；`native-ci.yml` 与 `plugin-release.yml` 产物路径/默认 tag 改 1.1.1。
- **app 侧主界面/设置排查**：`CalculatorActivity` 输入区为自绘 `EditView` 无 placeholder；`ConsoleActivity` 提示「输入表达式或 help」、`FunctionPaletteDialog` 提示「函数名或中文说明」均为全宽短文案；`SettingsActivity` 无输入框 placeholder（更新说明 `maxLines=4` ellipsize 为版本说明非输入提示）——均不存在同类截断，无需改动。

### 测试 / CI 证据
- 提交：`80f6f14`（代码 + 测试 + 版本 + workflow），tag **`plugin-math-tools-v1.1.1`** → `80f6f14`。
- Native CI run **51604351804**（`80f6f14` @ main）全绿：`native` success（编译 + 单测 + 汇总插件单测 + 打包 1.1.1 zip success）、`release` success、`android-instrumented` success（真 ART 加载 1.1.1 zip）、`report` success、`release-handoff` success（`handoff` skipped）；插件模块单测 6 条通过。
- 插件发布 run **51604550059**（tag `plugin-math-tools-v1.1.1`）全绿：编译 + 插件单测 + 打包、sha256/字节校验、上传 artifact、建 Release、更新 main `plugins/index.json`、输出摘要全部 success。
- Release：https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-math-tools-v1.1.1 （prerelease=false，draft=false）；资产 `math-tools-1.1.1.zip` **133,694 字节**，sha256 **`b906a12571c7ed922368bd5d60924271adc5e972c855235afe4d21e7a96a1318`**（GitHub Release API asset size/digest 与 index 一致；zip 仅 `classes.dex` + `manifest.json`，manifest 1.1.1 / apiVersion 2 / minAppVersion 2.0.0-beta.6）。
- `main` 的 `plugins/index.json` 已由 workflow 更新（commit `952b091` `chore(plugins): 更新 math-tools 插件索引到 1.1.1`）：version `1.1.1`、minAppVersion `2.0.0-beta.6`、sha256 `b906a125…6a1318`、sizeBytes `133694`、url `https://github.com/nonvioce/Someone-s-calculator/releases/download/plugin-math-tools-v1.1.1/math-tools-1.1.1.zip`，核对一致。

### 遗留
- 插件 1.1.1 无功能/计算口径改动，仅输入提示与版本号；`apiVersion 2` / `minAppVersion 2.0.0-beta.6` 不变。
- 未改 Dart 侧工具页（Flutter 版已归档弃用）；原生 app 侧无同类截断。

## 2026-12-24 · 批次 82：卷积/分布精确分数收口 + 插件 1.1.2 + 正式版 v2.0.0（versionCode 2035）

### 已完成
- **卷积分布列**：`ToolPageLogic.computeConvolutionRows` 原本已给「精确 ≈ 近似」并带 `\frac{a}{b} \approx d` TeX；本批排查发现真正的精确性缺口在 `GiacMath.exactLit`：写成 `0.2/0.4` 这类小数分数时只包一层括号交给 Giac，Giac 会把小数除法当近似。改为**分子、分母分别转精确有理**（`0.2/0.4` → `(2/10)/(4/10)` → `1/2`），0.2 → 1/5 等纯小数路径保持一致；卷积概率/取值、二项/超几何等精确列统一受益。
- **其它分布类工具审计**：卡方 K²、直方图统计、混合方差、二项/超几何既有精确分数+近似+TeX；分组分配/染色为整数结果（精确=近似单行精确输出）；线性回归/二分法按 Dart 规格仅数值；无新增「只有小数」的概率列需要补。
- **测试**：新增 `Batch82PluginTest`（4 条：小数概率卷积 `1/20 ≈ 0.05`、`7/20 ≈ 0.35`、`3/5 ≈ 0.6` 与 `\frac` TeX、概率总和精确 `1`；`0.2/0.4` 小数分数有理化；卡方/直方图/分组分配审计；插件 1.1.2 / 宿主 2.0.0 / workflow 契约）；`MathToolsPluginTest` 补 `exactLit` 纯字符串用例（6 → 7 条）。
- **插件 1.1.2**：`manifest.json` / `plugin-math-tools/build.gradle.kts` → 1.1.2（apiVersion 2）；`minAppVersion` 保持 `2.0.0-beta.6`（`PluginLoader` / `PluginInstaller` 实际门控只比较 `apiVersion > PLUGIN_API_VERSION`，`minAppVersion` 仅索引/页面展示，不改可确保已装 beta.6 的用户不被卡）；`native-ci.yml` / `plugin-release.yml` zip 路径/默认 tag 同步 1.1.2；`Batch79PluginTest` / `PluginLoaderInstrumentedTest` 版本断言同步。
- **正式版 v2.0.0**：`native/version.properties` → `versionName=2.0.0` / `buildNumber=35`（versionCode **2035**）；`Batch30Test` 断言、`native/README.md` 同步；关于页仍读 `BuildConfig.VERSION_NAME` 不硬编码。
- **提交**：`6589256`（代码 + 测试 + 版本 + workflow）；tag **`plugin-math-tools-v1.1.2`**、**`v2.0.0`** → `6589256`。

### 测试 / CI 证据
- Native CI run **51608315382**（`6589256` @ main）全绿：`native` / `release` / `android-instrumented` / `report` / `release-handoff` 均 success；app 单测 **tests=446 failures=0 errors=0 skipped=0**；插件单测 **plugin_tests=7 failures=0 errors=0 skipped=0**；release badging versionCode 2035 / versionName `2.0.0`，签名 SHA-256 `50fb4b76…a64c55` match=true；插件 zip 133,767 字节；debug APK 17,972,647 字节。
- 插件发布 run **51608404383**（tag `plugin-math-tools-v1.1.2`）success：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-math-tools-v1.1.2 （prerelease=false，draft=false）；资产 `math-tools-1.1.2.zip` **133,767 字节**，sha256 **`243cbaafc11e6d217c0e2dea740ae22c4663e6231836e2d3e65cb4c406261e82`**（本地下载校验一致；zip 仅 `manifest.json` + `classes.dex`，manifest 1.1.2 / apiVersion 2 / minAppVersion 2.0.0-beta.6）；main `plugins/index.json` 已由 workflow 更新（commit `3a41f69`）：version `1.1.2`、minAppVersion `2.0.0-beta.6`、sha256 `243cbaaf…61e82`、sizeBytes 133767、url 指向 `plugin-math-tools-v1.1.2`。
- 正式版构建 run **51608404634**（tag `v2.0.0`）success：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.0 （prerelease=false，draft=false，**latest=true**，published 2026-12-24T14:54:09Z）；资产 `app-arm64-v8a-release.apk` **15,209,430 字节**，sha256 **`f29de43c722db4567aa258edf5a588f46e5dcd7d644bb97a1a43d42de16465f0`**（GitHub Release API digest 与本地下载校验一致）；badging versionCode **2035** / versionName **2.0.0**（非 debug），签名校验 match=true。

### 遗留
- 卷积精确分数逻辑/TeX 在批次 79 已存在；本批实际补的是小数分数精确字面量回归与专项测试，未改 Dart 侧。
- `minAppVersion` 保持 `2.0.0-beta.6`（宿主无 semver 比较逻辑，兼容已装 beta 用户）。

## 2026-12-24 · 批次 83：修复 ⁿ√（surd）根指数不可编辑/长按被吞 + 正式版 v2.0.1（versionCode 2036）

### 已完成
- **根指数编辑**：`ExprDoc` 的 `nextArgument` 进入已有内容的参数槽时整段选中，`insert`/`insertChar` 有选区时先删选区再插入；评分/预置根指数 `2` 直接键入即可替换（旧行为拼成 `32`/`23`）。
- **命中与布局**：`MathLayout.applyHit` 点击单字面量槽选中可替换；surd 根指数左移到 `0.85` 避免根号钩子穿过数字；空槽最小可点尺寸按字号缩放（20px 基准倍率 1）。
- **长按被吞**：`KeypadView` 长按期间 `requestDisallowInterceptTouchEvent`，避免 `ScrollView` 拦截长按。
- **历史预览 TeX**：`SolutionRules` 的 `TexWriter` 识别 Giac 小写 `sqrt`/`surd`/`abs`；Dart `lib/expr_node.dart` 同步。
- **测试与版本**：新增 `Batch83Test`（10 条）；`native/version.properties` → `versionName=2.0.1` / `buildNumber=36`（versionCode **2036**），`Batch30Test`/`Batch82PluginTest` 断言与 `native/README.md` 同步。
- **提交**：`83ec759`（代码 + 测试 + 版本）已 push 到 `main`；tag **`v2.0.1`** → `83ec759`。

### 测试 / CI 证据
- Native CI run **51682878006**（`83ec759` @ main）全绿：`native` / `release` / `android-instrumented` / `report` / `release-handoff` 均 success（`handoff` skipped）。
- 正式版构建 run **51683717576**（tag `v2.0.1`）success：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.1 （prerelease=false，draft=false，**latest=true**，published 2026-12-24T23:11:40Z）；资产 `app-arm64-v8a-release.apk` **15,209,434 字节**，sha256 **`bf37afd7a9dcdab95f6f0668de404821bbeddd24fb05f6aad53c5e815ef79bbe`**（GitHub release asset digest 与本地下载校验一致）；workflow 断言 badging versionCode **2036** / versionName **2.0.1**（非 debug）通过。

### 遗留
- 插件 zip 无改动，本批未重发插件。

## 2026-12-24 · 批次 84：绘图代码从 App 本体移出（含控制台 plot）+ 正式版 v2.0.2（versionCode 2037）

### 已完成
- **App 侧删除**：`native/app` 的 `ui/PlotView.kt`、`tools/PlotCore.kt`、`tools/PlotSampler.kt`，以及仅被绘图使用的双份残留 `ui/ChartTypes.kt`、`ui/CurveSmoothing.kt`（插件已自带 `mathplugin/*` 同源实现）。
- **控制台 `plot` 命令移除**：`ConsoleCore.kt` 命令表/`ConsoleOp.PLOT`/解析分支，`ConsoleActivity.kt` 的 `ConsoleOp.PLOT -> plot()`、plot 渲染与 `plotColors()` 删除（`plotExecutor` 改名 `commandExecutor` 留给插件控制台命令）；帮助文案随命令表移除。
- **引擎分派移除**：`SymjaEngine.plotSync`、`SymjaEngine.substituteAns(expr)`、`SymjaEvalPool.evaluateWithTimeout` 删除；`SymjaEngine` 主计算 `SymjaMode.substituteAns` 保留。
- **Dart 规格书与 golden 同步**：`lib/console_core.dart` / `lib/console_commands.dart` / `lib/console_page.dart` 去掉 `plot` 命令、枚举与绘图分支；`parity/bin/generate_golden.dart` 移除 `plot` golden 段、`plot_sample_core` 导入与 console plot 用例（补 clear/approx/del 用例）；`test/console_autocomplete_test.dart`、`test/widget_test.dart`、`test/symja_mode_test.dart` 同步。
- **插件自足核对**：`native/plugin-math-tools/src/main/java/com/nonvioce/cal/mathplugin/{PlotCore,PlotSampler,PlotView,CurveSmoothing}.kt` 均保留且不引用宿主已删类；`PlotSampler` 经 `PluginEval.evaluateWithTimeout → PluginHost.evaluate`（Giac `evalf` 采样）；插件主源码 0 改动，zip 不重发；`check_plugin_runtime.py` 宿主类清单本就不含 Plot*，不变。
- **测试**：删除 app 侧 `PlotSamplerTest` 2 条与 `ToolGoldenTest` 6 条 plot golden、`Batch31Test`/`Batch76Test`/`Ocr2HighFixesTest` 各 1 条 app plot 断言，`Batch27Test` 保留 MathRender 断言；其余 17 工具/插件测试改引 `com.nonvioce.cal.mathplugin.*`；插件 `MathToolsPluginTest` 7 → 11 条（`PlotSampler` 走 `host.evaluate`、非有限点/NaN、`PlotCore` 断点与边距、插件自足）；新增 `Batch84Test` 5 条（app 无 plot 源码/命令/引擎分派、插件自足、版本 2.0.2/37）。
- **正式版 v2.0.2**：`native/version.properties` → `versionName=2.0.2` / `buildNumber=37`（versionCode **2037**）；`Batch30Test`/`Batch82PluginTest` 断言与 `native/README.md` 同步；`README.md`、`native/docs/PLUGIN-API.md`、`native/docs/TOOL-PARITY.md` 描述同步。
- **提交**：`6731283`（代码 + 测试 + 版本 + 文档）已 push 到 `main`；tag **`v2.0.2`** → `6731283`。

### 测试 / CI 证据
- Native CI run **51687923159**（`6731283` @ main）全绿：`native` / `release` / `android-instrumented` / `report` / `release-handoff` 均 success（`handoff` skipped）；app 单测 **450**（@Test 456 → 删 11 + 新增 5）；插件单测 **11**（7 + 新增 4）。
- 正式版构建 run **51688554524**（tag `v2.0.2`）success（3m 9s）：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.2 （prerelease=false，draft=false，**latest=true**）；资产 `app-arm64-v8a-release.apk` **15,193,050 字节**，sha256 **`4f8ab809b330ad36a9e25392aa3b5bff6432bc90f36a39a5e7caec04f3c5a180`**（GitHub asset digest 与本地下载校验一致）；APK `AndroidManifest.xml` 实测 versionCode **2037** / versionName **2.0.2**。

### 遗留
- 插件主源码与 zip 未改动，本批未重发插件。
- 已弃用 Flutter 版除控制台规格书/golden 外未动（`lib/tools/function_plotter.dart` 等仍为历史 parity 源，不进入原生 App/APK）。

## 2026-12-25 · 批次 85：显示层 ln/lg/C/P 别名 + 插件数字键盘输入 + 正式版 v2.0.3（versionCode 2038）+ 插件 1.1.3

### 已完成
- **显示层别名**：`displayFunctionName` / `displayMathText` / TeX / 解列表结果文本统一显示 `ln`/`lg`/`C`/`P`；内部序列化与求值仍保持 `log`/`log10`/`binomial`/`perm`，双参数 `log(x,10)` 不误映射；涉及 `MathLayout.kt`、`SolutionRules.kt`；新增 `Batch85Test`，同步 `Batch30Test`/`Batch39Test`/`Batch76Test`/`Batch84Test` 等断言。
- **插件输入键盘**：`ToolsActivity.kt` 所有输入框改数字键盘（`number|decimal|signed` + 自定义 `DigitsKeyListener`），放行分数 `2/3`、括号、`√`、`π`、`-1`、`1.5` 等写法；`GiacMath.kt` 增加 `normalizeInput` 归一化，并修复 KDoc 中 `*/` 提前闭合注释；插件单测 `MathToolsPluginTest` 11 → **13** 条。
- **版本与提交**：`native/version.properties` → `versionName=2.0.3` / `buildNumber=38`（versionCode **2038**）；插件 `manifest.json` / `build.gradle.kts` → 1.1.3（apiVersion 2 / minAppVersion 2.0.0-beta.6）；`native-ci.yml` / `plugin-release.yml` 产物路径与默认 tag 同步；提交 `5842ae3`、`eff9529`、`3e68b57`、`8cb4c25` 已 push 到 `main`；tag **`v2.0.3`**、**`plugin-math-tools-v1.1.3`** → `8cb4c25`。

### 测试 / CI 证据
- Native CI run **51718998403**（`8cb4c25` @ main）全绿（`result=success`；`native` / `release` 均 success）：app 单测 **tests=455 failures=0 errors=0 skipped=0**；插件单测 **plugin_tests=13 failures=0 errors=0 skipped=0**；release APK **15,193,050 字节**，badging versionCode **2038** / versionName **2.0.3**，签名 SHA-256 `50fb4b76…a64c55` match=true；debug APK 17,956,263 字节；CI 构建的插件 zip `math-tools-1.1.3.zip` **135,275 字节**（sha256 `608a983436cdc716fb27827d4f1ea3f32aee13b05380116703bb75fcade9d3af`，含时间戳与 Release 产物哈希不同）。
- 正式版构建 run **51719563486**（tag `v2.0.3` @ `8cb4c25`）success（`build-log-51719563486` 分支记录 `ci: success` + `apk-size`/`badging`）：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.0.3 （draft=false，prerelease=false，**latest=true**，`/releases/latest` 跳转到该页，updated 2026-12-25T03:51:11Z）；资产 `app-arm64-v8a-release.apk` **15,193,050 字节**，sha256 **`ed95e773424981f51f7b2a4651da02599b5d3b58ec31f1a4e9c698d87273025c`**（本地重新下载校验字节/sha256 一致）；badging versionCode **2038** / versionName **2.0.3**。
- 插件发布 run **51719555483**（tag `plugin-math-tools-v1.1.3`）success：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-math-tools-v1.1.3 （draft=false，prerelease=false，非 latest，updated 2026-12-25T03:49:22Z）；资产 `math-tools-1.1.3.zip` **135,275 字节**，sha256 **`d1fac070a9a33c924cde2a1bf03aa35b735c4dc73b121cdbebdb300b9c30035a`**（本地下载校验一致；zip 仅 `manifest.json` + `classes.dex`，manifest 1.1.3 / apiVersion 2 / minAppVersion 2.0.0-beta.6）。
- `main` 的 `plugins/index.json` 已由 workflow 更新（commit `51cb30c` `chore(plugins): 更新 math-tools 插件索引到 1.1.3`）：version `1.1.3`、minAppVersion `2.0.0-beta.6`、sha256 `d1fac070…c30035a`、sizeBytes `135275`、url `https://github.com/nonvioce/Someone-s-calculator/releases/download/plugin-math-tools-v1.1.3/math-tools-1.1.3.zip`，与 Release 资产核对一致。

### 遗留
- 无阻塞；插件 `minAppVersion` 保持 `2.0.0-beta.6`、apiVersion 2 不变。
- CI 构建的插件 zip（`608a9834…`）与 Release 资产（`d1fac070…`）哈希不同，原因是 zip 时间戳；字节数一致，App 安装/索引以 Release 资产 sha256 为准。

## 2026-12-28 · 批次 88：Giac 原生库 ThinLTO 压缩体积（`libgiac_jni.so` 12.31 MB → 10.98 MB）+ 预发布 v2.1.0-beta.2

### 已完成
- **体积解剖**：对 v2.1.0-beta.1 已发布 APK 里的 `libgiac_jni.so` 做节区统计：`.text` 8,284,680 /
  `.eh_frame` 1,351,448 / `.gcc_except_table` 1,097,344 / `.rodata` 613,208 / `.eh_frame_hdr` 410,372 /
  `.rela.dyn` 361,272 / `.data.rel.ro` 162,368。异常与回溯表合计 2.86 MB（23%），`.rodata` 只有 0.61 MB，
  说明「删帮助文本/删源文件」这类减功能做法收益小、代价大，直接排除。
- **实测矩阵**（新增 `.github/workflows/giac-size.yml` + `giac-size.sh`，run **52299153906**，
  结果在分支 `giac-size-52299153906-base` / `-lto`）：base 12,311,032；base+`--icf=all` 11,492,824；
  base+`--no-eh-frame-hdr` 11,900,472；base+`-z noseparate-code` 12,311,032（0 收益）；
  **base+`-flto=thin` 10,984,752（-1,326,280，-10.8%）**；lto+`--icf=all` 10,966,992（只再省 17,788）。
- **采用 ThinLTO**：`native/scripts/build_giac_android.sh` 编译与链接都加 `-flto=thin`；
  `--icf=safe` 保持不变（叠加 `--icf=all` 只多省 17,788 字节，却会合并地址被取用的同名函数）；
  `--no-eh-frame-hdr` 不采用（删掉 libunwind 的 FDE 二分表，异常回溯有失效风险）。
  构建日志新增节区体积一行（`llvm-size -A`），便于后续复核 `.text` / 异常表占比。
- **功能验证**（新增 `.github/workflows/giac-verify.yml` / `giac-verify.sh` / `giac-probe.sh`，run **52306876336**）：
  宿主 x86_64 库两组对照——控制组 `g++ -Oz`（15,378,264 字节）vs 实验组 `g++ -Oz -flto=auto`（13,972,440 字节，-9.1%）；
  各用 JNI 探针跑 74 行输出（48 条求值 + 5 条 30 位 evalf + 3 条 TeX + 会话赋值/函数定义/变量列表/purge/reset），
  **两组 diff 为空**，即 LTO 没有改变任何一条 Giac 结果。
  （镜像无 `ld.lld`，故两组统一用 g++；arm64 侧是 NDK clang `-flto=thin`，属已知局限。）
- **版本**：`native/version.properties` → `versionName=2.1.0-beta.2` / `buildNumber=41`（versionCode **2041**）；
  `Batch30Test` / `Batch84Test` / `Batch85Test` / `Batch82PluginTest` 断言与 `native/README.md` 同步。
- **文档**：`native/docs/SIZE-PLAN.md` 追加批次 88（解剖表 + 实测矩阵 + 取舍理由 + 为什么不做 `useLegacyPackaging`）；
  `build-apk.yml` 体积报告注释同步（`.so` 12.3 MB → 约 11.0 MB）。

### 测试 / CI 证据
- Native CI run **52301321369**（`fe10177` @ main）全绿：`native` / `release` / `android-instrumented` / `report` / `release-handoff` 均 success；
  app 单测 **tests=469 failures=0 errors=0 skipped=0**；插件单测 **plugin_tests=31 failures=0 errors=0 skipped=0**；
  release APK **13,882,838 字节**（v2.1.0-beta.1 为 15,209,438，**-1,326,600 字节 / -8.7%**）；
  `libgiac_jni.so` **10,984,432 字节**（原 12,311,032）；badging versionCode **2041** / versionName **2.1.0-beta.2**；
  Giac arm64 构建 compile 35 s + link 42 s（比改造前更快）。
- 体积矩阵 run **52299153906**（结果分支 `giac-size-52299153906-base` / `-lto`）、功能验证 run **52306876336**
  （结果分支 `giac-verify-52306876336-no-lto` / `-lto`）见上。
- 预发布构建 run **52307488655**（tag `v2.1.0-beta.2` @ `b4a4270`）success：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.1.0-beta.2 （draft=false，**prerelease=true**，不占 Latest）；资产 `app-arm64-v8a-release.apk` **13,882,838 字节**，sha256 `680ca82f52b30b08b4a7d2f903f0b0c3f8d9c22f37f8c8f247a4d1a52a1174bf`；badging versionCode **2041** / versionName **2.1.0-beta.2**；体积表 `lib=10,984,432` / `dex=1,898,741` / `res=304,092` / `assets=6,863` / `other=564,163`（6,750,000 闸门仍 report-only，`delta=+7,132,838`）。

### 遗留
- arm64 库无法在 CI 上跑功能测试：x86_64 的 LTO 验证只能证明「LTO 流程没把 Giac 算错」，
  不能替代 arm64 真机冒烟；正式版 2.1.0 之前建议真机跑一遍 `docs/FUNCTION-AUDIT.md` 的核心函数。
- 未改 `packaging.jniLibs.useLegacyPackaging`（压缩 `.so` 能让下载再小 6–7 MB，但设备占用反而多一份）。
- `.eh_frame` + `.gcc_except_table` + `.eh_frame_hdr` 仍有约 2.4 MB，C++ 异常语义下不建议再动。

## 2026-12-28 · 批次 89：压缩打包 + review 12 条缺陷全修 + 关于页精简 + 正式版 v2.1.0

### 打包
- `native/app/build.gradle.kts` 新增 `packaging { jniLibs { useLegacyPackaging = true } }`：`.so` 在 APK 内压缩，下载更小；
  代价是安装时解压、装机后多占一份 `.so`，并放弃 Android 11+ 的「不压缩直接 mmap」。
  批次 88 文档里「不压缩」的结论作废（见 `SIZE-PLAN.md` 批次 89 段）。

### 缺陷修复（review 12 条）
高：
1. `GiacCore` 新增 `:=` 标量赋值识别（`ASSIGN_COLON`），`a := 42` 从此进会话定义表；
   `SymjaEngine.exportDefsSync()` 失败 / 超时改返回 **null**，`CalculatorActivity` / `ConsoleActivity`
   按 null 跳过保存，不再用空列表覆盖磁盘 defs。
2. `SymjaEngine.evaluateAsync` 改「内核提交 + 独立看门狗线程等 Future」：超时不再依赖内核线程跑完；
   `SymjaEvalPool` 新增 `kernelStuck` 中毒标记（native 调用不可安全中断，卡死期间新求值直接失败，
   任务 finally 自动恢复），`evaluateSync` / `exportDefsSync` / `importDefsSync` / `variablesSync` 同步快速失败。
3. MCP 插件：默认只绑回环 `127.0.0.1`、每次启动生成 48 位十六进制随机令牌、`/mcp` 与 `/__control/stop`
   全部强制令牌（`MessageDigest.isEqual` 常量时间比较）、移除全部 `Access-Control-*` 头（`OPTIONS` → 405）、
   `/health` 只回令牌 SHA-256 指纹；「允许局域网访问」开关默认关闭。
中：
4. MCP 健康探测改 `RemoteProbeGate`：连续 3 次失败才清理 `run_port` / `run_token`，探测读超时放宽到 1500ms，
   等待旧实例退出总超时 5000ms 且需连续 2 次确认；`/health` 走独立读取通道，不占 4 线程工具池。
5. `PluginManager.install()` 装完立即加载（原先要等下次进插件页 / 重启）。
6. `PluginManager.loadOnStartup` 改幂等（`ensureLoadedBlocking`），进插件页不再每次全量重载；
   MCP 停止 / 被接管时关闭执行器与看门狗。
7. 数学工具插件绘图改批量 `evalf([...])`（每批最多 128 点，2000 点从 2000 次调用降到 16 次），
   新增顶层逗号解析（识别括号 / 引号嵌套），解析失败整批退化逐点；`PluginEval` 去掉永不触发的假超时。
低：
8. 冷启动主线程与后台线程双重加载：随第 6 条的幂等化一并消除。
9. 二分法内部函数 `pua_legacy_bis_*` / `pua_bis_*` 定义前先 purge、结束（含异常路径）finally 再 purge；
   宿主 `GiacCore` 新增 `purge(...)` 识别，同步清会话定义表。
10. `CalculatorActivity` 历史对话框持引用并在 `onDestroy` dismiss（WindowLeaked）。
11. `PluginInstaller` 升级替换改「旧目录先挪到 `.backup-*` → 换新 → 成功后删旧」，rename 失败可回滚。
12. 跨插件同名控制台命令改列表（按插件 id 排序），卸载 / 禁用后自动落到下一个；
    顺带修掉「注册用原名、查询用小写」的键不一致。

### 关于页
- 移除「LGPL 说明」与「致谢」两段，`AboutInfo` 的 `LGPL_NOTE` / `THANKS` 常量一并删除，`AboutInfoTest` 同步。

### 版本
- `native/version.properties` → `versionName=2.1.0` / `buildNumber=42`（versionCode **2042**）；
  `Batch30Test` / `Batch84Test` / `Batch85Test` / `Batch82PluginTest` 断言同步。
- 插件：`math-tools` 1.1.3 → **1.1.4**、`mcp-server` 1.0.0 → **1.0.1**
  （manifest / build.gradle.kts / `SERVER_VERSION` / native-ci 产物路径 / 发布工作流默认 tag /
  宿主与插件单测断言 / `PLUGIN-API.md` 同步）。

### 测试
- 新增 `Batch89Test`（宿主侧 10 条：压缩打包、正式版版本、`:=` 进会话定义、`purge` 清会话定义、
  导出失败不覆盖磁盘、超时看门狗与中毒标记、安装即加载与幂等、同名命令、原子替换、对话框 dismiss）。
- `AboutInfoTest` 新增「关于页不含 LGPL / 致谢」契约；`Batch32Test` / `Batch87McpPluginTest` 按新实现同步。

### 测试 / CI 证据
- 首次 run **52332181269**（`1c402d2`）失败：`:plugin-mcp-server:testDebugUnitTest` 的
  `McpPluginTest.manifestMatchesPluginEntryAndApiVersion` 仍断言 manifest 版本 1.0.0（插件已升 1.0.1）；
  `03329ea` 修正后重跑。
- Native CI run **52333008980**（`03329ea` @ main）全绿：`native` / `release` / `android-instrumented` /
  `report` / `release-handoff` 均 success；app 单测 **tests=480 failures=0 errors=0 skipped=0**；
  插件单测 **plugin_tests=47 failures=0 errors=0 skipped=0**；release APK **8,687,334 字节**（v2.1.0-beta.2 为
  13,882,838，**-5,195,504 字节 / -37.4%**）；badging versionCode **2042** / versionName **2.1.0**；
  签名 `signer_sha256=50fb4b76…a64c55` match=true；CI 插件 zip：`math-tools-1.1.4.zip` 135,878 /
  `eink-theme-1.0.0.zip` 2,153 / `mcp-server-1.0.1.zip` 41,559。
- 正式版 run **52334336995**（tag `v2.1.0` @ `03329ea`）success：
  Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.1.0
  （draft=false，**prerelease=false**，占 Latest）；资产 `app-arm64-v8a-release.apk` **8,687,334 字节**，
  sha256 `4dcbddcdfd30da90a7cf3cd4d249b8ffd141c5c9201a07723d04732d8fbaab8d`（本地下载校验一致）。
  APK 内 `lib/arm64-v8a/libgiac_jni.so` 为 **deflate 压缩**（未压缩 10,984,432 → 压缩后 5,803,189），
  确认 `useLegacyPackaging` 生效。
- 插件发布：run **52336090937**（tag `plugin-math-tools-v1.1.4`）success →
  Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-math-tools-v1.1.4 ，
  资产 `math-tools-1.1.4.zip` **135,878 字节**，sha256 `09653e5d308fee914f64d7aec0f7872244ec1a2bf34bfb722299bf555fe2c79f`；
  run **52336971342**（tag `plugin-mcp-server-v1.0.1`）success →
  Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-mcp-server-v1.0.1 ，
  资产 `mcp-server-1.0.1.zip` **41,559 字节**，sha256 `c756e5a6124d82382beb4937a9be328825ca8628cf4dd3d2869915bf86ad0c9b`。
  main 的 `plugins/index.json` 已由两个 workflow 更新（`fe2c3e8` / `29ce615`）：math-tools 1.1.4、mcp-server 1.0.1。

### 遗留
- 压缩打包下 AGP 报 `Unable to strip the following libraries, packaging them as they are: libgiac_jni.so`；
  APK 内该条目未压缩大小仍是 10,984,432（与 `giac-size.txt` 一致），未见体积异常，但建议真机安装后跑一遍冒烟。
- arm64 库仍无法在 CI 上跑功能测试：宿主 x86_64 探针只覆盖求值路径，不覆盖真机加载 / 压缩库解压路径。
- MCP「默认只绑回环 + 强制令牌」是行为变更：局域网使用要显式打开开关，旧客户端需改成带令牌请求。
- 求值超时只能做「看门狗 + 中毒标记」：native 调用不可安全中断，卡死期间要等它自己返回或重启 App。

## 2026-12-29 · 批次 90：review 第 1 轮（7 条缺陷）

### 缺陷与修法
高：
1. **`kernelStuck` 置位竞态导致永久误判卡死**（`SymjaEngine` / `SymjaEvalPool`）：原先 `cancel(true)` 后只看 `started` 就置位，
   任务刚好跑完也会被永久标记，且唯一清除点是 `submitKernel` 的 finally——而所有入口都被门禁拦住，
   控制台 `reset` 走的 `worker.execute` 又清不了标记。改为 `KernelTask` 增加 `finished`，
   置位改走 `markStuckIfRunning`（与任务 finally 共用 `synchronized(task)`，只有「真进了 native 且尚未结束」才标记）；
   `clearVariableAsync` / `clearAllAsync` / `variablesAsync` 全部改走 `submitKernel`，恢复动作执行完自动解除卡死。
中：
2. **超时从提交时刻起算，排队等待被计入**（`SymjaEngine.evaluateAsync`）：改为先 `startedLatch.await` 等任务真正开始，
   再按「开始时刻 + timeoutMs」算剩余预算；排队超时有独立提示，不再误报求值超时。
3. **MCP HTTP 读线程池无界**（`McpHttp`）：reader 是 cached pool 且每条连接在鉴权前就阻塞读请求头，
   开局域网后可被海量空连接耗尽。新增 `Semaphore(MAX_READER_CONNECTIONS=32)` 并发闸门（超限直接关连接），
   请求头读超时从 15s 收紧到 5s。
4. **三条内核路径绕过 `submitKernel`**（`clearVariableAsync` / `clearAllAsync` / `variablesAsync` / `importDefsSync`）：
   既无统一超时也不参与卡死标记维护，且 `importDefsSync` 是无超时 `get()`，启动线程会永久挂死。
   全部改走 `submitKernel`；`variablesSync` / `importDefsSync` 补超时（导入 10s）并在超时时标记卡死。
5. **绘图把宿主 `"Error: ..."` 当解析失败退化逐点**（`PlotSampler`）：宿主失败/超时/卡死返回的是文本不是异常，
   此前会静默全 NaN 且在唯一内核线程上二次堆积。新增 `isHostError`，批量与逐点路径都按错误处理。
低：
6. **插件升级备份/回滚不可靠**（`PluginInstaller`）：回滚 `renameTo` 失败被忽略，插件会凭空消失。
   回滚失败改为抛出并给出备份绝对路径；新增 `recoverBackups(pluginsDir)`（目标缺失则回滚，否则清理残留），
   `PluginManager.loadEnabledPlugins` 启动时调用。
7. **`install()` 在全局锁内做 dex 读取与插件初始化**（`PluginManager`）：阻塞 UI 线程上的主题/命令/工具页查询。
   拆出 `loadPluginResult`（锁外 I/O）+ `applyLoadResultLocked`（锁内只更新注册表），
   安装与重新启用改走锁外的 `loadPlugin`。

### 顺带修的待确认项
- `GiacCore` 的 `purge(...)` 清理改放 `finally`：未定义符号 purge 可能返回 ERROR，此前只在成功时才清会话定义表。
- `mcp-server-release.yml` 的 Release 说明改为「默认只监听回环 + 需带访问令牌」。

### 测试
- 新增 `Batch90Test`（10 条：卡死标记竞态、正常求值不留标记、排队/执行分开计时、内核旁路清零、
  MCP 连接闸门、绘图宿主错误、备份回滚与启动恢复（含 `recoverBackups` 真跑）、锁外加载、purge finally）。
- `Batch89Test` 的卡死标记断言同步到 `markStuckIfRunning`。

## 2026-12-29 · 批次 91：review 第 2 轮（8 条缺陷）

### 缺陷与修法
中：
1. **批次 90 回归：`loadPlugin` 锁外加载与禁用 / 卸载 / 并发加载竞态**（`PluginManager`）：
   锁外加载期间用户可能关掉开关或卸载，在途结果仍会把已禁用 / 已卸载插件注册回来。
   新增每插件加载代号（`loadTokens` / `loadTokenSeq`）：加载前 `nextLoadTokenLocked`，禁用 / 卸载 / 覆盖安装
   推进代号（`invalidateLoadLocked`），apply 时代号不一致就丢弃并注销；同时核对 `stateStore.isEnabled(id)`
   与插件目录是否还在。卸载改为「先失效代号再删目录」。
2. **直方图页面层缺少不变量校验**（`ToolPages.computeHistogramRows`）：组距 `d<=0` 会得到反向 edges、
   零宽柱与无意义统计量，负频率会得到负概率。页面层补 `d>0` 与频率非负校验（核心层 `ToolCores` 早有，页面层漏了）。
3. **工具页状态保存 / 恢复全是死代码**（`ToolsActivity.saveState` 无调用方、`initPage` 永远收到 null）：
   进程回收或配置变更重建后 17 个工具的输入全部回退。新增**可选**接口 `PluginStatefulView`
   （`plugin-api`，新增接口不改 `PluginToolPage`，宿主用 `is` 判断，老插件不受影响）；
   `PluginToolHostActivity` 在 `onSaveInstanceState` 保存、创建 View 后恢复；`MathToolsPageView` 实现该接口。
低：
4. **二分法精度拒绝分数但页面说明承诺支持**（`ToolPageLogic.computeBisectionRows`）：改用
   `GiacMath.requireFraction` 解析并给出准确文案。
5. **对称变换 mode 1 缺「A、B 不能同时为 0」校验**（`ToolPageLogic`）：补 `rejectDegenerateLine(v[0], v[1])`。
6. **统计图表数值不接受分数**（`ToolCores.computeStatisticalCharts`）：改走 `parseNumber`（支持 `1/2`）。
7. **`Batch90Test` 假通过**：6 条只有源码字符串断言。补行为级用例——`onKernel` 成功不留标记、
   真超时标记卡死且调用返回后自动解除；插件侧补「宿主返回 `Error: ...` 文本」的 FakeHost 行为测试；
   真引擎用例加与 `GiacProbeTest` 同口径的平台守卫（避免各平台红绿不一致）。
8. **`giac-verify.yml` 构建 / 探针 `continue-on-error: true`**：失败也是绿。去掉两处（保留「回传结果」）。

### 顺带修的待确认项
- `PluginInstaller` 备份名时间戳改 `kotlin.math.abs(System.nanoTime())`：`nanoTime` 为负时
  `recoverBackups` 的正则会把 id 解析错并删掉唯一备份。

### 测试
- 新增 `Batch91Test`（6 条：加载代号失效、状态保存/恢复链路、工具页面层校验、备份名、giac-verify 失败变红）。
- `Batch91Test` 补 2 条行为级用例 + 平台守卫；`MathToolsPluginTest` 补宿主错误文本行为测试。

## 2026-12-29 · 批次 92：review 第 3 轮（10 条缺陷）

### 缺陷与修法
高：
1. **R8 会重命名批次 91 新增的 `PluginStatefulView`，正式包里 17 个工具页全部打不开**：
   `proguard-rules.pro` 与 `check_plugin_runtime.py` 都没有覆盖该接口。
2. **新增插件 API 类型却没升 API 版本 / 插件版本**：旧宿主（已发布的 2.1.0）加载新 math-tools 时
   `MathToolsPageView` 解析接口直接 `NoClassDefFoundError`。
   → **两条一起从根上消除**：撤掉 `PluginStatefulView` 接口，改用 **Android 自带的 View 状态机制**：
   宿主给插件 View 一个稳定 id（新增 `res/values/ids.xml` 的 `plugin_tool_host_view`），
   插件重写 `onSaveInstanceState` / `onRestoreInstanceState`（内部用已有的 `saveState` / `initPage`）。
   插件 API 零改动 → 无 R8 改名风险、无旧宿主兼容问题。
中：
3. **`loadPlugin` 作废分支的 `unregisterLocked` 会抹掉更新那次加载刚注册好的结果**：作废分支改为只丢弃结果。
4. **状态恢复对 4 个 autoRun 工具会先按默认输入算一遍、再按存档算一遍**：首次建 UI 改为
   `initPage(null, runAuto = false)`，自动计算挪到 `onAttachedToWindow` 的 post 任务，
   `onRestoreInstanceState` 触发时取消该任务并按存档重建后只算一次。
5. **MCP `Semaphore(32)` 只约束读请求阶段，工具池队列仍无界**：新增 `pendingGate`（`MAX_PENDING_REQUESTS=64`）
   覆盖「排队 + 执行」整个生命周期，超限直接回 503。
6. **`ToolParityBatch9eTest` 在 golden 缺失时静默通过**：三条 `?: return` 改 `?: error(...)`。
低：
7. **`Batch91Test` 断言的是注释文本**：改为断言真实代码 `rejectDegenerateLine(v[0], v[1])`；
   状态保存相关断言同步到新的 View 机制。
8. **二分法精度不再接受科学计数法**：已由批次 91 的纯 Kotlin `parseTolerance` 解决（`toDoubleOrNull` 接受 `1e-6`）。
9. **`parseNumber` 把引擎错误吞成「不是有效数字」**：只捕获 `NumberFormatException` 映射为语法错误，
   引擎异常原样透传；统计图表不再用 `runCatching` 吞掉引擎错误。
10. **MCP `integrate` 只给一个积分限时静默按不定积分算**：补 `lower` / `upper` 必须同时提供或都不提供的参数校验。

### 测试
- `Batch91Test` 状态保存断言改写为「不得新增插件 API 类型 + View 状态机制」；对称变换断言改锁真实代码。
- `Ocr2HighFixesTest` 的精度文案断言同步到批次 91 的新文案。

### 测试 / CI 证据（三轮汇总）
- 第 1 轮（批次 90）：首次 run **52527693640**（`53db32e`）红——`Batch90Test` 正则里有 Kotlin 不支持的 `\(` 转义；
  修完又有 run **52528932113** 红——`Batch89Test` 仍断言旧的 `loadPluginLocked(fresh, context)`；
  最终 run **52530000350**（`db6d3d8`）全绿。
- 第 2 轮（批次 91）：run **52530498960**（`9e4ca5c`）红——二分法精度改 `requireFraction` 后多打一次宿主，
  打乱 `MathToolsPluginTest` 的 FakeHost 桩；改纯 Kotlin `parseTolerance` 后 run **52531688785**（`82235aa`）红——
  `Ocr2HighFixesTest` 仍断言旧文案；文案同步后随批次 92 一起验证。
  同批触发的 `giac-verify.yml` run **52530499251** 在去掉 `continue-on-error` 后仍 success。
- 第 3 轮（批次 92）：run **52533261298**（`21d6738`）红——`ToolsActivity` 重复定义 `onDetachedFromWindow`；
  run **52534123364** / **52534891077** 红——MCP `integrate` 单限用例与 `toolCall` 辅助函数的「不应有协议错误」断言冲突；
  最终 run **52535651942**（`5705882`）全绿：app 单测 **tests=496 failures=0**、插件单测 **plugin_tests=48 failures=0**、
  release APK **8,687,930 字节**、badging versionCode **2042** / versionName **2.1.0**。

### 遗留
- （已过期，批次 96 已发版）这三轮的修复当时还没发版，源码与已发布 zip 已经不同；
  批次 96 升版本号后发布为 **v2.1.1 / math-tools 1.1.5 / mcp-server 1.0.2**。
- arm64 真机仍未冒烟；`PluginToolHostActivity` 冷启动时 `ensureLoadedBlocking` 可能在主线程等插件加载完成（ANR 风险未实测）。
- `PluginStatefulView` 方案已废弃（改用 View 状态机制），若将来仍要跨宿主传状态，需先升 `PLUGIN_API_VERSION` 并同步插件 `apiVersion`。

## 2026-12-30 · 批次 93：review 第 4 轮（7 条缺陷）

### 缺陷与修法
高：
1. **插件工具页状态经 Parcel 恢复必崩**（`ToolsActivity` / `PluginToolHostActivity`）：批次 92 的
   `PageSavedState` 是插件 dex 里的私有 `Parcelable`，类名会写进 Parcel；状态一旦经 system_server 往返
   （开发者选项「不保留活动」/ 进程被回收后返回 / 系统重建），宿主 classloader 找不到该类 →
   `BadParcelableException`，宿主页直接崩（进程内旋转走内存 Bundle 所以看不出来）。
   改为 `onSaveInstanceState` 直接返回**纯 `Bundle`**（boot classloader、只装基本类型），
   `onRestoreInstanceState` 判 `state is Bundle` 后重建；`PageSavedState` 整体删除。
中：
2. **线性回归输入含分数时图表静默消失**（`ToolChartData.regressionChartData`）：端点用 raw token 做
   `toDoubleOrNull` / `toDouble`，`"1/2"` 抛 `NumberFormatException` 被上层 `runCatching` 吞掉。
   改为用已算好的数值 `xVals` 定位最小/最大索引；`ToolsActivity` 去掉外层 `runCatching`（不再静默丢图）。
3. **MCP `integrate` 对显式 JSON `null` 边界处理错误**（`McpApi`）：Android 的 `optString` 对
   `JSONObject.NULL` 返回字符串 `"null"`（JVM org.json 才返回 fallback），会把合法的不定积分请求拒掉、
   或拼出 `integrate(..., null, null)`。改为先 `args.isNull(...)` 判空。
低：
4. **二项分布「成功概率 p」仍用 `runCatching` 吞引擎错误**（`ToolsActivity`）：与批次 92 口径对齐，
   引擎异常原样透传，只有语法错误才报范围提示。
5. **`limit` 清空极限值后把字面量 `Null` 送进 Giac**（`ExprDoc.incompleteBoundsError`）：
   补 `limit` 分支，给「limit 的极限值还没填」可读提示。
6. **`MathToolsPageView` detach 后 `taskRunner` 永久关闭**：重新 attach 后「计算」永远卡在「计算中…」。
   `CoalescingTaskRunner` 新增 `reopen()`（重建线程），`onAttachedToWindow` 里重开并复位状态标记。
7. **新状态机制与 MCP 新契约只锁源码字符串**：`Batch91Test` 补「不得用插件私有 Parcelable / 保存直接返回 Bundle」断言；
   `McpPluginTest` 补显式 JSON `null` 的用例。

### 测试

## 2026-12-30 · 批次 94：review 第 5 轮（9 条缺陷）

### 缺陷与修法
高：
1. **工具页 `onSaveInstanceState` / `onRestoreInstanceState` 未调 `super`，宿主保存状态即抛 `IllegalStateException`**
   （批次 93 引入）：框架在 `dispatchSaveInstanceState` 后检查 `PFLAG_SAVE_STATE_CALLED`，
   只有 `View.onSaveInstanceState()` 会置位；工具页在屏时按 Home / 切后台 / 锁屏 / 进程回收即崩。
   保存侧补 `super.onSaveInstanceState()`（丢弃返回值）；恢复侧补 `super.onRestoreInstanceState(null)`
   （不能传 `Bundle`，`View` 只接受 `AbsSavedState`）。
中：
2. **`onAttachedToWindow` 复位 `stateRestored` 导致带存档恢复必然重复求值**：复位挪到 `onDetachedFromWindow`，
   恢复标记由 `onRestoreInstanceState` 独占设置。
3. **内核卡死时控制台 `reset` 无法解除卡死却立即显示「已清空全部变量与历史」**：
   `clearAllAsync` 在 `kernelStuck` 时立刻回调失败（不再排队假装成功）；控制台 `reset` 改为等回调再给结论；
   `STUCK_MESSAGE` 改为「它返回后会自动恢复，期间无法求值或重置」。
4. **控制台 `del <变量>` 丢弃 `Result`，失败也报「已删除」，且 `GiacCore.clearVariable` 失败时
   会话定义表残留（之后被导出并在下次启动回灌）**：回调按 `result.ok` 分支；`forgetDef` 移入 `finally`。
低：
5. **`CoalescingTaskRunner.reopen()` 与 `close()` 可竞态出两个 worker**：`reopen` 改为先 `interrupt` + `join`
   等旧线程真正退出（期间保持 `closed=true`），再重建。
6. **`TexParser` 在大运算符或 `\left` 出现在 `{…}` 组内时误抛异常，整条公式退回纯文本**：
   新增 `currentStop` / `leftDepth`，`parseBigOp` / `parseLeft` 的 body 沿用外层分组结束符。
7. **debug 包版本号带 `-debug` 后缀，检查更新会对同号 release 永远报「发现新版本」**：
   `UpdateCore.parseVersion` 忽略 `-debug` 构建后缀。
8. **`SymjaEvalPool.resetKernelEvaluator()` 非 worker 分支是无超时 `.get()`**：补超时并按需标记卡死。
9. **`Batch91Test` 用源码子串断言锁定了 #1 的错误写法**：补 `super.onSaveInstanceState()` /
   `super.onRestoreInstanceState(null)` 断言。

### 测试
- `Batch91Test` 补 super 调用断言。

## 2026-12-30 · 批次 95：review 第 6 轮（维护者自查，2 条缺陷）

> 本轮按维护者要求**不派子代理**，由主会话自行阅读代码、自行找缺陷、自行修复。
> 重点复核批次 94 自身改动 + 前五轮始终未覆盖的区域（`parity/` 小文件、`MathLayout` 命中测试、
> `SolutionRules`、`McpServerRuntime` 启停、危险模式扫描）。批次 94 未发现回归。

### 缺陷与修法
中：
1. **`PluginManager.loadEnabledPlugins` 全量重载不推进加载代号**（`PluginManager`）：批次 91 给
   `install` / `setEnabled` 的锁外加载加了代号失效，但全量重载这条路径没有推进代号——在途的单插件加载
   会在重载清空注册表之后 apply，覆盖新状态并重复调用插件 `onCreate`（旧 host 实例泄漏）。
   修法：重载清空注册表前先对所有已安装插件 `invalidateLoadLocked`。
低：
2. **`SymjaMode.isApproximableResultText` 把科学计数法的指数段当成标识符**（`SymjaMode`）：
   `1e5` 抽出 `"e5"` 不在白名单 → 判为不可近似，而 `1.5e-10` 抽出 `"e"` 在白名单 → 可近似，
   同一类结果两种结论（开「近似」时 `1e5` 拿不到近似值）。修法：提取标识符前先抹掉指数段，
   并确认 `2x` 这类自由变量仍被拒绝。

### 测试
- 新增 `Batch95Test`（2 条：全量重载推进代号的源码契约 + `SymjaMode` 科学计数法的行为级断言）。

## 2026-12-30 · 批次 96：第 4–6 轮修复发版（v2.1.1）

### 版本
- `native/version.properties` → `versionName=2.1.1` / `buildNumber=43`（versionCode **2043**）。
- 插件：`math-tools` 1.1.4 → **1.1.5**、`mcp-server` 1.0.1 → **1.0.2**（`eink-theme` 1.0.0 无改动）。
- 同步：manifest / `build.gradle.kts` / `SERVER_VERSION` / native-ci 产物路径 / 两个插件发布工作流默认 tag /
  宿主与插件单测断言 / androidTest 资产名 / `PLUGIN-API.md` / `native/README`。

### 发版前 CI
- Native CI run **52668090541**（`e11831f` @ main）全绿：app 单测 **tests=498 failures=0**、
  插件单测 **plugin_tests=48 failures=0**、release APK **8,688,166 字节**、
  badging versionCode **2043** / versionName **2.1.1**、签名 `signer_sha256=50fb4b76…a64c55` match=true。

### Release
- 正式版 run **52668783410**（tag `v2.1.1` @ `e11831f`）success：
  https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.1.1
  （draft=false，**prerelease=false**，占 Latest）；资产 `app-arm64-v8a-release.apk` **8,688,166 字节**，
  sha256 `d80e2165f4fd30e288b071e42760b6d770030731e1b30364197da6b817f49f40`。
- 插件 run **52669590695**（tag `plugin-math-tools-v1.1.5`）success：
  https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-math-tools-v1.1.5 ，
  资产 `math-tools-1.1.5.zip` **137,242 字节**，sha256 `ddde2ef36a56af65a7144540b783dab135fb63e486ceaac8bee941226d49ddf5`。
- 插件 run **52670066756**（tag `plugin-mcp-server-v1.0.2`）success：
  https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-mcp-server-v1.0.2 ，
  资产 `mcp-server-1.0.2.zip` **42,004 字节**，sha256 `ec0297690ad7ad96d0d3e85ac0f39468ed83cdd38c70669fd9b878735afe8cdb`。
- main 的 `plugins/index.json` 已由两个 workflow 更新（`35f1f1b` / `362ba36`）：
  math-tools 1.1.5（137,242）、mcp-server 1.0.2（42,004）、eink-theme 1.0.0（2,153）。

### 本轮三轮 review 汇总
- 第 4 轮（批次 93）7 条：1 高 / 3 中 / 3 低。
- 第 5 轮（批次 94）9 条：1 高 / 3 中 / 5 低。
- 第 6 轮（批次 95，维护者自查，不派子代理）2 条：1 中 / 1 低。
- 合计 **18 条**，全部已修并通过 CI。


## 2026-12-31 · 批次 99：新增 `fdroid` flavor（F-Droid 版）

### 背景
F-Droid 的 Inclusion Policy 明确软件「不应下载额外的可执行二进制文件（例如非自由插件、自动更新等）」。
本 app 的插件是下载后交给 `InMemoryDexClassLoader` 执行的 dex，另有内置「检查更新」引导下载 APK——
两者都会卡住官方仓库审查。

### 构建
- `native/app/build.gradle.kts`：`flavorDimensions += "distribution"`，两个 flavor
  `full`（现有行为）与 `fdroid`，各带 `buildConfigField("boolean", "FDROID", …)`。
- 变体名因此变化：`:app:testFullDebugUnitTest` / `:app:assembleFullDebug` / `:app:assembleFullRelease` /
  `:app:connectedFullDebugAndroidTest`；产物与 R8 mapping 路径变为 `outputs/apk/full/…`、
  `outputs/mapping/full/release/mapping.txt`。两个工作流已同步。

### fdroid 版关掉什么
- **插件**：`PluginManager.pluginsEnabled` 守卫——`listInstalled()` 返回空；`install` /
  `installFromStream` / `installFromUrl` 抛 `PluginInstallException`；`setEnabled` / `uninstall` 返回 false；
  `loadEnabledPlugins` / `ensureLoaded` / `ensureLoadedBlocking` 不加载。**连本地导入也不提供**
  （本地导入同样是在执行非 F-Droid 构建的代码）。
- **官方插件库**：插件管理页不建导入入口与官方库区块，也不拉索引。
- **自更新**：设置页不建「检查更新」；`UpdateClient.fetchReleases()` 兜底直接抛 `IOException`。
- **启动**：不起插件加载线程；已注册工具页显示「F-Droid 版不含插件功能」。

### 测试
- `src/testFdroid/java/…/FdroidFlavorTest.kt`（**只在 fdroid 变体运行**）：行为级断言
  三条安装路径都被拒、注册表为空、更新检查不联网。
- `src/test/java/…/Batch99Test.kt`（两个变体都跑）：flavor 声明与各处守卫的源码契约。
- 6 个依赖插件安装的共享用例（`PluginSystemTest` 3 个、`Batch77PluginTest` 2 个、`Batch97Test` 1 个）
  在 fdroid 变体下 `assumeFalse` 跳过。
- CI 新增 `:app:testFdroidDebugUnitTest` / `:app:assembleFdroidDebug` / `:app:assembleFdroidRelease`，
  保证 fdroid 版真的能构建、守卫真的生效。

### 遗留
- 尚未提交 F-Droid（还差 `fdroiddata` 的 metadata YAML，以及把 Giac 交叉编译翻译成 `srclibs` + `build` 步骤）。
- `native/` 下仍没有 Gradle wrapper，提交前建议补一个并固定版本。
- 第 4/5 轮的「待确认」项里，框架行为类结论（View 状态保存、Spinner 恢复回调时序）依据 AOSP 规则静态推导，
  建议在有设备环境用「不保留活动」实测一次。

## 2026-12-31 · 批次 97：插件管理页「导入本地 zip」（SAF 最小权限）

### 需求
插件管理页原先只能从官方插件库（索引 URL）安装，没有导入本地包的入口。

### 实现
- `PluginInstaller.copyStreamTo(input, dest, maxBytes)`：限长流拷贝，超限或失败时删除半成品。
- `PluginManager.installFromStream(input)`：临时包写进插件目录（`.import-*`，扫描会跳过），安装结束即删；
  包体合法性仍由 `PluginInstaller.install` 统一校验（zip 结构 / `manifest.json` / `classes.dex` / 路径穿越）。
- `PluginManagerActivity`：已安装插件区块下新增「选择文件…」入口。

### 最小权限
- 走 SAF 的 `ActivityResultContracts.OpenDocument`（`ACTION_OPEN_DOCUMENT`），由**系统文件选择器**选文件；
  App 只拿到「被选中的那一个 URI」的**只读、一次性**授权。
- **不申请** `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE` /
  `READ_MEDIA_*`（清单未新增任何权限），也**不调用** `takePersistableUriPermission`（不需要持久化）。
- MIME 过滤不是权限边界：不少文件提供方把 `.zip` 报成 `application/octet-stream` 甚至不报，
  所以选择器不过滤；真正的边界是「单个 URI 只读授权」+ 安装时对包体的校验。
- 导入前弹来源确认：本地包没有索引提供的 sha256，会跳过整包校验，提示第三方插件与宿主同权限。

### 测试
- 新增 `Batch97Test`（5 条）：限长拷贝与超限清理、流式安装与临时包清理、非插件包被拒、
  源码契约（OpenDocument / registerForActivityResult / 只读 openInputStream / 无持久化授权 / 无存储权限）、
  清单不含任何存储权限。

### 遗留
- （已过期，批次 98 已发版）本功能当时尚未发版；批次 98 升版本号后发布为 **v2.1.2**。

## 2026-12-31 · 批次 98：本地 zip 导入发版（v2.1.2）

### 版本
- `native/version.properties` → `versionName=2.1.2` / `buildNumber=44`（versionCode **2044**）。
- 插件模块自 `math-tools 1.1.5` / `mcp-server 1.0.2` 发布后**零改动**（`git diff e11831f..HEAD -- native/plugin-*` 为空），
  因此本次只发 app，**未重发插件**，索引保持不变。

### 发版前 CI
- Native CI run **52875892570**（`ee91f45` @ main）全绿：app 单测 **tests=502 failures=0**、
  插件单测 **plugin_tests=48 failures=0**、badging versionCode **2044** / versionName **2.1.2**、
  签名 `signer_sha256=50fb4b76…a64c55` match=true。

### Release
- 正式版 run **52876636725**（tag `v2.1.2` @ `ee91f45`）success：
  https://github.com/nonvioce/Someone-s-calculator/releases/tag/v2.1.2
  （draft=false，**prerelease=false**，占 Latest）；资产 `app-arm64-v8a-release.apk` **8,689,770 字节**，
  sha256 `396b6ba27efb0ee490857f93c5d2cf629b92021df55c95d4cede270c29f61d57`。

## 2027-01-02 · 批次 101：新插件「复变函数」（复积分 / 留数 / 围道与奇点图）

### 需求
扩展复变函数能力，对标 Mathematica 的 `Integrate` 做复积分、`Residue` 求留数，并绘制围道与奇点分布图。

### 实现
- 新模块 `native/plugin-complex-analysis/`：`manifest.json`（id=`complex-analysis`、version=1.0.0、apiVersion=3、
  minAppVersion=2.1.2、entry=`com.nonvioce.cal.complexplugin.ComplexAnalysisPlugin`）、
  Gradle 模块与 `packagePluginZip`（d8 → classes.dex + manifest.json → `build/dist/complex-analysis-1.0.0.zip`）。
- 入口注册 3 个工具页：`complex-integral`（复积分）、`complex-residue`（留数）、`complex-plane`（围道与奇点分布图）。
- 计算全部走宿主 `PluginHost.evaluate`（Giac）：`residue` / `limit` / `denom` / `numer` / `solve` /
  `integrate` / `subst` / `sum` + `evalf`；Kotlin 只做输入解析、表达式拼接、排版与坐标换算。
- 复积分：圆围道优先留数定理 `2πi·ΣRes`，否则参数化积分（精确）与 64 段 Simpson 数值兜底；
  支持圆形/线段/矩形/自定义参数化围道与常见例子预设。
- 留数：精确 + evalf 近似 + 奇点类型（可去/1..4 阶极点/本性），可选圆围道校核。
- 绘图：插件自绘 `ComplexPlaneView`（Canvas，不依赖宿主绘图类，不引用 math-tools），
  画 Re/Im 轴、网格刻度、围道、极点/零点/可去/本性标记与图例；配色兼容 E-Ink 与宿主主题。
- 单测：插件模块 `ComplexAnalysisPluginTest` + 宿主 `Batch101ComplexPluginTest`（真实 host Giac 真值）+ `ComplexAnalysisProbeTest`。
- CI：`native-ci.yml` 接入插件单测/打包/上传 artifact/androidTest 资产/报告。

### 文档
- 新增 `native/docs/PLUGIN-COMPLEX-ANALYSIS.md`。

### 验证记录（截至本批收口）
- CI run **53236560638**（`212e8bb`）：插件单测 **plugin_tests=63 failures=0 errors=0 skipped=0**，
  插件 zip 产出 `native/plugin-complex-analysis/build/dist/complex-analysis-1.0.0.zip` **42,599 字节**；
  app 单测编译曾报 `Batch101ComplexPluginTest` 跨模块 smart cast 错误，已随 `03e44b8` 修复。
- Giac 探针：符号 `integrate` 在复值参数被积函数上长时间不返回（旧探针在 CI step 内挂住），
  因此实现不使用符号 `integrate`，参数化围道统一用 Giac 内 Simpson 数值求和；圆围道精确结果走留数定理。
- 因多个旧探针 CI run 占住 runner 且 GitHub API 限流，修复后的完整 app 单测/probe 最终 CI run 在本批 55 分钟窗口内未跑完；
  代码已推送 main，后续批 102 发版前需确认 native CI 全绿并回填最终 run 号。

### 遗留
- 本批不发插件 Release / tag / index，计划批次 102 发布。
- 需在批次 102 前补跑完整 CI（确认 app 单测 + 探针输出）并回填最终证据。

## 2027-01-02 · 批次 102：复变插件收口（真 Giac 探针 + CI 全绿 + Release 1.0.0）

### 真 Giac 探针实测（host linux-x86_64，run 53242796622）
- `residue(1/(z^2+1), z, i)` → `1/(2*i)`（`evalf` → `-0.5*i`）；`residue(exp(z)/z^5, z, 0)` → `1/24`；
  `residue(1/(z-1)^2, z, 1)` → `0`；`residue(sin(z)/z, z, 0)` → `0`（0 点解析，`limit` = 1）。
  其余：`residue(1/(z^2+1), z, -i)` → `1/(-2*i)`；`residue(exp(z)/(z-1), z, 1)` → `exp(1)`。
- **`solve(z^2+1=0, z)` → `[]`（host 默认 `solve` 只给实根）**；`cSolve(z^2+1=0, z)` → `list[i,-i]`、
  `cSolve(z^2+2*z+5=0, z)` → `list[-1+2*i,-1-2*i]`、`cZeros(z^2+1, z)` → `[-i,i]`；`proots([1,0,1])` 未求值。
- `denom(1/(z^2+1))` → `z^2+1`；`denom(exp(z)/z^5)` → `z^5`；`denom(tan(z))` → `1`、`numer(tan(z))` → `tan(z)`
  （超越函数检测不出，留数定理路径回退数值 Simpson）。
- `limit((z-i)/(z^2+1), z, i)` → `1/(2*i)`；`limit((1/(z^2+1)), z, i)` → `infinity`；`limit(exp(z)/z^5, z, 0)` → `infinity`；
  `limit((z-0)^5*(exp(z)/z^5), z, 0)` → `1`。
- 留数定理：`2*pi*i*(residue(1/(z^2+1),z,i)+residue(...,-i))` → `0`（|z|=2，两极点留数抵消）；
  `evalf(2*pi*i*sum(residue(1/(z^2+1), z, k*i), k=1..1), 12)` → `3.14159265359`（|z-i|=1 → π）。
- Simpson 展开式 n=16：|z|=2 → `-0.104636054940259e-14+0.697573699601726e-15*i`（≈0）；
  |z-i|=1 → `3.13754991336773`（n=64 更接近 π）。

### 修复
- `solveComplexRoots` 改走 `cSolve`（`cZeros` → `solve` 回退）并去重；`sin(z)/z @ 0` 真值断言改为留数 0；
  奇点阶数检测扩到 8 阶（`exp(z)/z^5` → 5 阶极点）。
- `numericIntegral` 的 Simpson 由带符号 `k` 的 `sum(subst(...))` 改为逐节点 `evalf(subst(...))` 展开加权求和。
- 探针 `ComplexAnalysisProbeTest` 改为每表达式独立子 JVM + 6s 超时（`ComplexProbeChild`）；
  native/release CI 的 Gradle 步骤加 shell 超时，卡死也能让 `if: always()` 回传日志。
- 新增 `.github/workflows/complex-analysis-release.yml`；README / PLUGIN-API / PLUGIN-COMPLEX-ANALYSIS 补条目与实测记录。

### CI 与发布
- Native CI run **53242796622**（`9f877c6`）**全绿**：native success、release success、android-instrumented success、
  plugin_tests=63 failures=0、app 单测 516 条全过（Batch101ComplexPluginTest 7 条 + ComplexAnalysisProbeTest 4 条）；
  调试日志分支 `native-debug-53242796622`，成功报告分支 `native-success-53242796622`。
- Release workflow run **53243410227** success（tag `plugin-complex-analysis-v1.0.0`）：
  Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-complex-analysis-v1.0.0 ，
  资产 `complex-analysis-1.0.0.zip` **42,712 字节**，sha256 `02c2118969fa1e2b8c2cacdfb57ee36457b8782f82e0e64f9db462a8e9ae456d`；
  主分支 `plugins/index.json` 已加 `complex-analysis` 条目（commit `e537c80`，sha256/字节与资产一致）。

### 遗留
- `denom`/`numer` 对超越函数（`tan` 等）不可靠，极点/零点图会漏检；数值积分固定 64 段 Simpson 精度有限。
- 绘图交互（缩放/平移/点击）暂未实现；`proots` 在 host Giac 不可用。

## 2027-01-02 · 批次 103：复变插件 1.1.0 —— 深度 review + 补短板

### Review 发现（编号 + 严重度 + 修法）
- **F1（中）绘图输入校验缺失**：`contourGeometry` 对圆半径/矩形宽高/参数区间只取 `coordinatesOf(...).first`，
  复数（如 `1+i`）被当成实部、负半径翻转方向、计算积分路径根本不校验围道。
  修：新增 `validateContour`/`realValue`，要求半径/宽高为正实数、端点/区间为实数且非退化、坐标有限且不溢出；
  `computeIntegral`/`computePlot`/`contourGeometry` 统一调用。
- **F2（高）圆围道边界极点被静默丢弃**：`isInsideCircle` 仅在 `v<0` 判内部，极点落在 `|z-z0|=R`
  上时既不算内部也不报错，留数定理返回 `0` 等伪精确值（如 `1/(z-1)` 沿 `|z|=1`）。
  修：`circleRelation` 用比值与容差判边界并抛 `ComplexInputException`；线段/矩形新增路径经过已知极点检查。
- **F3（中）超越函数奇点被当成"无极点"**：`denom(tan(z))=1`、`exp(1/z)` 的 `denom=1`，原 `findPoles`
  把 denom 失败/无 z 都返回空列表，留数定理静默跳过、图上表现为无奇点。
  修：新增 `scanPoles`/`scanZeros` 返回 `complete/note`；`tan/cot/sec/csc` 改写为 sin/cos（回退 `tan2sincos`），
  对 `cos(z)/sin(z)` 分母用实测可用的 `cSolve(cos(z)=0,z)`（`list[-1/2*pi,1/2*pi]`）列出主值候选，
  但标记不完整；`exp(1/z)`/`sin(1/z)` 等复合超越项同样标记不完整，页面明确提示「可能漏检」并保留数值回退。
- **F4（高）Android 后台任务生命周期**：`host.evaluate` 在 Thread 中阻塞调用后直接 `View.post`，
  旋转/页面销毁时无取消/代际保护，可能回调已 detach 的 View、残留 busy/泄漏；忙碌期预设仍改输入框。
  修：`ComplexPageScaffold.startTask` 统一主线程 Handler + generation token + `onDetachedFromWindow` 丢弃结果；
  忙碌期禁用主按钮并忽略预设重入。
- **F5（中）输入健壮性**：`cleanComplexExpr` 只拦换行/分号/`:=`，`f(z)` 可出现 `a/z`、`x^2+1` 等自由变量，
  点/围道可含 `z`，参数曲线可不含 `t` 或含 `z`；宿主超时/中文错误文本未全部归入失败。
  修：按字段实现 `cleanFunctionExpr`/`cleanComplexNumberExpr`/`cleanParamExpr` 标识符白名单（z/t/i/pi+白名单函数），
  拒绝赋值/比较/冒号等字符与超长输入；`ComplexEval.failed` 补 timeout/超时/内核忙/stuck/异常；
  `approxText`/留数/根列表拒绝未求值 `integrate/subst/sum/limit/solve/rootof` 及含自由变量的根。
- **F6（中）数值积分固定 64 段无误差控制**：改为 `adaptiveNumericIntegral` 64→128→256 段，
  用 Giac `evalf(abs(S2-S1))` 作误差估计，收敛即停；到上限标记未收敛，页面显示估计误差/提示。
- **F7（中）自定义参数曲线闭合判定错误**：原 `ContourGeometry(pts, true)` 把 `exp(i*t), t∈[0,π]` 半圆补成闭合弦。
  修：按首尾距离相对尺度判断 closed；新增开放/闭合回归测试。
- **F8（中）自适应视窗与极端坐标**：`fitBounds` 总是纳入原点和所有奇点，极远极点把围道压成不可见小点；
  `ComplexPlaneView` 刻度循环 `Double.toInt()` 在极远坐标会饱和越界；大/小刻度标签重叠。
  修：仅纳入与围道尺度相近的原点/奇点，far 奇点不参与 bounds 但页面提示可拖拽/缩放查看；
  用 Double 步进 + 上限保护、极大/极小刻度改科学计数法，补有限性/溢出检查。
- **F9（中）深色主题标记对比度**：极点红 `#C62828` / 零点蓝 `#1565C0` 在深色背景下对比度不足。
  修：按背景亮度自动切亮色（`#FF8A80` / `#82B1FF`），E-Ink 仍白底黑线。
- **F10（中）`2πi` 归一化错误**：先替换 π→pi 后 `2πi` 成 `2pii`，原数字/pi 与数字/i 规则均不匹配。
  修：先处理 `pi*i` 再处理数字*pi/数字*i，补单测。
- **F11（低）`parseNumberList` 对 `list[...]` 只剥前缀未剥尾括号**（坐标输出为 `[...]` 未触发；
  `parseComplexRootList` 原实现已正确剥两端）；统一 `stripListWrapper` 避免两套解析分叉。
- **F12（低）代码卫生**：删除未调用的 `exactParametricIntegral`、`ContourEditor.root` 与未使用 UI helper；
  合并三页重复的 Thread/post 代码为 `startTask`；统一 `list[...]`/错误文本/根合法性校验。
- **F13（低）版本/CI 契约**：`manifest.json`、`build.gradle.kts`、`native-ci.yml` 内硬编码 `1.0.0` zip 名统一升到 `1.1.0`；
  补 review 回归测试（根格式、边界极点、自由变量、开放曲线、超越提示、自适应误差、远极点 fitBounds）
  与 host 真 Giac 回归（边界极点拒绝、tan 极点不完整提示+主值候选）。

### 改进项
- 奇点检测：超越函数不静默；tan/cot 改写 + `cSolve(cos(z)=0,z)` 主值候选（不完整标记）；页面提示漏检。
- 数值积分：自适应 Simpson 64→256 + 误差估计 + 未收敛提示；圆围道极点在边界明确报错。
- 绘图：放大/缩小/复位按钮、双指缩放、单指拖动、点击标记选中显示信息；等比例视窗；远奇点提示；
  深色/E-Ink 高对比；开放曲线不误闭合。
- UI/输入：分字段校验与清晰中文错误；结果可选中多行排版；估计误差/提示分开展示。
- 生命周期：后台任务代际/丢弃，防旋转/销毁回调和快速重入。

### 测试
- 插件单测新增 8 条 review 回归；宿主 `Batch101ComplexPluginTest` 新增 2 条真 Giac 回归；
  探针新增 `cSolve(cos(z)=0,z)` / `tan2sincos` / `exp(1/z)` / `sin(1/z)` 实测输出。

### 已核对未发现缺陷项
- 极点/留数：`exp(z)/z^5` 5 阶极点/留数 1/24、`1/(z-1)^2` 2 阶留数 0、`sin(z)/z` 可去/留数 0、`tan(z)` 提示不完整并给主值候选；圆围道多极点求和与 `2*pi*i` 系数正确；非圆围道不使用留数定理（线段/矩形预检边界极点，自定义曲线仅数值）。
- Simpson：端点权重 1/1、奇数内点 4、偶数内点 2、复值逐节点 evalf 正确；精确值走 Giac 精确表达式，近似位数取宿主 `approxDigits()`。
- 解析/性能/集成：`list[...]` 与 `[...]` 根列表已补测锁定；自定义曲线采样合并单次批量 evalf；超越分母不盲目 cSolve 防超时；输入长度上限 600；`createFormulaView`/`isEInk`/`approxDigits` 用法与宿主类 keep（R8 + `check_plugin_runtime.py`）通过。

### 验证记录
- 中间提交 `1ca6762` Native CI run **53246138936** 全绿：native/release/android-instrumented/report 全 success，
  app 单测 518 通过、plugin_tests=71 failures=0、`complex-analysis-1.1.0.zip` 57379 字节；
  Giac 复测：`cSolve(cos(z)=0,z) => list[-1/2*pi,1/2*pi]`、`denom(tan2sincos(tan(z))) => cos(z)`、
  `denom(exp(1/z)) => 1`、`numer(exp(1/z)) => exp(1/z)`、`denom(sin(1/z)) => 1`。
- 最终提交 `bb4f880` Native CI run **53247142366** 全绿：native/release/android-instrumented/report 全 success；app 单测 518 通过、plugin_tests=71 failures=0、`complex-analysis-1.1.0.zip` 57830 字节；release job 的 `check_plugin_runtime.py` 通过。
- Release workflow run **53247785831** success（tag `plugin-complex-analysis-v1.1.0`）：Release https://github.com/nonvioce/Someone-s-calculator/releases/tag/plugin-complex-analysis-v1.1.0 ，资产 `complex-analysis-1.1.0.zip` **57,830 字节**，sha256 `688d2092d587c532d6d8ded638f38ca24f46bdcd0d4a7ae2b1a79ba40e9956f1`（下载复核 entries=classes.dex/manifest.json，manifest version=1.1.0）；主分支 `plugins/index.json` 由 commit `6255e89` 更新到 1.1.0，sha256/字节/url 与 Release 资产一致。

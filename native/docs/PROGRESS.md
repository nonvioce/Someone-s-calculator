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

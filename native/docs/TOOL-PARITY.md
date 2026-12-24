# 工具 Parity 矩阵（17 项，对 Flutter `lib/plugins.dart` 的 `kTools`）

> 口径：逐条从 Dart 源码核出（`lib/tools/*.dart` + `lib/tools/tool_kit.dart` + 各 `*_core.dart`），
> 不凭印象、不写「应该一样」。基准提交：`4a41b56`（批次 9c 收尾）。
>
> 列含义
> - **输入**：字段数 / 标签原文 / 控件类型 / hint / 显式校验文案 / 默认值与 autoRun
> - **输出行**：`ToolText` 的 label 及出现顺序；`ToolChart` 的 label
> - **精确+近似**：`exactAndApprox`（两行，相等只留一行）/ `withApprox`（一行内 `精确 ≈ 近似`）/ `numeric`（只近似）/ 无
> - **TeX**：`ToolText.tex` 是否非空（Flutter 用 `math_layout` 渲染；原生接 `ui/TexView.kt`）
> - **原生现状**：批次 9d 之后 `native/.../ToolsActivity.kt` 的实际行为
>
> 缺口计数：本矩阵共 **73 项缺口**，批次 9d 补掉 **30 项**（统计 7 工具），批次 9e 补掉 **43 项**
> （剩余 10 工具 + 统计图表雷达提示），**剩余 0 项**。
> 统计 7 工具：`histogram` / `regression` / `chi_square` / `mixed_variance` / `statistical_charts` /
> `binomial_distribution` / `hypergeometric_distribution`。

## 汇总表

| # | 工具（Dart 类） | 输入项 | 输出行 | 精确+近似 | Dart TeX | 图表 | 9e 后原生 | 剩余缺口 | 精确值来源/实际输出样例 | 精确值是否来自 Symja（表达式是什么） |
|---|----------------|--------|--------|-----------|----------|------|-----------|----------|------|
| 1 | 错位相减法 `cuo_wei_xiang_jian` | 4 文本 | 5 行（Sₙ/A/A 近似/B/B 近似） | 手工近似行 | 3 行 | 无 | ✅ 对齐（`ToolPageLogic.computeCuoWeiRows`） | 0 | `a=1,b=0,q=3,m=0` → 精确 A=`3/2` → 近似 A=`1.5` → TeX✓（结果/A/B）；近似行无 TeX 同 Dart | 是 — `With[{va,vb,vq,vm}, va*vq^(vm+1)/(vq-1)]`；B 同式（代入 A 定义）；近似 `N[Round[Rationalize[expr], 1/10^d]]` |
| 2 | 二项分布 `binomial_distribution` | 2 文本 | EX、DX、P(X=i)×n、概率明细 | `exactAndApprox` + `withApprox` | EX/DX | 概率分布柱图 | ✅ 对齐 | 0 | `n=4,p=1/3` → EX=`4/3` → `1.3333333333`；DX=`8/9` → `0.8888888889`；P(X=0..4)=`16/81, 32/81, 8/27, 8/81, 1/81`（各带近似）→ TeX✓（EX/DX） | 是 — EX/DX `Rationalize[With[{n,p}, n*p] / n*p*(1-p)]`；逐项 `Rationalize[With[{n,p}, Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,shown-1}]]]`（Dart 原文；p 原样不转 double） |
| 3 | 超几何分布 `hypergeometric_distribution` | 3 文本 | EX、DX、P(X=k)×项、概率明细 | `exactAndApprox` + `withApprox` | EX/DX | 概率分布柱图 | ✅ 对齐 | 0 | `N=10,M=4,n=3` → EX=`6/5` → `1.2`；DX=`14/25` → `0.56`；P(X=0..3)=`1/6, 1/2, 3/10, 1/30`（各带近似）→ TeX✓（EX/DX） | 是 — EX/DX `With[{nn,mm,kk}, kk*mm/nn]` 等；逐项 `With[{nn,mm,kk}, Rationalize[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], {j,start,start+shown-1}]]]` |
| 4 | 卷积分布列 `convolution_calculator` | X/Y 逐行（取值+概率，可增删） | X+Y=k 各行、概率总和 | `withApprox` | 无 | 无 | ✅ 对齐（逐行增删/编号/无柱图） | 0 | `X:0,1/2;1,1/2 Y:0,1/3;1,1/3;2,1/3` → X+Y=0..3=`1/6, 1/3, 1/3, 1/6` → 近似 `0.166667/0.333333/…` → 无 TeX（Dart 无） | 是 — `With[{x,y}, Flatten[Table[{x[[i,1]]+y[[j,1]], x[[i,2]]*y[[j,2]]}, {i,1,Length[x]}, {j,1,Length[y]}], 1]]`；每行 `Total[...]` 精确、`approxExpr` 近似 |
| 5 | 卡方检验 `chi_square` | a/b/c/d（两两并排） | K²（+近似） | `exactAndApprox` | K² | 各组比例堆积条 | ✅ 对齐 | 0 | `a=10,b=20,c=30,d=40` → K²=`50/63` → `0.7936507937` → TeX✓ | 是 — `With[{a,b,c,d}, Module[{nn=a+b+c+d}, nn*(a*d-b*c)^2/((a+b)*(c+d)*(a+c)*(b+d))]]` |
| 6 | 线性回归 `regression` | x值/y值 | 10 个统计量（固定顺序） | `N[...,10]` 数值 | 无 | 散点+回归直线 | ✅ 对齐 | 0 | `x=1 2 3,y=2 4 6` → Dart 仅 `N[Round[..]]`：x̄=`2` → 无精确行 → 无 TeX（Dart 无） | 是 — `N[Round[With[{x,y}, Module[{xb,yb,sxx,syy,sxy,b,aa,se2}, ... {xb,yb,sxx,syy,sxy,sxy/Sqrt[sxx*syy],b,aa,se2,1-se2/syy}]]], 1/10^d]`（Dart 本身就是 Symja 数值，无精确分数行） |
| 7 | 混合方差 `mixed_variance` | nᵢ/mᵢ/vᵢ | 总均值 μ、混合方差（各+近似） | `exactAndApprox` | 有 | 无 | ✅ 对齐 | 0 | `n=2 3,m=1/2 3/2,v=1 1` → μ=`11/10`，混合方差=`31/25` → `1.1`/`1.24` → TeX✓ | 是 — `Total[n*m]/Total[n]`；`Total[n*(v+(m-(Total[n*m]/Total[n]))^2)]/Total[n]` |
| 8 | 直方图统计 `histogram` | a/d/f/百分位数 | 均值、方差、中位数、{p} 百分位数 | `exactAndApprox` | 有 | 直方图 | ✅ 对齐 | 0 | `a=0,d=1,f=1/2 1/3 1/6` → 均值=`7/6` → `1.1666666667` → TeX✓ | 是 — `With[{a,d,f}, With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]` / `Total[(mid-Total[mid*f])^2*f]`；分位数 `With[{a,d,f,p}, Module[{cum=Accumulate[f],k}, k=First[FirstPosition[cum, q_ /; q>p]]; ...]]` |
| 9 | 统计图表 `statistical_charts` | 逐行标签/数值（可增删，5 行默认） | 无文字行，仅图表 | 无 | 无 | 柱/折/饼/雷达 | ✅ 对齐（雷达 <3 两行提示） | 0 | `A=0.5,B=2` → 仅 `ToolChart`，无文字行 → 无 → 无 TeX（Dart 无） | 否 — Dart 这一页不接 Symja（`double.tryParse` 仅给图表） |
| 10 | 分组分配 `group_allocation` | n/k | 方案数、斯特林数 | `exactAndApprox`（方案数） | 有 | 无 | ✅ 对齐（Symja 原文 + TeX） | 0 | `n=5,k=3` → 方案数=`150`（与近似同值只一行） → 无近似行 → TeX✓；S(5,3)=`25` | 是 — `Factorial[k]*StirlingS2[n,k]`；斯特林数 `StirlingS2[n,k]` |
| 11 | n 边形染色 `cycle_coloring` | n/k | 染色方案数（+近似） | `exactAndApprox` | 有 | 无 | ✅ 对齐（公式 + TeX） | 0 | `n=5,k=3` → 染色方案数=`30`（同值只一行） → 无近似行 → TeX✓ | 是 — `($k-1)^$n + ($k-1)*(-1)^$n` |
| 12 | 对称变换 `symmetry` | 3 模式 × 5/5/6 字段 | 模式0 对称点；模式1/2 对称直线方程（+近似） | 手工 `withApprox` / 精确+近似 | 模式1/2 | 无 | ✅ 对齐（`对称点` / `对称直线方程` + TeX） | 0 | 点(1,1)关于`2x+y=0` → `(-7/5, -1/5)` → `(-1.4, -0.2)` → 直线方程 TeX✓；点模式 withApprox 无 TeX 同 Dart | 是 — 模式 0/2 `With[{...}, Module[{...}, {...}]]`；模式 1 `With[{A,B,C,x,y}, {A,B,-2*A*x-2*B*y-C}]`；近似 `Rationalize[expr]` |
| 13 | 圆的方程 `circle_equation` | 6（两两并排） | 圆的一般方程、D/E/F、圆心、半径 | 手工 `withApprox` | 一般方程 | 无 | ✅ 对齐（含共线 `结果` 分支） | 0 | 三点(0,0)(2,0)(0,2) → D=-2,E=-2,F=0,圆心(1,1),半径=`Sqrt[2]` → `1.4142135624` → 一般方程 TeX✓ | 是 — `With[{x1..y3}, Module[{s}, s=Solve[{...},{dd,ee,ff}]; If[s==={}, "三点共线没有外接圆", {dd,ee,ff}/.First[s]]]]`；圆心/半径同式 |
| 14 | 三点法向量 `vector_normal` | 9（每点 3 并排） | 法向量 AB × AC、说明 | 无 | 法向量 | 无 | ✅ 对齐（Symja 原文 + TeX + 说明） | 0 | A(0,0,0),B(1,0,0),C(0,1,0) → 法向量=`{0,0,1}` → 无（Dart 精确串） → TeX✓ | 是 — `Cross[{...AB...}, {...AC...}]`（坐标按用户原文） |
| 15 | 二分法求根 `bisection_method` | 5（f(x)/a/b/tol/迭代） | 近似解、迭代次数、最终误差、迭代过程 | 无（`_fmt6`） | 无 | 无 | ✅ 对齐（任意表达式/autoRun/过程行） | 0 | `x^3-x-2,[1,2],tol=1e-4` → Dart 无精确值（`_fmt6`） → 近似解=`1.521380` → 无 TeX（Dart 无） | 否 — Dart 用 `_fmt6` 格式化；算法本身是一条 Symja `Module[{f,aa,bb,tol,...}, While[...]; {out,c,i,Abs[bb-aa]}]`，无分数精确行 |
| 16 | 函数图像绘制 `function_plotter` | 1–5 个函数 + 横/纵轴滑条 | 圆像（chart） | 无 | 无 | 多曲线 | ✅ 对齐（多函数增删/滑条/失败行/autoRun） | 0 | `x^2` → 仅函数图像图表 → 无精确/近似 → 无 TeX（Dart 无） | 否 — 只走 Symja 采样绘图（图表），无文字精确行 |
| 17 | 参数方程绘图 `parametric_plotter` | 5 固定 + 4 个预设 chip | 参数方程图像（chart）、方程 | 无 | 无 | 等比例折线 | ✅ 对齐（预设/方程行/chart label/autoRun） | 0 | `Cos[t],Sin[t],[0,6.3],0.1` → 仅方程文本+图表 → 无精确/近似 → 无 TeX（Dart 无） | 否 — 只走 Symja 采样绘图（图表）+ 方程文本，无文字精确行 |

## 逐工具细节

### 1. 错位相减法 `lib/tools/cuo_wei_xiang_jian.dart`
- 输入（4，无 autoRun）：`a (系数)` hint `输入分数如 1/2，或小数`；`b (常数)` 同 hint；`q (公比)` 同 hint；`m (指数偏移)` hint `整数，如 1`。每栏 `_need` → `请填写「$label」` / `「$label」只能填一个数`；额外 `「m (指数偏移)」必须是整数`；`q=1` → `公比 q 不能等于 1（公式要除以 q−1），现在是「$q」`。
- 输出：`结果 Sₙ = (A·n + B)·qⁿ − B`（`plain`，`tex` 手工拼）；`A`（Symja 原文 + `tex`）；条件 `A（近似）`（无 tex）；`B`（+`tex`）；条件 `B（近似）`（无 tex）。
- 原生缺口（5）：无 Sₙ 行、无两条近似行、无 TeX、q=1 文案无「现在是」、`m` 非法文案不同。
  - **9e**：已补 Sₙ 行（`sFormula` 同文案/TeX）、条件近似行、A/B/结果 TeX、`_need` 校验与 q=1/m 文案。

### 2. 二项分布 `lib/tools/binomial_distribution.dart`
- 输入（2）：`n (试验次数)` hint `整数，如 4`；`p (成功概率)` hint `分数或小数，如 1/3`。
- 校验：`试验次数 n 必须是非负整数，现在是「$raw」`；`试验次数 n 过大（上限 100000）`；`请填写成功概率 p`；`成功概率 p 必须在 0 到 1 之间，现在是「$p」`（Symja 判区间）。
- 输出：`期望 EX`、`方差 DX`（`exactAndApprox`，TeX）；`P(X = i)` 每项 `withApprox(exact, N)`（纯文本，无 TeX），展示 `min(n+1, 200)` 项；截断时 `概率明细` = `共 N 项，仅显示前 M 项（P(X = 0) … P(X = M-1)）`；仅未截断时 `概率分布` 柱图（峰值强调色）。
- 9d：原生已按同一 label 顺序、逐项 `精确 ≈ 近似`、截断文案与图表门槛实现；EX/DX 走 `richRowsFor` 带 TeX。

### 3. 超几何分布 `lib/tools/hypergeometric_distribution.dart`
- 输入（3）：`总数 N`、`满足条件数 M`、`抽取数 n`。
- 校验：`总数 N、满足条件数 M、抽取数 n 都必须是整数`；`总数 N 必须大于 1（方差公式要除以 N-1）`；`总数 N 过大（上限 100000）`；`M/n 必须在 0 到 N 之间`。
- 输出：`期望 EX`、`方差 DX`；`P(X = k)` 从 `max(0, n-(N-M))` 起，`withApprox`；截断 `概率明细`；未截断给 `概率分布` 柱图，x 轴从真实 k 起。
- 9d：已对齐（含 `start` 偏移、截断、图表门槛）。

### 4. 卷积分布列 `lib/tools/convolution_calculator.dart`
- 输入：X 行 `X 取值 $index` hint `如 0` / `X 概率 $index` hint `如 1/2`（并排）；Y 行同理；按钮 `添加一行` / `删除一行`；默认 X=(0,1/2),(1,1/2)，Y=(0,1/3),(1,1/3),(2,1/3)。
- 校验：`$name 的第 ${i+1} 行还有空栏，请把取值和概率都填上`；`$name 的概率之和必须为 1，当前为 $sum`。
- 输出：合并后每个取值 `X + Y = $key`（`withApprox`），`概率总和`（`withApprox`）；无图表，无条数上限。
- 原生缺口（6）：空格分隔四栏（非逐行增删）、无编号 label、无精确/近似、无 `概率总和` 精确化、错误文案不同、多画了柱图。
  - **9e**：已改为 X/Y 逐行「取值/概率」+ 每组 `删除一行`/`添加一行`，编号 label、空栏/概率和文案、
    `withApprox` 逐项与 `概率总和`，并去掉图表。

### 5. 卡方检验 `lib/tools/chi_square.dart`
- 输入（4，两两并排）：`a`/`b`/`c`/`d`，hint `第一行左`…；`_need` 文案。
- 输出：`K²`（`exactAndApprox`，TeX）；`各组比例` 堆积条（组1/组2，类别A/B）。
- 9d：`_need` 文案（空栏/多值）、K² 的 TeX、图表标题已补；输入仍是竖排（控件类型一致，仅并排视觉差异）。

### 6. 线性回归 `lib/tools/regression.dart`
- 输入（2）：`x值`、`y值`，hint `用空格分隔多个值`。
- 校验：`请输入 x 和 y 的数据`；`x 和 y 的个数必须一致（现在是 a 和 b）`；`x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）`。
- 输出（固定 10 行）：`x 均值 x̄`、`y 均值 ȳ`、`Σ(x−x̄)²`、`Σ(y−ȳ)²`、`Σ(x−x̄)(y−ȳ)`、`相关系数 r`、`斜率 b`、`截距 a`、`残差平方和`、`决定系数 R²`，全部 `N[..., digits]` 数值（无 TeX）；`散点与回归直线` 图。
- 9d：数值改为按 `AppSettings.approxDigits` 截位，图表标题补上。

### 7. 混合方差 `lib/tools/mixed_variance.dart`
- 输入（3）：`各层样本量 nᵢ`、`各层均值 mᵢ`、`各层方差 vᵢ`。
- 校验：`请至少填写一组数据（各层样本量、均值、方差都要填）`；`三组数据的个数必须一致（现在是 a、b、c）`。
- 输出：`总均值 μ`、`混合方差`（`exactAndApprox`，TeX）。
- 9d：已对齐（含 TeX）。

### 8. 直方图统计 `lib/tools/histogram.dart`
- 输入（4）：`左端点 a` hint `如 0`；`组距 d` hint `如 1`；`各组频率（用空格分隔）` hint `用空格分隔多个值，和为 1`；`百分位数（可选）` hint `留空则不算，如 3/4 或 0.75`。
- 校验：`请填写左端点 a 和组距 d`；`请至少填一个频率`；`百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$p」`；`各组频率之和必须为 1，当前为 $sum`。
- 输出：`均值`、`方差`、`中位数`、`{p} 百分位数`（各 `exactAndApprox`，TeX）；`直方图`（边界标签用 Symja 原文如 `1/2`，柱高 f/d）。
- 9d：已对齐（含边界标签精确原文、误差文案带当前值）。

### 9. 统计图表 `lib/tools/statistical_charts.dart`
- 输入：逐行 `第 n 项标签` hint `数据名` / `第 n 项数值` hint `例如 10`；默认 5 行 `数据1..5` = 10..50；按钮 `添加数据` / `删除数据`；类型 chip `条形图/折线图/饼图/雷达图`；折线时 `曲线类型：直线/光滑曲线`。autoRun。
- 校验：`第 n 行的数值不能为空`；`第 n 行的「$raw」不是有效数字`；`请至少填写一行有效数据`。
- 输出：仅一条 `ToolChart(<类型名>, ...)`；雷达图数据 <3 时卡片内 `雷达图需要至少 3 个数据点\n请添加更多数据`。
- 9d：逐行增删 + 默认 5 行 + 类型名标题 + 曲线开关已接；余 1 项：雷达提示缺第二行（原生 `ChartView` 只画第一行）。

### 10. 分组分配 `lib/tools/group_allocation.dart`
- 输入（2）：`n (人数)` hint `正整数`；`k (组数)` hint `正整数`；校验 `n 要填一个正整数`、`k 要填一个正整数`。
- 输出：`方案数 k!·S(n,k)`（`exactAndApprox`，TeX）；`斯特林数 S(n,k)`（Symja 原文，纯文本）。
- 原生缺口（3）：核心直接 Long 结果、无精确/近似与 TeX；Stirling 未走 Symja 原文。
  - **9e**：方案数走 Symja `Factorial[k]*StirlingS2[n,k]` + `exactAndApprox`（TeX），斯特林数走 Symja 原文，校验文案对齐。

### 11. n 边形染色 `lib/tools/cycle_coloring.dart`
- 输入（2）：`n (边数)` hint `不小于 3 的整数`；`k (颜色数)` hint `正整数`；校验 `n 要填一个不小于 3 的整数`、`k 要填一个正整数`。
- 输出：`染色方案数`（`exactAndApprox`，公式 `($k-1)^$n + ($k-1)*(-1)^$n`，TeX）。
- 原生缺口（3）：单行 Long、无近似/TeX、错误文案不同。
  - **9e**：`($k-1)^$n + ($k-1)*(-1)^$n` + `exactAndApprox`（TeX），校验文案对齐。

### 12. 对称变换 `lib/tools/symmetry.dart`
- 输入：模式下拉 `点关于直线对称` / `直线关于点对称` / `直线关于直线对称`；字段与 hint 见上（`分数如 1/2，或小数`、`Ax + By + C = 0 的 A` 等）。
- 校验：`请填写「$label」`、`「$label」只能填一个数`；`A 和 B 不能同时为 0（那不是一条直线），现在是 A=$a、B=$b`。
- 输出：模式 0 单行 `对称点 = (x ≈ xN, y ≈ yN)`；模式 1/2 `对称直线方程`（`polyEqualsZero`，TeX）+ 条件 `对称直线方程（近似）`。
- 原生缺口（4）：输出 label 不同（分量拆行）、模式 0 无 `精确 ≈ 近似`、直线方程无 TeX、退化文案无「现在是」。
  - **9e**：输出改为 `对称点`（单行 `精确 ≈ 近似`）与 `对称直线方程`（`polyEqualsZero` + TeX，条件近似行），退化文案带当前 A/B。

### 13. 圆的方程 `lib/tools/circle_equation.dart`
- 输入（6，两两并排）：`点1 x`…`点3 y`，hint `分数如 1/2，或小数`；`_need` 校验。
- 输出：`圆的一般方程`（`polyEqualsZero`，TeX）；`D`/`E`/`F`（`withApprox`）；`圆心`、`半径`（`withApprox`）；三点共线分支 `结果`（Symja 说明）。
- 原生缺口（4）：无一般方程行、D/E/F 无精确≈近似、无 TeX、共线分支文案。
  - **9e**：补 `圆的一般方程`（TeX）、D/E/F/圆心/半径 `withApprox`、`结果` 共线分支与 `_need` 校验。

### 14. 三点法向量 `lib/tools/vector_normal.dart`
- 输入（9，每点 3 并排）：`点 A 的 x` hint `例如 2/3、Sqrt[2]、Pi` …；空输入按 `0`（`_coord`）。
- 输出：`法向量 AB × AC`（Symja 原文 + tex）；`说明` = `法向量由向量 AB 与向量 AC 的叉积计算得到。`
- 原生缺口（3）：无 TeX、无说明行、空输入不按 0（原生要求每项都填）。
  - **9e**：`Cross[AB, AC]` 走 Symja 原文 + TeX、补 `说明` 行、空输入按 `0`。

### 15. 二分法求根 `lib/tools/bisection_method.dart`
- 输入（5，autoRun）：`函数 f(x)` hint `例如 x^3 - x - 2，变量用 x`（预填 `x^3 - x - 2`）、`区间左端点 a`（`1`）、`区间右端点 b`（`2`）、`精度 tolerance`（`0.0001`）、`最大迭代次数`（`100`）。
- 校验：`请输入函数表达式 f(x)`、`请填写区间端点 a 和 b`、`最大迭代次数必须是正整数`、`无法计算区间端点处的函数值`、`函数在区间端点处无定义或不是实数，请检查表达式与区间`、`区间左端点必须小于右端点（a =…，b =…）`、`函数在区间两端点必须异号：f(a) =…，f(b) =…`、`二分法计算没有返回预期结果`。
- 输出：`近似解`、`迭代次数`、`最终误差`、`迭代过程`（每行 `迭代 k: a=…, b=…, c=…, f(c)=…`，`_fmt6` 六位小数）。
- 原生缺口（5）：只收多项式系数（非任意表达式）、无 autoRun、无迭代过程行、数值非 `_fmt6`、错误文案不同。
  - **9e**：改收任意 `f(x)` 表达式 + 默认值 + autoRun，迭代过程行、`_fmt6` 六位小数与全套校验文案对齐。

### 16. 函数图像绘制 `lib/tools/function_plotter.dart`
- 输入：`函数 1..5` hint `例如 x^2、Sin[x]、Sqrt[x]`（首项预填 `x^2`）；`添加函数`/`删除函数`；intro 两个滑条 `横轴范围`/`纵轴范围`（默认 -10~10，范围 -50~50）。autoRun，按钮文案 `绘制`。
- 校验：`请至少填写一个函数表达式`；采样失败收进 `未能绘制的函数` 行（`$raw：$e`）。
- 输出：`函数图像` 图（360 高）；条件 `未能绘制的函数`（纯文本）。
- 原生缺口（5）：仅单函数、无滑条窗口、无 chart label、无失败说明行、无 autoRun/增删。
  - **9e**：1–5 个函数增删（默认 `x^2`）、横/纵轴 RangeSlider（-50~50、默认 -10~10）、
    `绘制` 按钮 + autoRun、chart label `函数图像`、`未能绘制的函数` 行；输出不再附带多余元信息行。

### 17. 参数方程绘图 `lib/tools/parametric_plotter.dart`
- 输入（5，autoRun）：`x = f(t)`（`Cos[t]`）、`y = g(t)`（`Sin[t]`）、`t 最小值`（`0`）、`t 最大值`（`6.3`）、`步长`（`0.1`）；预设 chip `椭圆` / `螺旋线` / `抛物线` / `心形线`。
- 校验：`请填写 x(t) 和 y(t) 表达式`、`请输入有效的 t 范围与步长`、`t 范围与步长必须是有限数`、`t 最小值必须小于 t 最大值`、`步长必须大于 0`、`采样失败：$e`。
- 输出：`参数方程图像`（等比例）；`方程` = `x = …，y = …；t ∈ [a, b]，步长 s（共 n 个采样点）`。
- 原生缺口（4）：无预设 chip、`方程` 行格式不同、无 chart label、无图内控件（原生图无控件）。
  - **9e**：补 4 个预设按钮（椭圆/螺旋线/抛物线/心形线，点击重算）、`方程` 行按 Dart 格式、
    chart label `参数方程图像`、hint/默认值/autoRun；曲线与断点处理保持原 PlotView/PlotCore 逻辑。

## 批次 9d 覆盖

- 统计 7 工具：输入标签/hint/校验文案、输出 label 顺序、精确+近似规则、TeX、图表门槛全部按 Dart 对齐；
  统计图表改为逐行增删（默认 5 行 `数据1..5` = 10..50，`添加数据`/`删除数据`），折线接 `直线/光滑曲线`。
- 通用基建（17 个工具共享）：`ToolRow(label, text, tex)`；`ExactApproxFormatter.richRowsFor`（精确/近似 + TeX，
  相等只留一行）；`exactApproxList`（分布表逐项）；`withApprox`（一行内拼接）；`ToolsActivity` 结果区用 `TexView`
  （不缩字号、超宽横向滚，解析失败退回纯文本）；图表标题行；近似位数统一读 `AppSettings.approxDigits`。
- 9e 范围：上表第 1、4、10–17 号工具 + 第 9 号雷达提示（剩余 43 项），其中卷积/二分法/绘图三类是交互重构。

## 批次 9e 收口

- 剩余 43 项全部补齐（含统计图表雷达 <3 的第二行提示 `请添加更多数据`），剩余缺口 **0**。
- 新增 `tools/ToolPageLogic.kt`（纯 Kotlin + Symja，无 Android 依赖）承载这 10 个工具的页面层
  校验、表达式、精确/近似/TeX 与行文案；`ToolsActivity` 只做输入控件与渲染。
- 新增测试 `ToolParityBatch9eTest`（21 条）：每工具输入校验/输出 label 顺序/精确+近似/TeX，
  以及卷积逐项、分组分配、染色方案数与 Dart golden 对齐（卷积 golden 用例补了页面原始文本字段）。
- 绘图工具复用插件内 `mathplugin/PlotView` / `PlotCore` / `PlotSampler` 曲线与断点处理（App 本体已无双份），只补输出 label 与输入控件。


## 批次 12：逐工具精确值复核（2026-12-15）

- 复核口径：以 `lib/tools/<name>.dart` + `lib/tools/tool_kit.dart` 为准，逐工具核对输入校验、Symja 表达式、
  精确/近似规则与 TeX。新增 `Batch12Test` 为 17 个工具各锁定 1 个真实样例，并锁定 Solve 输入文本/JVM 结果、
  `{`/`}` 键位与历史预览截断。
- **近似行 TeX**：Dart `exactAndApprox` 返回 `ToolText('$label（近似）', approx.text, tex: approx.tex)`；
  原生 `ExactApproxFormatter.richRowsFor` 之前近似行 `tex=null`，本批已补齐（用格式化后的完整小数生成 TeX），
  避免「精确在、近似 TeX 丢」和 6 位短文本覆盖设置位数。
- **Dart 本身只有数值的工具**（不改 Dart 行为、按 Dart 对齐）：线性回归 10 行均为
  `N[Round[With[...], 1/10^digits]]`；二分法 4 行均为 `_fmt6`；统计图表/函数图像/参数方程只有图表或方程文本。
  这些工具没有「精确值」行，原生不自造 Rationalize；其余 12 个工具均有 Dart 同款精确串 + TeX。
- **输入校验补齐**：直方图空频率/百分位/频率和改走 Dart 同款文案与 Symja 判等；二项分布补
  `n ≤ 100000` 与 `p ∈ [0,1]`（Symja 判区间，文案保留用户原文）；混合方差、线性回归补空栏/个数不一致的前置校验，
  避免 `parseNumberList` 抢先报错导致文案与 Dart 不同。
- **未修改 Dart 侧行为**：未发现需要改 Dart 才能对齐的冲突；Solve 的 `{{}}` 是原生显示层没接 `SolutionRules`
  且把 Symja 3.2.0 对 `Rule` 生成的残缺 TeX 交给 TexView 导致（详见 PROGRESS 批次 12）。

## 批次 14：17 工具真实 Symja 对照表（每工具 2 组，JVM 实跑）

> 口径：`native` 侧与 Dart 页面同一条 Symja 表达式（`lib/tools/<name>.dart` 原文），
> JVM 单测（`Batch14Test`）真实跑出；下表为 `label | 文本` 逐行对照。
> 注：近似值统一取 Symja 求值得到的数值对象按设置位数（默认 10 位小数）格式化，
> 避免 Symja `toString()` 把标量截成 6 位有效数字（实测回归 `r` 曾被截成 `0.9759`）。

| # | 工具 | 样例 1 输入 → 输出行 | 样例 2 输入 → 输出行 | 差异 / 修复 |
|---|------|---------------------|---------------------|-------------|
| 1 | 错位相减法 | `a=1,b=0,q=3,m=0` → A=`3/2`（近似 `1.5`）、B=`-3/4`（近似 `-0.75`）、Sₙ=`S(n) = (3/2·n - 3/4)·3^n + 3/4` | `a=2,b=1,q=2,m=1` → A=`8`、B=`-4`（与近似同值不留近似行）、Sₙ=`S(n) = (8·n - 4)·2^n + 4` | 近似改走 Dart `N[Round[Rationalize[aExpr], 1/10^d]]` 原文 + Symja 数值格式化 |
| 2 | 二项分布 | `n=4,p=1/3` → EX=`4/3`≈`1.3333333333`、DX=`8/9`≈`0.8888888889`、P0=`16/81 ≈ 0.1975308642`、P4=`1/81 ≈ 0.012345679` | `n=5,p=1/2` → EX=`5/2`≈`2.5`、DX=`5/4`≈`1.25`、P0=`1/32 ≈ 0.03125`、P2=`5/16 ≈ 0.3125` | 数值列改走 Dart 原文 `With[... N[Table[...,], digits]]`（不再用 Kotlin `exactApproxListOf` 格式化近似）；EX/DX 仍 `exactAndApprox` |
| 3 | 超几何分布 | `N=10,M=4,n=3` → EX=`6/5`≈`1.2`、DX=`14/25`≈`0.56`、P0=`1/6 ≈ 0.1666666667`、P3=`1/30 ≈ 0.0333333333` | `N=8,M=3,n=2` → EX=`3/4`≈`0.75`、DX=`45/112`≈`0.4017857143`、P0=`5/14 ≈ 0.3571428571`、P2=`3/28 ≈ 0.1071428571` | 同二项：数值列走 Dart `N[Table[...,], digits]` 原文 |
| 4 | 卷积分布列 | X={0:1/2,1:1/2} Y={0:1/3,1:1/3,2:1/3} → `1/6 ≈ 0.1666666667`、`1/3 ≈ 0.3333333333`×2、`1/6 ≈ 0.1666666667`、概率总和=`1` | X={0:1/4,1:1/2,2:1/4} Y={0:1/2,1:1/2} → `1/8 ≈ 0.125`、`3/8 ≈ 0.375`×2、`1/8 ≈ 0.125`、概率总和=`1` | 逐项近似照 Dart `N[Round[Rationalize[Total[...]], 1/10^d]]`；总和照 `N[Rationalize[Total[...]], digits]` |
| 5 | 卡方检验 | `a=10,b=20,c=30,d=40` → K²=`50/63`≈`0.7936507937` | `a=5,b=7,c=8,d=4` → K²=`216/143`≈`1.5104895105` | 表达式与 Dart `With[...,Module[...]]` 一致 |
| 6 | 线性回归 | `x=1 2 3, y=2 4 6` → `2, 4, 2, 8, 4, 1, 2, 0, 0, 1` | `x=1 2 3 4, y=2 3 5 8` → `2.5, 4.5, 5, 21, 10, 0.9759000729, 2, -0.5, 1, 0.9523809524` | **修复**：之前直接用 Symja 文本把 r 截成 `0.9759`、R² 截成 `0.952381`；现按 Dart `N[Round[With[...], 1/10^d]]` 结果逐项格式化到设置位数 |
| 7 | 混合方差 | `n=2 3,m=1/2 3/2,v=1 1` → μ=`11/10`≈`1.1`、方差=`31/25`≈`1.24` | `n=1 2,m=0 2,v=1 4` → μ=`4/3`≈`1.3333333333`、方差=`35/9`≈`3.8888888889` | 表达式同 Dart `Total[...]/Total[...]` |
| 8 | 直方图统计 | `a=0,d=1,f=1/2 1/3 1/6` → 均值=`7/6`≈`1.1666666667`、方差=`5/9`≈`0.5555555556`、中位数=`1`；边界标签 `0,1,2,3` | 同左 + 百分位 `3/4` → `3/4 百分位数`=`7/4`≈`1.75` | 表达式与 `_quantile` 同 Dart；边界标签取 Symja 原文 |
| 9 | 统计图表 | `A=0.5,B=2` → 仅图表（labels `[A, B]`，values `[0.5, 2.0]`） | `A=10,B=30`（饼图）→ 仅图表（百分比 `[25.0, 75.0]`） | Dart 本页不接 Symja，无文字结果行（图表数值仅解析输入） |
| 10 | 分组分配 | `n=5,k=3` → 方案数 `150`、斯特林数 `S(5,3)=25` | `n=4,k=2` → 方案数 `14`、斯特林数 `S(4,2)=7` | `Factorial[k]*StirlingS2[n,k]`、`StirlingS2[n,k]` 同 Dart |
| 11 | n 边形染色 | `n=5,k=3` → `30` | `n=4,k=2` → `2` | `($k-1)^$n + ($k-1)*(-1)^$n` 同 Dart |
| 12 | 对称变换 | 模式0 点(1,1) 关于 `2x+y=0` → `(-7/5 ≈ -1.4, -1/5 ≈ -0.2)` | 模式1 直线 `x=0` 关于点(2,3) → `x - 4 = 0`；模式2 直线 `x=0` 关于 `y=0` → `x = 0` | 精确/近似均走 Dart `With[... Module[...]]` + `N[Round[Rationalize[expr], 1/10^d]]` |
| 13 | 圆的方程 | 三点 (0,0)(2,0)(0,2) → 一般方程 `x^2 + y^2 - 2·x - 2·y = 0`、D/E/F=`-2/-2/0`、圆心`(1, 1)`、半径 `Sqrt(2) ≈ 1.4142135624` | 三点 (1,0)(0,1)(-1,0) → `x^2 + y^2 - 1 = 0`、D/E/F=`0/0/-1`、圆心`(0, 0)`、半径 `1` | 精确/近似均来自 Dart `defExpr`/`centerExpr`；共线分支 `结果` 文案不变 |
| 14 | 三点法向量 | A(0,0,0) B(1,0,0) C(0,1,0) → `{0,0,1}`（TeX `\{0,0,1\}`） | A(0,0,0) B(2/3,0,0) C(0,1,0) → `{0,0,2/3}`（TeX 含 `\frac{2}{3}`） | `Cross[AB, AC]` 原文；坐标保留用户输入不转小数 |
| 15 | 二分法求根 | `x^3-x-2,[1,2],1e-4` → 近似解 `1.521420`、迭代 `14`、误差 `0.000061` | `x^2-2,[1,2],1e-4` → 近似解 `1.414180`、迭代 `12`、误差 `0.000244` | 整个算法由同一条 Symja `Module[... While[...]]` 返回，Kotlin 只做 `_fmt6` 格式化 |
| 16 | 函数图像绘制 | `x^2` → 仅图表（Symja 采样 y=`0, 0.25, 1` @ x=0,0.5,1） | `bad：x` → `未能绘制的函数`=`bad：x` | 采样走 Symja `PlotSampler`；无计算结果行 |
| 17 | 参数方程绘图 | `Cos[t], Sin[t], [0,6.3], 0.1` → 方程 `x = Cos[t]，y = Sin[t]；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）` | `2*Cos[t], Sin[t], [0,6.3], 0.1` → `x = 2*Cos[t]，y = Sin[t]；…（共 64 个采样点）` | 采样走 Symja `PlotSampler`；`方程` 行为输入摘要（Dart 同） |

## 批次 16：图表专用数据也走 Symja（2026-12-15）

文字结果行已在批次 14 对齐；本批修 3 处 Dart 从 Symja 取数、原生仍用 Kotlin double 的图表数据，
并复核其余全部图表工具（共 8 处 `ToolChart(`）：

| 工具 | Dart 表达式原文（`session.compute(...)`） | 原生改法 |
|------|-------------------------------------------|---------|
| 直方图统计 | 密度 `With[{a=…,d=…,f=…}, N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]`；边界 `With[{a=…,d=…,f=…}, N[Table[a+i*d, {i,0,Length[f]}], 8]]` | `ToolChartData.histogramChartData` 两条表达式取数；`computeHistogram` 结果仅解析失败兜底 |
| 线性回归 | 散点 `{N[x], N[y]}`；直线 `N[Round[With[{x=…,y=…}, Module[...]], 1/10^digits]]` | `ToolChartData.regressionChartData` 两条表达式取数；不再调用 `computeRegression` 出图 |
| 卡方检验 | 比例 `With[{a=…,b=…,c=…,d=…}, N[{a/(a+b), b/(a+b), c/(c+d), d/(c+d)}]]` | `ToolChartData.chiSquareProportions` 取数；不再调用 `computeChiSquare` 出图 |
| 二项分布 | `N[Table[Binomial[n,i]*p^i*(1-p)^(n-i), ...], digits]` 数值列 | 批次 14 已走 Symja `binomialNumericTableExpr`，图表用其解析值 |
| 超几何分布 | `N[Table[Binomial[mm,j]*.../Binomial[nn,kk], ...], digits]` 数值列 | 批次 14 已走 Symja `hypergeometricNumericTableExpr`，图表用其解析值 |
| 统计图表 | Dart 页面明确不接 Symja（只按输入解析 double 坐标/饼图百分比） | 保持 `computeStatisticalCharts` double，与 Dart 一致 |
| 函数图像绘制 | `session.sample(...)`（Symja 采样） | 插件 `PlotSampler` 通过 `PluginHost.evaluate` 走 Giac `evalf` 逐点采样 |
| 参数方程绘图 | `session.sample(...)` 对 x(t)、y(t) 各采一次 | 插件 `PlotSampler` 通过 `PluginHost.evaluate` 走 Giac `evalf`，采样点列/断点同 Dart |

断言：`Batch16Test` 3 条，逐字符断言上述表达式原文、JVM 实测图表数值并锁定 `ToolsActivity` 接线。

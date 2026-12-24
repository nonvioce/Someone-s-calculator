# 「高中数学工具」插件 17 工具核对表（批次 79，插件 1.1.0）

> 口径：逐工具对照 `lib/tools/<name>.dart`（Flutter 规格书）与 `native/docs/TOOL-PARITY.md` 的
> 输入项/校验文案/输出行/精确+近似/TeX/图表；实现位于
> `native/plugin-math-tools/src/main/java/com/nonvioce/cal/{ToolsActivity.kt,tools/*.kt}`。
> 本轮只改插件 1.1.0（apiVersion 2），不改 Dart。

## 本轮共性问题

1. **结果区不渲染公式**（批次 65 插件化时用等宽 `TextView` 回退，`row.tex` 只当文本显示）。
   → 宿主 `:plugin-api` 升 **API 2**：`PluginHost.createFormulaView(context, tex, plainText, fontSizeSp)`
   由 `MathFormulaView`（`TexView` + `HorizontalScrollView`，不缩字号、超宽横滚、解析失败退回纯文本、
   E-Ink/MD3 配色）实现；插件 `MathToolsPageView.renderResult` 对 `row.tex` 非空行调用宿主渲染，
   旧宿主/单测无宿主能力时仍回退等宽 `TextView`。宿主 `PLUGIN_API_VERSION = 2`，旧 `apiVersion: 1`
   插件（1.0.0）继续兼容安装/加载。
2. **分布概率行的分数只以 `1/6 ≈ …` 纯文本呈现**（Dart `withApprox` 无 TeX）。
   → 新增 `ExactApproxFormatter.withApproxTex`：精确分数输出 `\frac{a}{b}`，附 `\approx 小数`；
   二项/超几何 `P(X = k)` 与卷积 `X + Y = …`/`概率总和` 行补上 TeX（`N > 2000`/大 n 只给数值列时仍无 TeX）。
3. **对称变换模式 1 公式符号错误**（静态核对发现）：直线 `Ax+By+C=0` 关于点 `(x,y)` 的对称直线
   应为 `C' = -2Ax - 2By - C`；旧实现写成 `C - 2Ax - 2By`，`C≠0` 时静默算错（既有用例 C=0 掩盖）。
   → 已修为 `-2*A*x - 2*B*y - C`，新增 `C≠0` 断言。
4. **对称变换近似值精度**：模式 0/1/2 的 `evalf(..., digits)` 未多取 10 位再排版，与其它工具口径不一致。
   → 统一为 `evalf(..., digits + 10)` 后再按位数格式化。
5. **三点法向量 TeX**：`GiacMath.texOf` 增加独立 `pi → \pi`（坐标支持 `pi`，渲染为 π 而不是字母 p、i）。
6. **工具页忽略宿主设置**（批次 65 迁移遗留）：`approxDigits` 被硬编码为 `15`（宿主默认 10、设置页可调 0..15），
   `eInk` 被硬编码为 `false`（E-Ink 主题下工具页不切换灰阶配色）。
   → API 2 增加 `PluginHost.approxDigits()` / `PluginHost.isEInk()`；插件 `MathToolsPageView` 构造时读取宿主设置
   （旧宿主/单测回退 10 / false）。

## 17 工具逐项核对

| # | 工具 | 输入/校验（对齐 Dart） | 输出行（label 顺序） | 精确+近似 | TeX / 渲染 | 图表 | 本轮核对结论 / 修复 |
|---|------|------------------------|----------------------|-----------|-----------|------|---------------------|
| 1 | 错位相减法 | 4 文本 `a/b/q/m`；`q≠1`、`m` 整数且 `|m+1|≤1024`、`0` 底负指数拦截 | 结果 `S(n) = …`、`A`、`A（近似）`、`B`、`B（近似）`（相等去重） | ✅ 精确分数 + 近似（`exactApproxRows`） | 结果行公式 + A/B TeX 已有 | 无 | ✅ 逻辑对齐；**修复**：结果行 TeX 此前未渲染 → 走 API 2 渲染。注：原生 label 用 ASCII `S(n) = (A*n + B)*q^n - B`（Dart 为上下标形式），正文/TeX 公式一致 |
| 2 | 二项分布 | `n` 非负整数 `≤100000`、`p∈[0,1]`（分数/小数）；文案对齐 | `期望 EX`、`方差 DX`、`P(X = i)`（`min(n+1,200)` 项）、截断时 `概率明细` | ✅ EX/DX 精确+近似；P 行 `精确 ≈ 近似`（`n≤2000`；更大只数值） | EX/DX TeX；**修复**：P 行补 `\frac{a}{b} \approx d` TeX | 未截断时 `概率分布` 柱图（峰值强调） | ✅ 核对通过；补概率行分数 TeX |
| 3 | 超几何分布 | `N>1`、`N≤100000`、`M,n∈[0,N]` 整数；文案对齐 | `期望 EX`、`方差 DX`、`P(X = k)` 从 `max(0,n-(N-M))` 到 `min(n,M)`、截断 `概率明细` | ✅ EX/DX 精确+近似；每项 `精确 ≈ 近似`（`N≤2000`；更大只数值） | EX/DX TeX；**修复**：每项补 `\frac{…}{…} \approx d` TeX；分数逻辑经 `computeHypergeometricRows` 断言 | 未截断时 `概率分布` 柱图，x 轴从真实 k 起 | ✅ 核对：精确分数逻辑自批次 14 起存在（`Batch14Test`/`ToolParityBatch9dTest` 锁定 `1/6 ≈ 0.1666666667`）；“只看到小数”的可见原因是结果区不渲染 TeX 且概率行无 TeX（分数只是斜杠纯文本）。**修复**：概率行改为分数 TeX 渲染，同时保留 `1/6 ≈ 0.1666666667` 纯文本用于复制 |
| 4 | 卷积分布列 | X/Y 逐行「取值/概率」增删；空栏/非数字/负概率拦截；概率和必须为 1（Giac 精确判等） | `X + Y = v`（按数值排序合并）、`概率总和` | ✅ 每项 `精确 ≈ 近似`（精确和走 Giac） | **修复**：每项及概率总和补 `\frac` TeX（概率和=1 时无 TeX） | 无（Dart 无图） | ✅ 核对通过；补分数 TeX |
| 5 | 卡方检验 | `a/b/c/d` 两两并排 + `_need` 文案；额外拦负数与零行/列（比 Dart 更严，不误杀合法输入） | `K²` | ✅ 精确分数 + 近似 | K² TeX (`\frac`) | `各组比例` 堆积条（4 比例 Giac 取数） | ✅ 核对通过 |
| 6 | 线性回归 | `x值`/`y值` 空格分隔；空/个数不一致/全同 x 或 y 提前校验 | 固定 10 行（`x 均值 x̄` … `决定系数 R²`） | Dart 仅数值（`N[Round[…]]` 按位数）→ 原生同样仅数值 | 无（Dart 无 TeX） | `散点与回归直线`（可开关回归直线） | ✅ 核对通过；Giac 表达式与 Dart 同式 |
| 7 | 混合方差 | 三组个数一致、非负样本量/方差、总样本量≠0 | `总均值 μ`、`混合方差` | ✅ 精确分数 + 近似 | 两行 TeX | 无 | ✅ 核对通过 |
| 8 | 直方图统计 | `a/d/频率(空格)/百分位(可选 0~1 比例)`；频率和必须为 1（Giac 精确）；百分位区间校验 | `均值`、`方差`、`中位数`、`{p} 百分位数`（可选） | ✅ 精确分数 + 近似 | 四行 TeX | `直方图`（边界用精确原文如 `1/2`；柱高 f/d） | ✅ 核对通过 |
| 9 | 统计图表 | 逐行增删（默认 5 行）、条形/折线/饼图/雷达、折线直线/光滑；空行跳过、非数字/饼图负数拦截 | 仅图表（Dart 无文字行） | 数值直读 double（Dart 同页不接 Giac） | — | 条形/折线/饼图/雷达；雷达 <3 两行提示 | ✅ 核对通过 |
| 10 | 分组分配 | `n/k` 正整数、`≤20`；`k>n` 自然得 0 | `方案数 k!·S(n,k)`、`斯特林数 S(n,k)` | ✅ 方案数精确（整数相等单行），斯特林数整数 | 两行 TeX | 无 | ✅ 核对通过 |
| 11 | n 边形染色 | `n≥3` 整数、`k≥1` 正整数；`k≤2` 特判不限制 `n`；`k>2` 时 `n≤63` | `染色方案数` | ✅ 精确整数（相等单行） | TeX | 无 | ✅ 核对通过 |
| 12 | 对称变换 | 三模式字段/hint/退化直线校验（`A、B` 不同时为 0，带当前值文案） | 模式 0：`对称点`；模式 1/2：`对称直线方程` + 条件 `对称直线方程（近似）` | ✅ 模式 0 分量 `精确 ≈ 近似`；模式 1/2 条件近似行 | 模式 1/2 `polyEqualsZero` TeX；模式 0 Dart 无 TeX（纯文本） | 无 | ✅ 核对发现并**修复**：模式 1 `C'` 符号错误；近似 evalf 多取 10 位；模式 0/2 回归断言保留 |
| 13 | 圆的方程 | 6 坐标 `_need`；三点共线分支 `结果：三点共线（没有外接圆）` | `圆的一般方程`、`D`、`E`、`F`、`圆心`、`半径` | ✅ `D/E/F/圆心/半径` 为 `精确 ≈ 近似`（相等去重） | 一般方程 TeX；半径 TeX（`\sqrt`）；D/E/F 纯文本（Dart 同） | 无 | ✅ 核对通过；Cramer 行列式与 Dart Solve 等价（Batch14 三组坐标断言） |
| 14 | 三点法向量 | 9 坐标（空按 `0`，支持分数/`sqrt`/`pi`） | `法向量 AB × AC`、`说明` | 精确向量（分数/根式精确），无近似行（Dart 同） | 向量 TeX `\left[…\right]`；**修复**：`pi → \pi` | 无 | ✅ 核对通过（文本为 Giac 列表 `[0, 0, 2/3]`，批次 66 既定口径） |
| 15 | 二分法求根 | `f(x)/a/b/tol/maxIter`，autoRun 默认 `x^3 - x - 2`、`1`、`2`、`0.0001`、`100`；端点根/异号/大小校验 | `近似解`、`迭代次数`、`最终误差`、`迭代过程`（`迭代 k: a=…, b=…, c=…, f(c)=…`） | 数值 6 位小数（Dart `_fmt6`） | 无（Dart 无 TeX） | 无 | ✅ 核对通过 |
| 16 | 函数图像绘制 | 1–5 函数增删、横/纵轴范围滑条（-50~50，默认 -10~10）、autoRun、按钮「绘制」 | 失败时 `未能绘制的函数` | 采样 `evalf(expr,15)` 逐点 | 无（图） | `函数图像`（多曲线、断点抬笔） | ✅ 核对通过 |
| 17 | 参数方程绘图 | 5 字段 + 4 预设 chip（椭圆/螺旋线/抛物线/心形线）、autoRun | `方程` = `x = …，y = …；t ∈ [a, b]，步长 s（共 n 个采样点）` | 采样 `evalf(expr,15)` | 无（Dart 无 TeX） | `参数方程图像`（等比例） | ✅ 核对通过 |

## 测试与证据

- 插件模块单测：`MathToolsPluginTest`（manifest 1.1.0/apiVersion 2/minAppVersion、17 页注册、`PluginEval` 委托）。
- 宿主 JVM：
  - `MathToolsPluginE2ETest`（17 工具 core 经真实 Giac 冒烟；超几何 `6/5`、二项 `4/3`、错位相减 `3/2` 等保持）；
  - `Batch79PluginTest`（API 2 兼容、`createFormulaView` 宿主/插件接线、超几何/二项概率分数 TeX、卷积 TeX、错位相减 TeX、对称变换 `C'` 修复、1.1.0 workflow）；
  - `ToolParityBatch9dTest`（概率行 TeX 断言同步）；`Batch14Test`/`ToolParityBatch9eTest` 等原有 17 工具回归全量跑。
- `android-instrumented`：CI 现场生成 `math-tools-1.1.0.zip` 进 `androidTest/assets`，真 ART 加载并断言 version `1.1.0` / apiVersion 2 / 17 页，以及 `apiVersion=1` 旧 manifest 仍可加载。
- CI：Native CI run **51576983517**（`18460e9`）全绿（native / release / android-instrumented / report）；app 单测 442/0/0，插件单测 3/0/0。
- Release：tag `plugin-math-tools-v1.1.0`（`18460e9`）触发 `plugin-release.yml`，产物 `math-tools-1.1.0.zip` **132,264 字节**、sha256 `8da6672b0761874f5dd305e26b3db61bf003c04c0e060b8b5f3a3361e02a95cd`（重新下载校验一致）；`main` 的 `plugins/index.json`（commit `538e473`）已更新为 1.1.0 / minAppVersion 2.0.0-beta.6 / 同 sha256 / 132264 字节。

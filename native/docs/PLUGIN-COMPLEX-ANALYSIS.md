# 复变函数插件（complex-analysis）

批次 101 新增的官方插件，模块位于 `native/plugin-complex-analysis/`，插件 id `complex-analysis`，
版本 `1.1.0`，插件 API `3`，最低宿主版本 `2.1.2`（`minAppVersion`）。

> 计算红线：所有数学运算（留数、积分、求根、极限、数值积分、绘图采样）都拼成 Giac 表达式交给
> 宿主 `PluginHost.evaluate`；Kotlin 侧只做输入校验、表达式拼接、结果文本排版与绘图坐标换算。

## 功能

插件在宿主工具页注册 3 个页面：

### 1. 复积分（`complex-integral`）

- 输入 `f(z)`（Giac 表达式，变量 `z`）和围道：
  - 圆形：圆心 `z0`（复数）、半径 `R`；
  - 线段：起点 `A`、终点 `B`（复数）；
  - 矩形：左下角 `z0`（复数）、宽 `w`、高 `h`；
  - 自定义参数化：`z(t)`（含 `t` 与 `i`），`t` 从 `a` 到 `b`。
- 输出精确结果（若可得）与数值近似（`evalf` 位数取宿主设置 `approxDigits()`），并标注所用方法：
  1. 圆围道优先尝试**留数定理**：Giac `denom(f)` → `cSolve(denom=0,z)` 找复极点 → 判断是否在圆内 →
     `residue(f,z,p)` 求和 → `2*pi*i*ΣRes`；若极点落在围道边界上直接报错（留数定理不适用）；
  2. 其余（或极点检测不完整/留数定理失败时）走**参数化积分**：在 Giac 内用自适应复合 Simpson
     （64 → 128 → 256 段，按相邻两次结果之差 `|S(2n)-S(n)|` 作为误差估计），
     每个节点 `evalf(subst(f(z(t))*z'(t), t, t_k))` 后按 Simpson 权重求和，不调用符号 `integrate`，
     也不用带符号 `k` 的 `sum(subst(...))`（避免 Giac 符号展开卡死）。页面显示段数、估计误差与未收敛提示。
  3. 超越函数（`tan(z)`、`exp(1/z)`、`log` 等）无法用 `denom`/`numer` 完整列出奇点时，
     不静默绕过：页面明确提示「极点/零点可能漏检」，圆围道保留数值积分回退。
- 内置常见例子预设：`∮ dz/(z^2+1), |z|=1/2`、`∮ dz/(z^2+1), |z-i|=1`、`∮ e^z/z^5 dz, |z|=1`、
  `∫ z^2 dz, 0→1+i`、`∮ dz/z 矩形 [-1-i,1+i]`、`∮ dz/(z^2+1), z=e^{it}`。

### 2. 留数（`complex-residue`）

- 输入 `f(z)` 与点 `z0`（如 `i`、`0`、`1/2`）。
- 输出 Giac `residue(f, z, z0)` 的精确留数与 `evalf` 近似。
- 尝试用 Giac `limit` 判定该点奇点类型：可去奇点/解析点、`k` 阶极点（`k=1..8`）、
  否则标为本性奇点或 Giac 无法判定。
- 可选「留数定理校核」开关：以 `z0` 为圆心、半径 1 的圆围道做一次复积分，与 `2πi·Res` 对照
  （圆内若含其它奇点，两者会相差其它留数，页面有提示）。
- 预设：`1/(z^2+1) @ i`、`e^z/z^5 @ 0`、`1/(z-1)^2 @ 1`、`sin(z)/z @ 0`、`1/(z^2+1) @ 0`。

### 3. 围道与奇点分布图（`complex-plane`）

- 绘制复平面（Re 轴 / Im 轴、自适应网格与刻度），叠加所选围道与奇点标记：
  - 实心圆（加十字）：极点；
  - 空心圆：零点；
  - 圆环加中心点：可去奇点；
  - 实心方块：本性奇点（或无法判定阶数）。
- 奇点来源：`denom(f)` → `cSolve(..., z)` 得候选极点，`numer(f)` → `cSolve(..., z)` 得零点；
  极点类型用 Giac `limit` 判定。分母/分子含超越函数时标记结果不完整并提示可能漏检；
  `tan/cot/sec/csc` 会先词法改写为 `sin/cos` 以便暴露分母。
- 每条奇点旁标注数值与类型，页面下方列出图例文本与坐标列表。
- 自定义参数曲线采样：沿 `t` 取 65 个节点，一次性向 Giac 求 `evalf([re(z(t)), im(z(t))], ...)`。
- 使用插件自带 Canvas 视图 `ComplexPlaneView`，不依赖宿主已删的绘图类，也不跨模块引用
  math-tools 的 `PlotView`；E-Ink 主题下白底黑线灰阶，深色主题自动使用高对比亮色标记。
- 绘图交互：支持「放大 + / 缩小 − / 复位」按钮与双指缩放、单指拖动平移、点击标记选中查看信息；
  视窗保持 Re/Im 等比例（正方形绘图区），极远奇点不会把围道压成不可见小点，页面另有提示。
- 开放参数曲线（如 `z(t)=exp(i*t), t∈[0,π]`）不再被误判为闭合曲线。
- 输入校验：`f(z)` 只允许变量 `z`、虚数 `i`、常数 `pi` 与白名单函数，拒绝其它自由变量
  （如 `a/z`、`x^2+1`）、赋值/分号等注入字符；半径/矩形宽高/参数区间必须为实数且范围合法。
- Android 生命周期：所有 `host.evaluate` 均在后台线程执行；任务带代际 token，页面 detach（旋转/退出）
  后旧结果直接丢弃，避免回调操作已分离的 View；忙碌期禁用主按钮并忽略预设重入。

## Giac 探针实测（host linux-x86_64，批次 102）

`ComplexAnalysisProbeTest` 把每个表达式放进独立子 JVM 求值（单表达式超时 6s，超时即强杀），
CI 日志 `GIAC_PROBE` 真实输出（run `53242796622` / `53242192118`；批次 103 复测 run `53246138936`）：

| 表达式 | 实测输出 |
| --- | --- |
| `residue(1/(z^2+1), z, i)` | `1/(2*i)`（`evalf` → `-0.5*i`） |
| `residue(1/(z^2+1), z, -i)` | `1/(-2*i)` |
| `residue(exp(z)/z^5, z, 0)` | `1/24` |
| `residue(1/(z-1)^2, z, 1)` | `0` |
| `residue(sin(z)/z, z, 0)` | `0`（0 点解析；`limit(sin(z)/z, z, 0)` = `1`） |
| `residue(1/(z*(z-1)), z, 0)` / `at 1` | `-1` / `1` |
| `residue(exp(z)/(z-1), z, 1)` | `exp(1)` |
| `solve(z^2+1=0, z)` | `[]`（**host 默认 `solve` 只返回实根**） |
| `solve(z^2+2*z+5=0, z)` | `[]` |
| `solve((z-1)^2*(z+2)=0, z)` | `list[-2,1]` |
| `cSolve(z^2+1=0, z)` | `list[i,-i]` |
| `cSolve(z^2+2*z+5=0, z)` | `list[-1+2*i,-1-2*i]` |
| `cSolve(z^5=0, z)` | `list[0]` |
| `cZeros(z^2+1, z)` | `[-i,i]` |
| `proots([1,0,1])` | `proots([1,0,1])`（未求值，不可用） |
| `denom(1/(z^2+1))` | `z^2+1` |
| `denom(exp(z)/z^5)` | `z^5` |
| `denom(tan(z))` / `numer(tan(z))` | `1` / `tan(z)`（超越函数检测不出） |
| `cSolve(cos(z)=0, z)` | `list[-1/2*pi,1/2*pi]`（约 83ms；有限主值候选） |
| `denom(tan2sincos(tan(z)))` | `cos(z)`（tan 可改写暴露分母） |
| `denom(exp(1/z))` / `numer(exp(1/z))` | `1` / `exp(1/z)`（复合超越项，分类为不完整） |
| `denom(sin(1/z))` | `1` |
| `numer((z^2-1)/(z^2+1))` | `z^2-1` |
| `denom(sin(z)/z)` | `z` |
| `limit((z-i)/(z^2+1), z, i)` | `1/(2*i)` |
| `limit((1/(z^2+1)), z, i)` | `infinity` |
| `limit((1/(z-1)^2), z, 1)` | `+infinity` |
| `limit((z-0)^5*(exp(z)/z^5), z, 0)` | `1` |
| `2*pi*i*(residue(...i)+residue(...-i))` | `0`（\|z\|=2 两极点留数和抵消） |
| `evalf(2*pi*i*sum(residue(1/(z^2+1), z, k*i), k=1..1), 12)` | `3.14159265359`（\|z-i\|=1 → π） |
| 展开式 Simpson n=16，\|z\|=2 | `-0.104636054940259e-14+0.697573699601726e-15*i`（≈0） |
| 展开式 Simpson n=16，\|z-i\|=1 | `3.13754991336773`（n=16 近似；n=64 更逼近 π） |

结论与实现约束：

- `residue(expr, z, point)` 可用，返回精确表达式；`residue(sin(z)/z, z, 0)=0`（解析点留数为 0；
  可去奇点由 `limit=1` 判定）。近似值由 `evalf(residue(...), digits)` 得到。
- **host `solve` 只给实根**：`solve(z^2+1=0, z)` 返回 `[]`。插件找极点/零点统一走 `cSolve`，
  其后依次回退 `cZeros` → `solve`；根列表去重（`z^5` 只返回 `list[0]`）。
- `denom` / `numer` 只对有理式可靠；`tan(z)` 的 `denom=1`、`numer(tan(z))=tan(z)` 检测不出。
  1.1.0 起：把 `tan/cot/sec/csc` 词法改写为 `sin/cos`（必要时回退 `tan2sincos`）暴露分母
  `cos(z)`，并用实测可用的 `cSolve(cos(z)=0,z)` 列出有限主值候选（`±pi/2`），
  但同时标记扫描不完整（tan 有无穷多极点），页面提示漏检，圆围道仍回退数值积分。
  `exp(1/z)` / `sin(1/z)` 这类复合超越项没有 `denom` 信息，同样标记不完整并提示。
- 复点 `limit` 正常：极点/可去/阶数判定按 `limit` 结果分类（阶数检测到 8 阶，`exp(z)/z^5` 为 5 阶）。
- 探针实测符号 `integrate` 对复值参数被积函数不返回，因此插件**不使用符号 integrate**：
  精确结果只来自圆围道的留数定理；线段 / 矩形 / 自定义参数曲线统一用 Giac 内自适应 Simpson 数值求和
  （1.1.0 起 64→128→256 段，按 `|S(2n)-S(n)|` 估计误差并显示）。
- Simpson 逐节点生成 `evalf(subst(g, t, t_k))` 后按权重求和（Kotlin 只拼字符串，数值全部 Giac 算），
  不使用带符号 `k` 的 `sum(subst(...))`；旧探针/测试曾因无超时表达式拖住 CI（step 以 143 被取消）。
- 数值积分为自适应 Simpson（64→256 段）；若到 256 段仍未达目标误差会标注「未达到目标误差」，
  靠近奇点/高振荡时可改选更平滑围道。
- 圆围道与线段/矩形围道经过已知极点会提前拒绝；自定义参数曲线经过极点仍只能靠数值表现发现。
- 自定义参数化 `z(t)` 的 `t` 范围需为实数；`z(t)` 必须含参数 `t`；绘图采样 65 个节点并自动判断是否闭合。
- 超越函数（`tan`/`exp(1/z)`/`log` 等）的奇点列表可能不完整：页面明确提示漏检，圆围道回退数值积分。
- 虚数单位按 Giac 写法用 `i`，圆周率用 `pi`；输入框会把 `π` 归一成 `pi`、`×÷−` 归一成 `* / -`。

## 构建与打包

```bash
# 仅构建插件 zip（需要 ANDROID_HOME / ANDROID_SDK_ROOT）
gradle -p native :plugin-complex-analysis:packagePluginZip
# 产物：native/plugin-complex-analysis/build/dist/complex-analysis-1.1.0.zip
```

- 依赖：`compileOnly(project(":plugin-api"))`、`compileOnly(appcompat)`、`compileOnly(material)`；
  运行时由宿主提供，插件 dex 不打包这些类。
- CI（`.github/workflows/native-ci.yml`）：运行 `:plugin-complex-analysis:testDebugUnitTest` +
  `:plugin-complex-analysis:packagePluginZip`，上传 artifact `native-plugin-complex-analysis-<sha>`，
  并把 zip 放进 androidTest assets。
- 单测：
  - 插件模块 `native/plugin-complex-analysis/src/test/.../ComplexAnalysisPluginTest.kt`（假求值器：
    入口注册 3 页、表达式拼接、解析、围道几何、manifest / CI 契约）；
  - 宿主 JVM 测试 `native/app/src/test/.../plugin/Batch101ComplexPluginTest.kt`（真实 host Giac：
    留数、圆/线段/矩形/自定义复积分、Simpson 数值积分、极点零点检测、绘图采样）；
  - 探针 `native/app/src/test/.../ComplexAnalysisProbeTest.kt`（`GIAC_PROBE` 输出，记录 Giac 实测行为）。

## 已知限制 / 后续

- 已发布 **1.1.0**：tag `plugin-complex-analysis-v1.1.0` → GitHub Release 资产 `complex-analysis-1.1.0.zip`
  （57,830 字节，sha256 `688d2092d587c532d6d8ded638f38ca24f46bdcd0d4a7ae2b1a79ba40e9956f1`），
  `main` 的 `plugins/index.json` 已由 commit `6255e89` 更新到 1.1.0 并与资产一致；
  Native CI run `53247142366` 全绿（app 518 / plugin 71 / android-instrumented success），
  Release workflow run `53247785831` success。
- 已发布 **1.0.0**：tag `plugin-complex-analysis-v1.0.0` → GitHub Release 资产 `complex-analysis-1.0.0.zip`
  （42,712 字节，sha256 `02c2118969fa1e2b8c2cacdfb57ee36457b8782f82e0e64f9db462a8e9ae456d`），
  并写入 `main` 的 `plugins/index.json`。
- 不自算任何数值：近似值、极点坐标、积分值、留数、判断点是否在圆内全部经 Giac。

# 复变函数插件（complex-analysis）

批次 101 新增的官方插件，模块位于 `native/plugin-complex-analysis/`，插件 id `complex-analysis`，
版本 `1.0.0`，插件 API `3`，最低宿主版本 `2.1.2`（`minAppVersion`）。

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
  1. 圆围道优先尝试**留数定理**：Giac `denom(f)` → `solve(denom=0,z)` 找极点 → 判断是否在圆内 →
     `residue(f,z,p)` 求和 → `2*pi*i*ΣRes`；
  2. 其余（或留数定理失败时）走**参数化积分**：在 Giac 内用复合 Simpson（64 段），
     每个节点 `evalf(subst(f(z(t))*z'(t), t, t_k))` 后按 Simpson 权重求和，不调用符号 `integrate`，
     也不用带符号 `k` 的 `sum(subst(...))`（避免 Giac 符号展开卡死）。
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
- 奇点来源：`denom(f)` → `solve(..., z)` 得候选极点，`numer(f)` → `solve(..., z)` 得零点；
  极点类型用 Giac `limit` 判定。
- 每条奇点旁标注数值与类型，页面下方列出图例文本与坐标列表。
- 自定义参数曲线采样：沿 `t` 取 65 个节点，一次性向 Giac 求 `evalf([re(z(t)), im(z(t))], ...)`。
- 使用插件自带 Canvas 视图 `ComplexPlaneView`，不依赖宿主已删的绘图类，也不跨模块引用
  math-tools 的 `PlotView`；E-Ink 主题下白底黑线灰阶，主题色取宿主语义色。

## Giac 能力与限制

- `residue(expr, z, point)` 可用：返回精确表达式（如 `-i/2`、`1/24`、`0`、`1`），
  近似值由 `evalf(residue(...), digits)` 得到。
- 极点/零点：`denom` / `numer` + `solve(..., z)` 只对有理式（多项式分母/分子）可靠；
  超越函数（如 `tan(z)`、`exp(1/z)`、`log(z)`）的分母/奇点可能检测不全或无法用 `solve` 表示。
- 留数定理路径要求 `solve` 能给出全部分母根；若根列表为空、含 `rootof`/未解出符号 `z`，
  自动退回参数化积分或数值 Simpson，不会用不完整极点集硬算。
- 探针实测 Giac 符号 `integrate` 对复值参数被积函数可能长时间不返回，因此插件**不使用符号 integrate**：
  精确结果只来自圆围道的留数定理；线段 / 矩形 / 自定义参数曲线统一用 Giac 内 Simpson 数值求和（64 段），
  页面标注「参数化积分（数值 Simpson 64 段）」。
- 数值积分兜底为固定 64 段复合 Simpson：对被积函数在围道附近变化剧烈、或围道极靠近奇点的情况精度下降，
  可改用更小半径/更平滑围道。
- 围道不能穿过奇点（数值积分会发散；留数定理路径不检测边界上的极点）。
- 自定义参数化 `z(t)` 的 `t` 范围需为实数；绘图只支持 `i` 与 `t` 构成的闭/开曲线采样。
- 虚数单位按 Giac 写法用 `i`，圆周率用 `pi`；输入框会把 `π` 归一成 `pi`、`×÷−` 归一成 `* / -`。

## 构建与打包

```bash
# 仅构建插件 zip（需要 ANDROID_HOME / ANDROID_SDK_ROOT）
gradle -p native :plugin-complex-analysis:packagePluginZip
# 产物：native/plugin-complex-analysis/build/dist/complex-analysis-1.0.0.zip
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

- 本批次只准备插件模块与 CI 产物，**尚未**创建 `plugin-complex-analysis-v1.0.0` tag / Release / `plugins/index.json` 条目
  （计划批次 102 发布）。
- 绘图交互（缩放/平移/点击查看）暂未实现；图为静态自适应视窗。
- 不自算任何数值：近似值、极点坐标、积分值、留数、判断点是否在圆内全部经 Giac。

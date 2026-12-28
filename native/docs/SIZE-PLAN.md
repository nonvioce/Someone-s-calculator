# 体积压缩记录与依赖评估（批次 10）

基线：commit `613f7c0` 的 release APK 在 CI 记录为 **9,352,565 字节**（9.35 MB decimal，余量 647,435）。

## 已实施（每刀实测见 PROGRESS / CI apk-size.txt）

1. **R8 full mode**：`native/gradle.properties` 增加 `android.enableR8.fullMode=true`。
   - 预期 0.3–0.6 MB；风险是更激进的反射面裁剪，靠 174+ JVM 单测 + `symja-audit` 218 函数审计兜底。
2. **资源裁剪**：`defaultConfig.resourceConfigurations += listOf("zh", "en")`；
   `isShrinkResources` 保持开启；删除 `strings.xml` 里 9c 后已无引用的 16 条旧菜单/标题字符串。
   vector 图标与 monochrome 图层保留不动。
3. **jar 元数据清理**：`packaging.resources.excludes` 增加
   `doc/**`、`OSGI-OPT/**`、`colors.txt`、`kotlin-tooling-metadata.json`、`**/*.version`。
   - 已核对旧 release APK：`META-INF/services/*`（4 个 ServiceLoader 描述）、
     `META-INF/nanohttpd/*`、`log4j2.component.properties`、`Log4j-charsets.properties` 均不在排除列表里；
     `Log4j2Plugins.dat` 仍按原规则处理。`*.xsd` 继续 `pickFirsts`，未删。

## 依赖评估（只出方案，不改代码，待老板拍板）

当前依赖：`androidx.appcompat:appcompat:1.7.0` + `com.google.android.material:material:1.12.0`，
按同类 Android 工程经验合计贡献约 **0.9–1.3 MB**（dex + res，随 R8 裁剪浮动）。

可做的替换方案：
- **键面/弹窗全自绘**：批次 10 的 `KeypadView` 已改为纯 Canvas 自绘；下一步把
  `FunctionPaletteDialog`、MCP/历史 `MaterialAlertDialogBuilder` 弹窗、设置页控件改为
  自写 `View`/`Dialog`，去掉 Material 的 `MaterialButton`、`MaterialAlertDialogBuilder`、
  `DynamicColors`。
- **主色板自实现**：去掉 `MaterialColors`/主题 attr 依赖，用一套静态 MD3 语义色板
  （`ColorScheme` 数据类 + E-Ink 覆盖），由 `CalculatorActivity` 注入自绘 View。
- **AppCompat 替换**：5 个 Activity 改继承 `android.app.Activity`，`Theme.AppCompat` 改
  `android:Theme.Material.Light.NoActionBar`；toolbar 目前已是 `MaterialToolbar`/AppCompat
  actionBar，需要各自换成自写顶栏（9c 的 `NavRailView` 已是自绘，可复用）。

预计收益：
- 只去 Material（保留 AppCompat）：约 **0.5–0.8 MB**；
- Material + AppCompat 全去：约 **0.9–1.3 MB**，release 有望压到 **8.1–8.6 MB**。

代价与风险：
- 弹窗/设置页需重写并做无障碍/触摸/键盘焦点回归；`MaterialAlertDialogBuilder` 的返回键、
  焦点圈、E-Ink 配色都要自己实现；
- 动态取色（API 31+ `DynamicColors`）与 Material 3 组件动画丢失，主色板需固定 1–2 套；
- 涉及文件多（5 个 Activity + 4 个自定义控件/弹窗），至少 1 个批次 + 真机目视验收；
- 不碰 Symja / Guava / log4j / nanohttpd 等求值与 MCP 依赖，避免影响 218 函数审计。

结论：本批不切换依赖；等老板确认是否接受“全自绘 + 固定色板”的交互/视觉代价后再开
独立批次（建议先做 Material 弹窗自绘验证，再决定是否移除 AppCompat）。


---

# 批次 17（2026-12-16）：目标 < 5,000,000 字节

## 每刀实测与验证
- 第 1 刀（`b7cd305`）：`org.matheclipse.**` 整包 keep → 按需 keep，仅保留
  `AndroidLoggerFix` 与 `Integrate`（反射入口）；其余由 `FunctionDefinitions$Initializer`
  的静态引用交给 R8 可达性分析；`symja-audit` 改引 `native/app/proguard-rules.pro`，并新增
  `AuditRoot` 入口根（审计侧只额外保留 Symja 类名和 `ExprEvaluator` 方法名，不保留成员）。
  - release APK artifact zip：基线 7,961,843 → 7,251,569 字节（推算 APK ≈ 7,721,000，
    较基线 8,477,617 约 -0.76 MB）；283 JVM 单测绿；审计入口修复后 218 函数 fail=0/218。
- 第 2/3 刀（`dba9d36`）：`packaging.resources.excludes` 清第三方无用资源：Hipparchus
  `new-joe-kuo-6.21201`（仅 `SobolSequenceGenerator` 读取，该类已被 R8 移除）+ `*_fr.utf8`、
  `**/*.aut`、`**/*.xsd`、commons-codec bm、tablesaw、snuggletex、chocosolver 模板、args4j、
  cream 等；保留 `META-INF/services`、log4j/nanohttpd/apfloat/Symja 运行资源。
  - release APK artifact zip：7,251,569 → 6,329,890 字节（推算 APK ≈ 6,739,900，
    artifact 口径累计 -1,631,953）；283 JVM 单测绿；审计 run `49597732824` fail=0/218。
- 审计第二轮修复（`21656c9` / `8459635`）：测试类不经过 ProGuard，保留 Symja 原始类名与
  `ExprEvaluator` 方法名后，审计 218 全绿；此改动只影响审计 harness，不影响 APK。

## 未达标差距
- 最终 release APK ≈ 6,739,900 字节，离 5,000,000 仍差 ≈ 1,739,900 字节。
- 最大剩余块是 `org.matheclipse.core.integrate.rubi`（403 个类、约 3.85 MB class 字节，
  被 `UtilityFunctionCtors` 静态引用，属 Integrate 功能本体，不砍功能不能删）。
- 下一刀建议：① 单独评估 R8 keep 进一步收紧（Jackson 仅用 tree model / log4j / apfloat；
  monkey 风险高，须 218 审计 + 283 测试回归）；② 若老板同意移除 Rubi 规则（Integrate
  退回内置启发式），预计可再省 ~0.9–1.2 MB；③ Material/AppCompat 迁移见下评估。

## 第 4 刀评估（只评估，未改）
按 b48c5fb R8 mapping：`androidx.appcompat` 234 类 + `com.google.android.material` 145 类
（共 379 / 9580 类，约 4%），估算 dex 省 **0.3–0.5 MB**；再叠加 res/arsc 中 AppCompat/
Material 主题、属性与控件资源（对照既有 0.9–1.3 MB 经验估计），合计约 **0.6–1.0 MB**，
需 1 个独立批次 + 真机交互/无障碍/E-Ink 回归。


---

# 批次 88（2026-12-28）：Giac 原生库 ThinLTO，`.so` 12.31 MB → 10.98 MB

基线：v2.1.0-beta.1 的 release APK **15,209,438 字节**，其中 `lib/arm64-v8a/libgiac_jni.so`
**12,311,032 字节**（占 80.9%）。APK 里 `.so` 是**未压缩**条目（AGP 默认 `useLegacyPackaging=false`，
`extractNativeLibs=false`），所以 `.so` 省多少字节、APK 就省多少字节。

## 先解剖，再动手

对已发布 APK 里的 `libgiac_jni.so` 做节区统计（`readelf -SW`）：

| 节区 | 字节 | 占比 |
| --- | --- | --- |
| `.text` | 8,284,680 | 67.3% |
| `.eh_frame` | 1,351,448 | 11.0% |
| `.gcc_except_table` | 1,097,344 | 8.9% |
| `.rodata` | 613,208 | 5.0% |
| `.eh_frame_hdr` | 410,372 | 3.3% |
| `.rela.dyn` | 361,272 | 2.9% |
| `.data.rel.ro` | 162,368 | 1.3% |

结论：代码占三分之二；异常/回溯表合计约 2.86 MB（23%）；`.rodata`（含 Giac 帮助文本）只有 0.61 MB。
所以「删帮助文本 / 删源文件」这类**减功能**的做法收益小、代价大，直接排除，只在链接与优化层面找。

## 实测矩阵（`.github/workflows/giac-size.yml`，run 52299153906）

同一份源码、同一组基础编译参数（`-Oz -fvisibility=hidden -ffunction-sections -fdata-sections`，
链接 `--gc-sections --exclude-libs,ALL --icf=safe`），只改链接/优化选项：

| 变体 | `.so` 字节 | 相对基线 | `.text` | `.eh_frame` |
| --- | --- | --- | --- | --- |
| base（现状） | 12,311,032 | — | 8,284,680 | 1,351,448 |
| base + `--icf=all` | 11,492,824 | -818,208 | 7,974,184 | 982,088 |
| base + `-z noseparate-code` | 12,311,032 | 0 | 8,284,680 | 1,351,448 |
| base + `--no-eh-frame-hdr` | 11,900,472 | -410,560 | 8,284,672 | 1,351,448 |
| **base + `-flto=thin`（采用）** | **10,984,752** | **-1,326,280** | 7,476,840 | 1,007,096 |
| lto + `--icf=all` | 10,966,992 | -1,344,040 | 7,468,904 | 999,556 |
| lto + `--no-eh-frame-hdr` | 10,677,712 | -1,633,320 | 7,476,800 | 1,007,096 |

采用 **ThinLTO**（编译与链接都加 `-flto=thin`，`native/scripts/build_giac_android.sh`）：

- 单这一项 **-1,326,280 字节（-10.8%）**；LTO 之后 `--icf=all` 只再省 17,788 字节，
  不值得为它承担「合并地址被取用的同名函数 → 函数指针身份变化」的语义风险，`--icf=safe` 保持不变。
- `--no-eh-frame-hdr` 还能再省 0.41 MB，但它删掉的是 libunwind 的 FDE 二分查找表，
  异常栈回溯有失效风险，**不采用**。
- `-z noseparate-code` 实测 0 收益。
- 附带好处：bitcode 编译 50 s + LTO 链接 62 s，比原来「逐文件 -Oz 全量 codegen + 链接」更快，
  CI 的 Giac 步骤反而变短。

## 功能不变怎么保证

arm64 库在 CI 上跑不了功能测试，所以用**宿主 x86_64 库 + 同一组参数**做对照实验
（`.github/workflows/giac-verify.yml` + `giac-verify.sh` + `giac-probe.sh`，run **52306876336**）：

- 控制组：`g++ -Oz`（无 LTO）→ `libgiac_jni.so` **15,378,264 字节**
- 实验组：`g++ -Oz -flto=auto`（开 LTO）→ **13,972,440 字节**（-9.1%，与 arm64 的 -10.8% 同量级）
- 两组各用 JNI 探针（`System.load` 直接加载刚构建的 `.so`，不经 Gradle / 不需要 Dart golden）
  跑 **74 行输出**：48 条求值（factor / expand / simplify / diff / 不定积分与定积分 / solve 方程组 /
  limit / sum / product / series / taylor / det / inv / 向量运算 / gcd / isprime / nextprime /
  binomial / perm / sqrt / surd / log / exp / tan / floor / mod / quo / ifactor / 复数实部虚部模共轭 /
  normal / partfrac / lcm / sign / max / min / round / trunc）、5 条 30 位 `evalf`、3 条 `gen2tex`、
  以及会话语义（`a := 42`、`f(x) := x^2`、`variables` 列表、`purge`、`nativeReset`）。
- **两组输出逐行 diff 为空（完全一致）**，即 LTO 没有改变任何一条 Giac 结果。

镜像里没有 `ld.lld`，clang 的 ThinLTO 链接不可靠，所以两组统一用 g++（只差 LTO 一个变量），归因干净；
arm64 侧用的是 NDK clang 的 `-flto=thin`，两者是不同的 LTO 实现，这是本验证的**已知局限**。

**仍存在的缺口**：x86_64 的 LTO 只能证明「LTO 流程本身没把 Giac 算错」，不能替代 arm64 真机冒烟。
正式版（2.1.0）之前建议在真机上跑一遍 `native/docs/FUNCTION-AUDIT.md` 的核心函数。

## 为什么不压 APK 里的 `.so`

`extractNativeLibs=false` 时 `.so` 在 APK 里不压缩、页对齐，安装后直接从 APK 映射，
**下载体积 = 安装体积**。改成压缩（`packaging.jniLibs.useLegacyPackaging = true`）能让 APK 下载小 6–7 MB，
但安装时要把 11 MB 的 `.so` 解压到 `/data/app`，设备占用反而多一份——属于「数字好看、实际更占地方」，
本批不做。要不要换由老板拍板。

## 批次 89：改为压缩 APK 内的 `.so`（`useLegacyPackaging = true`）

上一节是批次 88 的取舍；批次 89 按维护者决定**改为压缩**，上一节的结论作废：

- `native/app/build.gradle.kts` 新增 `packaging { jniLibs { useLegacyPackaging = true } }`。
- 收益：APK 下载体积变小（约 11 MB 的 `.so` 走 deflate 压缩）。
- 代价：安装时把 `.so` 解压到 `/data/app`，装机占用比不压缩多一份；同时放弃 Android 11+ 的
  「不压缩直接 mmap」，首次启动多一次解压。
- 运行时行为不变：仍是同一个 `libgiac_jni.so`，只是打包方式不同。

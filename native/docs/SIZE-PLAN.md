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

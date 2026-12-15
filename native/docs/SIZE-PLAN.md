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

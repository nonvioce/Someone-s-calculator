# 原生重写 · 架构与体积方案（批次 0）

> 基线：`rewrite/android-native`，从 main `296912b`（v1.2.0-beta.10）开出。
> 本文件只描述**方案**；可执行证据见 `PARITY.md` 与 CI run。
> 许可证声明：参考工程 Calculator-You（GPL-3.0）、qalculate-android（GPL-2.0）**只读结构与交互**，
> 未复制其源码 / XML / drawable / 字符串资源。HiPER 为反编译产物，同样只提取结构。

## 1. 框架选型：View + XML（不是 Compose）

| 维度 | View + XML + MDC | Jetpack Compose M3 |
|---|---|---|
| 额外 dex（估算） | 0.9–1.4 MB | +2.5–3.5 MB（R8 后） |
| 参考工程 | Calculator-You（Kotlin + View/XML，MD3 角色齐全） | qalculate-android（Compose M3） |
| 键位布局控制 | GridLayout / LinearLayout 权重，逐键控制到 dp | 同样可控，但组合层更多类 |
| 动态取色 | `DynamicColors.applyToActivitiesIfAvailable` | `dynamicLightColorScheme` |
| 风险 | 自绘排版要自己写 Canvas | 体积与首次冷启动更高 |

**结论：View + XML + Material Components 1.12（MD3 主题）。**

理由按优先级：
1. 老板的硬指标是「极致裁剪体积」，目标 ≤12 MB、力争 ≤9 MB。体积大头是 Symja（beta.10 实测 R8 后 dex 6.09 MB），
   Compose 再叠 2.5–3.5 MB 会把余量吃光。
2. Calculator-You 证明 **MD3 角色 + 可切换主题**完全可以在 View/XML 里落地；知识库 `android-ui-rules.md`
   的「官方组件优先」是组件层规则，不是框架强制。
3. MD3 知识库 `AI-INSTRUCTIONS.md` 的「Prefer Compose」是默认偏好；与「体积」硬约束冲突时，
   按知识库自己的判定顺序（可用性 > 无障碍 > 一致性 > 表现力 > 个人偏好）以及老板的显式要求取 View。
4. ⚠️ 需老板确认：若坚持 Compose，预算上限仍是 12 MB，但目标值要改成 ≤12 MB，且首次冷启动预计 +100–200 ms。

## 2. TeX 渲染三选一

| 方案 | 额外体积（估算） | 首屏 | 可维护性 | 结论 |
|---|---|---|---|---|
| jlatexmath（JVM 库） | dex 0.8–1.2 MB | <50 ms | 中 | **否决**：依赖 `java.awt.Graphics2D/Color/Font`，Android 无 AWT，需移植层，收益不抵风险 |
| MathJax / KaTeX in WebView | assets 0.3–1.5 MB + WebView 进程 | 300–800 ms（首次） | 低（JS 桥、生命周期、离线资源） | **否决**：首屏与内存不划算，WebView 在部分定制 ROM 上不可用 |
| 自绘 Canvas（移植 `lib/math_layout.dart`） | 0 依赖 | <16 ms | 高（已有 790 行实现可逐条对照） | **推荐** |

**推荐：自绘 Canvas。** 现有 Flutter 版 `math_layout.dart` 的度量模型（width / ascent / descent + 基线对齐）
可以直接 1:1 移植到 Kotlin `Canvas`，没有第三方许可证与体积负担；失败时退回纯文本（与 main 的
`onErrorFallback` 口径一致）。

批次 0 的结果区直接用 `TextView`（纯文本、横向滚动）；`MathRenderer` 接口与自绘实现一起排到批次 1
（见 `BATCH-PLAN.md`），这样接口形状由真实排版需求决定，而不是先造一个空壳。

## 3. 模块划分与目录

```
native/                         # 独立 Gradle 工程，不动 main 的 Flutter 路径
  settings.gradle.kts
  build.gradle.kts
  gradle.properties
  app/
    build.gradle.kts            # applicationId=com.nonvioce.cal, versionCode=2000+build
    proguard-rules.pro          # 原样继承 main 的 Symja/Jackson/Guava/log4j keep
    src/main/
      AndroidManifest.xml
      java/com/nonvioce/cal/
        CalApplication.kt       # AndroidLoggerFix + DynamicColors
        CalculatorActivity.kt   # 主计算页（输入 / 结果 / 键位 / 菜单）
        SymjaEngine.kt          # 单线程串行求值，Symja 直连（无 MethodChannel）
        keypad/CalcKeypad.kt    # 键位定义（纯 Kotlin，可 JVM 单测）
        keypad/KeypadView.kt    # 键面渲染 + 点击/长按/shift
        parity/                 # Dart 逻辑的 Kotlin 对照实现（golden 断言用）
      res/values/{strings,themes}.xml
      res/layout/activity_calculator.xml
    src/test/java/com/nonvioce/cal/parity/ParityGoldenTest.kt
  docs/
parity/                         # 纯 Dart 包，直接引用 ../../lib/*.dart（唯一实现源）
  pubspec.yaml
  bin/generate_golden.dart
.github/workflows/native-ci.yml # 新增；main 的 Flutter workflow 不动
```

**为什么 `parity/` 不复制 Dart 源码**：它用相对导入 `../../lib/expr_parse.dart`，仓库里只有一份实现；
Dart 侧生成 golden，Kotlin 侧读同一份 JSON 断言，避免"两边各写一份再对不上"。

## 4. 体积预算（arm64 release，压缩后 APK）

| 分项 | 估算 | 依据 |
|---|---:|---|
| Symja + apfloat + log4j + Jackson + Guava 的 dex | 5.8–6.6 MB | beta.10 R8 后实测 dex 合计 6.09 MB |
| Kotlin stdlib + 本工程代码 | 0.6–0.9 MB | 无 Compose / 无协程 / 无 chart 库 |
| Material Components + AppCompat + core | 0.9–1.3 MB | MDC 1.12 + appcompat 1.7 + core-ktx |
| res / manifest / META-INF | 0.2–0.3 MB | 仅 launcher 与主题，无大图 |
| native `.so` | 0 MB | 无 NDK；去掉 `libflutter.so` 11.20 MB、`libapp.so` 6.13 MB |
| **合计** | **7.5–9.1 MB** | 目标 ≤9 MB；硬上限 12 MB |

Debug APK 会更大（不跑 R8），CI 先以 debug 产物验证可编译 / 可测；release 体积以启用 R8 的 run 为准。

Dart 依赖替代：

| Flutter | 原生替代 | 说明 |
|---|---|---|
| `flutter_math_fork` | 自绘 Canvas（批次 1） | 批次 0 纯文本结果 |
| `provider` | `LiveData` + `SharedPreferences` | 不引协程/Compose |
| `path_provider` | `Context.getFilesDir()` | 会话存档批次 1 |
| `fl_chart` | 自绘 Canvas | 工具图表批次 2/4 |
| `meta` | 无 | Kotlin 不需要 |

## 5. 键位与视觉：来源 → 学到什么 → 对应 MD3 角色

| 来源 | 学什么 | 落到哪里 |
|---|---|---|
| HiPER | 8 行 × 5 列分区：大运算符 / 三角函数 / 变量 / 数字与括号 / 四则 / 清除与提交；shift 第二层；结果区在上、键面在下 | `CalcKeypad.kt` 的行列与 `KeypadView` 的上下比例 |
| qalculate-android | 按键按**角色**取色：数字 `surfaceContainerHigh`、运算符 `surfaceContainerHighest`、系统 `secondaryContainer`；圆角 6dp；长按/滑选交互 | 角色映射与 6/12dp 圆角；长按排批次 1 |
| Calculator-You | 右侧运算符列、ViewPager2 键面分页、每主题一整套 MD3 角色 | 本批不做分页；主题走动态取色 + baseline 兜底 |
| MD3 知识库 | 触控 ≥48dp、字号只从字阶取、圆角只从档位取、浅/深色必备、dynamic color 必须有 fallback | `themes.xml` + 键高按权重保证 ≥48dp |

冲突裁决：**MD3 规范 > 参考工程落地 > HiPER 视觉**。
例：HiPER 自绘键的圆角是像素级自定义值 → 取 MD3 的 12dp（medium）；HiPER 深色底 → 走 `Theme.Material3.DayNight`。

## 6. 已知偏离（批次 0 明确不装作已完成）

1. 表达式输入暂用 `EditText` + 键位插入，**不是** main 的结构化 2D 编辑器（分式/幂/大运算符的竖排）。
   批次 1 移植 `ExprDoc` + `math_layout`。
2. 结果只显示纯文本；TeX 字段已从 Symja `TeXFormFactory` 取到但未渲染。
3. E-Ink 覆盖键面 / 结果区 / 窗口底色；Toolbar 与弹窗的完整灰阶排批次 1。
4. 函数面板是常用函数子集，不是 200+ 全量检索。

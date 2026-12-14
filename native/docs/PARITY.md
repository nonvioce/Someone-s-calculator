# 一致性（parity）基建

目标：把「与 Dart 版本结果一致」从口头承诺变成**可执行断言**。

## 唯一实现源

| 模块 | Dart 源 | 说明 |
|---|---|---|
| 表达式树 + 序列化 | `lib/expr_node.dart` | 只依赖 `package:meta`，Flutter-free |
| 文本 → 树 | `lib/expr_parse.dart` | 只依赖 `expr_node.dart` |
| 解规则识别 + TeX | `lib/solution_rules.dart` | 零 import，纯函数 |

`parity/` 是独立纯 Dart 包，**通过相对导入 `../../lib/*.dart` 直接引用它们**，不复制、不改写。
因此仓库里只有一份实现；Dart 侧改了什么，golden 下一次生成就会反映出来。

## 数据流

```
lib/expr_node.dart ─┐
lib/expr_parse.dart ├─→ parity/bin/generate_golden.dart ─→ parity/build/golden.json
lib/solution_rules.dart ─┘                                        │
                                                                  ▼
                                      native/app/src/test/.../ParityGoldenTest.kt
                                      （Kotlin 侧同一套规则的对照实现）
```

CI 顺序（`.github/workflows/native-ci.yml`）：
1. `cd parity && dart pub get && dart run bin/generate_golden.dart`
2. `gradle -p native :app:testDebugUnitTest`（`-Dparity.golden` 指向刚生成的文件）
3. `gradle -p native :app:assembleDebug` → 上传 APK

## golden JSON 结构

```json
{
  "version": 1,
  "parse": [
    {"input": "2x+1", "ok": true, "symja": "2x+1", "kinds": ["Seq","Lit","Lit","Lit"]},
    {"input": "2@3",  "ok": false, "position": 1, "message": "..."}
  ],
  "solutions": [
    {"input": "{{x->-1},{x->1}}",
     "parsed": [{"index":1,"assigns":[["x","-1"]]}, ...],
     "plain": ["x_1 = -1", "x_2 = 1"],
     "tex":   ["x_{1}=-1", "x_{2}=1"]}
  ],
  "valueTex": [{"input": "Sqrt[2]", "tex": "\\sqrt{2}"}]
}
```

`kinds` 是前序遍历的结构快照（`Seq` + 节点类型），用来防止「序列化文本碰巧一样、树其实不同」。

## 当前覆盖

| 能力 | Dart 源 | Kotlin 对照 | golden 用例 | 状态 |
|---|---|---|---|---|
| 解析 + 往返序列化 | `expr_parse.dart` / `expr_node.dart` | `parity/SymjaParser.kt` / `ExprAst.kt` | 35 条（含 4 条错误位置） | ✅ 已进 golden |
| 解规则识别 | `solution_rules.dart` | `parity/SolutionRules.kt` | 17 条（含拒绝用例） | ✅ 已进 golden |
| 解的行文本 / TeX | `solution_rules.dart` | 同左 | 每组的 `plain` / `tex` | ✅ 已进 golden |
| 右值 → TeX | `solution_rules.dart#symjaValueToTex` | 同左 | 14 条 | ✅ 已进 golden |
| 表达式 → TeX（2D 排版） | `math_layout.dart` / `expr_editor.dart` | 批次 1 自绘 Canvas | — | ⏳ 批次 1 |
| 键位层级 / E-Ink 颜色 | `calculator_page.dart` | `KeypadView`（Android 依赖） | 结构用 `CalcKeypadTest`；颜色需 instrumentation | ⏳ 部分 |
| 工具页纯计算 | `lib/tools/*.dart` | 批次 2/3 | — | ⏳ 后续 |

## 现有 Dart 测试的复用

现有 `test/*.dart` 共 24 个文件、约 4989 行，是期望值来源。本批已逐条对照登记：

| Dart 测试 | 已覆盖到 golden | 未覆盖 / 后续 |
|---|---|---|
| `expr_parse_test.dart` | 基本往返、函数、矩阵、幂/分式、括号、空槽、大运算符 | 错误消息全文（只比位置） |
| `expr_node_test.dart` | 序列化的乘号连接、括号分组、大运算符还原 | 编辑操作（插入/退格/光标）批次 1 |
| `solution_rules_test.dart` | 多解/单解/方程组/空解/拒绝形状、plain、tex | 变量计数/下标的独立用例（已间接覆盖） |
| `keypad_tiers_test.dart` | 结构（8×5、四层角色、唯一 accent） | 颜色角色需 Android instrumentation |
| `eink_keypad_test.dart` | — | 批次 1 的 instrumentation |
| `math_layout_test.dart` | — | 批次 1 自绘排版 |

## 工具页纯计算逻辑的抽取方案

现状：部分统计逻辑混在 Widget 文件里（如 `statistical_charts.dart`、`histogram_chart.dart`）。
后续做法：
1. 在 `lib/tools/` 下把纯函数抽到 `*_core.dart`（不 import Flutter）；
2. `parity/bin/generate_golden.dart` 增加 `tools` 段，直接调用这些 core 函数；
3. Kotlin 侧按工具逐个实现并断言；
4. Widget 只保留渲染，不再持有计算。

本批不抽完，但目录与断言方式已经定死，后续批次按同一模式加。

## 证据

- Dart golden：CI artifact `dart-golden-<sha>/golden.json`
- Kotlin 断言：CI 的 `testDebugUnitTest` 报告（artifact `native-report-<sha>`）
- APK：artifact `native-debug-apk-<sha>`
- 最近一次 run：`49269565148`（`792e4fd`），`testDebugUnitTest` 9 个用例全部 PASSED：
  `ParityGoldenTest` 4 个（parse 35 / solutions 17 / valueTex 14 逐条断言）+ `CalcKeypadTest` 5 个；
  golden 由同一 run 的 Dart 侧现场生成，Kotlin 侧没有 `@Ignore`/`assume` 跳过。

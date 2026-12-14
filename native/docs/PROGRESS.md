# 批次 1 进度（结构化编辑 / 自绘 TeX / 触控 / E-Ink / 会话存档）

> 每 10–15 分钟追加一段。到点被杀时，下一轮从这里接。

## 2026-12-14 · 第 1 段（起点 cf9c0da）

### 已完成
- `parity/ExprDoc.kt`：`lib/expr_node.dart` 的 Kotlin 对照实现（纯逻辑、无 Android 依赖）。
  - 槽路径光标（SlotPath / SlotStep）、同一槽判定、插入/幂/分式/括号/花括号/函数模板/大运算符、
    左右移动（深度优先枚举）、三级退格规则、选区/剪切/粘贴、上下限半成品检查、Symja 序列化
    （复用 `SymjaSerializer`，不复制第二份序列化逻辑）。
- `parity/bin/generate_golden.dart`：新增 `exprDoc`（操作脚本 + 每步快照）与 `slotPath`，
  golden 版本升到 2。用例从 `test/expr_node_test.dart` 逐条搬，共 62 个场景。
- `ExprDocGoldenTest.kt`：重放同一份脚本，逐步断言 symja / 光标 / 选区 / `incompleteBoundsError`
  / `sameSlotAs`。`ParityGoldenTest.goldenIsVersioned` 同步改为 version 2。

### 下一步
1. 等 CI 结果修绿（本地没有 dart/gradle，只能靠 CI）。
2. `ui/EditView.kt`：Canvas 渲染 + 命中测试 + 长按连删 + 拖动选择。
3. `ui/MathLayout.kt`：结果区自绘 TeX（吃 Symja `TeXFormFactory` 输出，失败退回纯文本）。
4. `SessionStore.kt` + golden；E-Ink 覆盖弹窗/工具栏/输入区/结果区。

### 已知坑
- `ExprDoc` 的 `Seq.children` 是 `MutableList<Node>`，Kotlin 泛型不变，构造时显式写
  `mutableListOf<Node>(...)`，否则 `MutableList<Lit>` 编不过。
- CI 只把 `PARITY_GOLDEN` 环境变量传给 Gradle（`build.gradle.kts` 里转成 system property）；
  `ParityGoldenTest` 读的是 `parity.golden`。
- 本机无 Android SDK / 无设备：不许声称装机验证，证据只认 GitHub Actions run。

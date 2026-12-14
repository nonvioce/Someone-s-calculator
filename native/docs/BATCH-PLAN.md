# 分批计划与验收口径

> 原则：每批都必须有**可执行验收**（CI run / 单测 / golden 断言），不接受"目视确认"。
> 19 个工具全部保留，不删功能；求值内核不换。

| 批次 | 范围 | 依赖 | 验收口径 |
|---|---|---|---|
| **0（本批）** | Gradle 骨架、主计算页（输入/结果/键位/Shift/E-Ink 基础）、Symja 直连、parity 基建、native CI | 无 | `native-ci.yml` 绿色；`ParityGoldenTest` 全绿；debug APK artifact 可下载；`applicationId`/versionCode 规则校验 |
| 1 | 结构化 2D 编辑器（移植 `ExprDoc` + `math_layout`）、自绘 TeX 渲染、会话存档、精确/近似完整语义、E-Ink 全量灰阶 | 0 | 现有 `expr_node_test`/`expr_parse_test`/`keypad_tiers_test`/`eink_keypad_test` 的用例在 Kotlin 侧逐条有对应断言；长结果横/纵滚动不缩字号 |
| 2 | 统计与分布 7 个：`histogram`、`regression`、`chi_square`、`mixed_variance`、`statistical_charts`、`binomial_distribution`、`hypergeometric_distribution` | 1 | 每个工具的纯计算函数抽成 flutter-free 模块进 golden；图表用自绘 Canvas；与 Dart 版同输入同输出 |
| 3 | 数值与几何 8 个：`bisection_method`、`vector_normal`、`convolution_calculator`、`circle_equation`、`symmetry`、`cycle_coloring`、`group_allocation`、`cuo_wei_xiang_jian` | 1 | 同上；每个工具至少 3 组边界用例进 golden |
| 4 | 绘图：`function_plotter`、`parametric_plotter`、`curve_plot` 核心 | 1 | 采样走 Symja `Table`，断点 NaN 处理与 Dart 一致；坐标轴/手势回归用例 |
| 5 | 控制台页、函数面板全量、`session_store` | 1 | `console_commands`/`console_autocomplete`/`console_n_args` 用例对齐；存档跨进程恢复 |
| 6 | 设置 / 关于 / 更新检查（GitHub Release API） | 5 | 断网、限流、无更新、有更新四态；版本号与 `versionName` 一致；不自动检查 |
| 7 | MCP server（nanohttpd + 前台服务） | 5 | JSON-RPC 契约用例；进程被杀/后台保活；端口冲突与非法端口 |
| 8 | R8 细粒度收缩 + 218 函数审计 + 签名发布 + 体积复核 | 0–7 | `symja-audit` 218 函数全绿；release APK ≤9 MB（硬上限 12 MB）；覆盖安装 beta.10 成功 |

## 每批的"完成"定义

1. 代码在 `rewrite/android-native` 上；
2. `native-ci.yml` 绿色（编译 + 单测 + APK artifact）；
3. 新增/变更的纯逻辑进 `parity` golden，Kotlin 侧断言通过；
4. 报告里写清楚**未做**与**偏离**，不把候选完成写成最终裁决。

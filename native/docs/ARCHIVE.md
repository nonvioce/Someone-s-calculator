# Symja 后端归档（2026-12-24）

旧 Symja 后端已于 **2026-12-24** 归档，主线切换为 `native/` 下的 **Giac 引擎**
（Giac 1.2.4 JNI + 插件系统，宿主版本从 `2.0.0-beta.6` 起提供插件 API 2）。

- 归档标记：tag / branch **`archive/symja-1.2.5`**（annotated tag，指向 `main` 合入前的收尾提交 `538e473`）
- 最后版本：**1.2.5** / versionCode **2028**（tag `v1.2.5`，提交 `cc9ccc5`）
- 旧的 `engine/symengine` 分支同样是死路：保留不删，但不再维护、不再合并
- 已弃用的 Flutter 工程（`lib/`、`android/` 等）仅作为 parity golden 的来源保留，不再打包

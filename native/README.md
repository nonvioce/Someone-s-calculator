# native/ —— Flutter → 纯 Android 原生重写

分支：`engine/giac`（Android native + Giac 1.2.4 JNI）。本目录是独立的 Gradle 工程，**不影响**仓库根已弃用的 Flutter 工程（`lib/` 仅作 parity golden 源保留）。

## 快速开始

前置：JDK 17、Android SDK（platform 36 + build-tools 35）、Gradle 9.5、Dart ≥3.13.5。

```bash
# 1) 生成 Dart golden（唯一实现源在 ../../lib）
cd parity
dart pub get
dart run bin/generate_golden.dart

# 2) 编译 + 单测 + debug APK
cd ..
gradle -p native :app:testDebugUnitTest :app:assembleDebug
# 产物：native/app/build/outputs/apk/debug/app-debug.apk
```

本 NAS 上没有 JDK / Android SDK，**不能本地构建**；以上命令在 GitHub Actions 的
`Native (Android) CI` 里执行，唯一验收证据是 CI run 与单测报告。

## 目录

- `app/` —— 应用模块（`applicationId=com.nonvioce.cal`，`versionCode=2000+build`）
- `app/src/main/java/com/nonvioce/cal/`
  - `CalculatorActivity.kt` —— 主计算页
  - `SymjaEngine.kt` / `engine/GiacCore.kt` —— Giac 引擎门面 + JNI（1.2.4，单线程串行）
  - `keypad/` —— 键位定义与键面渲染
  - `parity/` —— Dart 逻辑的 Kotlin 对照实现
- `docs/` —— 架构、一致性、批次计划、风险；插件开发见 `docs/PLUGIN-API.md`；函数逐一实测报告见 `docs/FUNCTION-AUDIT.md`
- `parity/`（仓库根）—— 纯 Dart golden 生成器

## 版本身份

- `applicationId`：`com.nonvioce.cal`（释放变体）
- `versionName`：`2.1.0-beta.2`（当前预发布；正式版为 `2.0.3`，与 tag 一致，不再带 `-native.*` 后缀）
- `versionCode`：`2000 + build`；本批 build=41 → **2041**（1.2.5 是 2028）
- Flutter 版止于 `flutter-final-1.2.0-beta.10`，已弃用；后续发布为 `native/` 原生实现
- 签名：`native/key.properties`（CI 从 Secrets 还原；本地缺失时 release 退回 debug 签名）

## CI 交接包（没有 GitHub token 也能取）

`Native (Android) CI` 成功后，会把可安装的 debug APK、`badging.txt`、`apk-size.txt` 和
`README.txt`（commit / 构建时间 / 大小）force-push 到固定分支 `native-apk`：

```bash
git fetch origin native-apk
git show origin/native-apk:README.txt
git show origin/native-apk:apk-size.txt
# 取包（orphan 分支，只有这四样）
git worktree add /opt/data/cache/scratch/native-apk origin/native-apk
adb install -r /opt/data/cache/scratch/native-apk/app-debug.apk
```

该分支是**私有交接通道**，不是 Release、没有 tag，不参与 App 内更新检查——避免把
原生包推送给 beta 用户。失败时仍走 `native-failure-<run>` 日志分支。

## 许可证

未复制 Calculator-You（GPL-3.0）、qalculate-android（GPL-2.0）或 HiPER 反编译产物的
代码/XML/drawable/字符串资源。仅阅读其结构与交互，按 MD3 规范自行实现。

# 提交到 F-Droid 官方仓库

本目录是**提交模板**，不是 F-Droid 的仓库本身。仓库里已经准备好：

| 文件 | 用途 |
| --- | --- |
| `com.nonvioce.cal.yml` | metadata（放进 fdroiddata 的 `metadata/`） |
| `srclibs/giac.yml` | Giac 源码 srclib（放进 fdroiddata 的 `srclibs/`） |

配套的仓库内改动：

- `fdroid` flavor（`native/app/build.gradle.kts`）：不含插件、不含自更新。
- `native/scripts/giac_common.sh`：`GIAC_OFFLINE=1` + `GIAC_SRC_DIR` 时跳过 tarball 下载与 sha256 校验
  （F-Droid 构建机离线，源码由 srclib 提供）。
- `native/gradle/wrapper/gradle-wrapper.properties`：声明 Gradle 版本（9.5.0）。
  没有提交 `gradlew` / `gradle-wrapper.jar`——F-Droid 会用自己的 `gradlew-fdroid` 替换。

## 提交步骤

```bash
# 1. fork 并克隆 fdroiddata
git clone https://gitlab.com/fdroid/fdroiddata.git
cd fdroiddata

# 2. 放入两个文件
cp <本仓库>/fdroid/com.nonvioce.cal.yml metadata/com.nonvioce.cal.yml
cp <本仓库>/fdroid/srclibs/giac.yml srclibs/giac.yml

# 3. 本地验证（需要 fdroidserver + Android SDK/NDK + JDK）
fdroid lint com.nonvioce.cal
fdroid build -v -l com.nonvioce.cal

# 4. 提交并开 merge request
git checkout -b add-com.nonvioce.cal
git add metadata/com.nonvioce.cal.yml srclibs/giac.yml
git commit -m "New app: Someone's Calculator"
git push origin add-com.nonvioce.cal
```

## 已知阻碍（提交前必须解决或与审查者确认）

1. **预编译的 GMP / MPFR 静态库**：`native/scripts/build_giac_android.sh` 链接的是 Giac 上游仓库自带的
   `src/jni/prebuilt/android/aarch64/libgmp.a` 与 `libmpfr.a`。F-Droid 的 Inclusion Policy 要求
   二进制依赖「来自源码编译或 Debian」，这两个 `.a` 很可能不被接受。
   可选做法：配方里改用上游 `src/jni/prebuilt/android_prebuilts.sh` 从 GMP/MPFR 源码交叉编译
   （需要再声明两个 srclib），或与审查者确认是否可接受上游预编译产物。

2. **配方未经本地验证**：仓库里没有 JDK / Android SDK / fdroidserver，`fdroid lint` 与 `fdroid build`
   都没跑过。Gradle 版本、NDK 版本、`srclib` 路径、`prebuild` 环境变量都只是按脚本现状推导的。

3. **Gradle wrapper 不完整**：只有 `gradle-wrapper.properties`，没有 `gradlew` 与 `gradle-wrapper.jar`。
   F-Droid 会用 `gradlew-fdroid` 替换，但这条路径需要 `fdroid lint` 实际验证。

4. **versionCode 无法自动推导**：`versionCode = 2000 + buildNumber`，tag 里没有这个数，
   所以 `AutoUpdateMode: None`，每次发版要手工补一条 `Builds` 记录。

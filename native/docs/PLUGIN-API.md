# 插件开发文档（PLUGIN-API）

面向想给「计算器」写扩展的高级用户 / 插件作者。本文按仓库当前实现（`native/`，批次 87）编写，
所有行为以源码为准：`plugin-api/`、`app/.../plugin/`、`plugin-math-tools/`、`plugin-eink-theme/`、
`plugin-mcp-server/`、`plugin-complex-analysis/`。

---

## 1. 概览

- 插件是一个 **zip 包**，根目录只需两个文件：
  - `manifest.json`：插件元数据与入口类名；
  - `classes.dex`：用 Android `d8` 编译出的 dex（含入口类与全部依赖类）。
- 宿主 App **默认不带任何插件**；用户在「插件管理」页从 **GitHub 官方插件库** 按需安装。
- 官方插件库 = 主仓库 `main` 分支的 **`plugins/index.json`** + GitHub Release 上的 zip 资产 + `sha256` 校验。
  索引中的 `url` 指向 Release 资产（如
  `https://github.com/nonvioce/Someone-s-calculator/releases/download/plugin-math-tools-v1.1.0/math-tools-1.1.0.zip`）。
- 示例插件：
  - `:plugin-math-tools`（「高中数学工具」，id=`math-tools`，17 个工具页），可直接当模板；
    宿主 App 本体与内置控制台**不含绘图代码与 `plot` 命令**；绘图（函数图像/参数方程）
    只由插件自带的 `mathplugin/{PlotCore,PlotSampler,PlotView,CurveSmoothing}.kt` 提供，
    采样通过 `PluginHost.evaluate` 走宿主 Giac `evalf`。
  - `:plugin-eink-theme`（「E-Ink 主题」，id=`eink-theme`，API 3）：**E-Ink 主题已移出 App 本体**，
    作为主题插件通过 `PluginHost.registerTheme` 注册。宿主内置主题只剩「默认（浅色 MD3）/ 樱花」；
    旧存档里的 `eInk=true` / `"eink"` 在安装了本插件后自动迁移为 `plugin:eink-theme:eink`，
    未安装时回落默认主题。
  - `:plugin-mcp-server`（「MCP 服务器」，id=`mcp-server`，API 3，批次 87）：**纯插件、不改宿主**——在
    插件工具页启停本地 HTTP 服务（MCP Streamable HTTP，默认端口 8734，`POST /mcp`），通过
    `PluginHost.evaluate` 暴露 6 个只读 / 求值工具（`evaluate` / `differentiate` / `integrate` /
    `solve` / `simplify` / `numeric`，Giac 语法）与 `history://recent` 资源；不提供会话变量、
    LaTeX 工具与前台保活（宿主插件 API 3 尚未暴露这些能力）。
  - `:plugin-complex-analysis`（「复变函数」，id=`complex-analysis`，API 3，批次 101/102）：注册 3 个工具页
    `complex-integral`（复积分）/ `complex-residue`（留数）/ `complex-plane`（围道与奇点分布图）；
    计算全部拼成 Giac 表达式经 `PluginHost.evaluate`（`residue` / `limit` / `denom` / `numer` /
    `solve` / `subst` / `evalf`），围道绘图用插件自带 `Canvas` 视图，不依赖宿主绘图类。详见
    `native/docs/PLUGIN-COMPLEX-ANALYSIS.md`。

---

## 2. API 参考

### 2.1 `:plugin-api` 模块

位置：`native/plugin-api/`，包名 `com.nonvioce.cal.plugin`，只有接口/数据类（`PluginApi.kt`）。

插件模块用 **`compileOnly(project(":plugin-api"))`** 依赖——编译期有类型可校验，
运行期 **不要** 把 `plugin-api` 的类打进插件 dex（宿主类加载器提供）。

```kotlin
dependencies {
    compileOnly(project(":plugin-api"))
}
```

### 2.2 `PluginEntry`

```kotlin
interface PluginEntry {
    fun onCreate(host: PluginHost)
}
```

- 入口类必须 **实现 `PluginEntry`** 且提供 **public 无参构造函数**；
- 入口类名由 `manifest.json` 的 `entry` 指定（全限定名，如
  `com.nonvioce.cal.mathplugin.MathToolsPlugin`）；
- 宿主加载时 `Class.forName(entry, true, loader)` → 校验 `isAssignableFrom(PluginEntry)` →
  `newInstance()` → `onCreate(host)`；`onCreate` 里抛出的任何异常都会导致加载失败并记录错误，
  不会拖垮宿主。

### 2.3 `PluginHost`

```kotlin
interface PluginHost {
    val context: Context

    fun registerToolPage(
        id: String,
        name: String,
        description: String,
        factory: (Context) -> View,
    )

    fun registerConsoleCommand(
        name: String,
        help: String,
        handler: (String) -> String,
    )

    /** 同步阻塞求值，禁止在主线程调用。 */
    fun evaluate(expr: String): String

    /**
     * 批次 79（API 2）：创建公式渲染 View（宿主 TexView 排版，不缩字号，超宽横向滚动；
     * TeX 解析失败退回 [plainText]）。[fontSizeSp] 为基准字号（sp）。
     */
    fun createFormulaView(
        context: Context,
        tex: String,
        plainText: String,
        fontSizeSp: Float,
    ): View

    /** 宿主设置里的近似小数位数（0..15，默认 10）。 */
    fun approxDigits(): Int

    /** 宿主当前是否灰阶 / E-Ink 风格主题（生效插件主题 palette.monochrome = true）。 */
    fun isEInk(): Boolean

    /** 批次 86（API 3）：注册一个主题，用户可在「设置 → 主题」里选择。 */
    fun registerTheme(theme: PluginTheme)
}

/** 插件主题配色（API 3）：宿主界面按语义角色取色。 */
data class ThemePalette(
    val background: Int,           // 页面 / 窗口底色
    val surface: Int,              // 工具栏、面板、输入区、对话框底色
    val surfaceVariant: Int,       // 次级表面（如控制台补全条）
    val onSurface: Int,            // 主文字 / 图标
    val onSurfaceVariant: Int,     // 次要文字
    val primary: Int,              // 强调色：链接、滑块、选中项、主按钮底
    val onPrimary: Int,            // 强调色上的文字 / 图标
    val outline: Int,              // 分隔线、描边、选中指示描边
    val error: Int,                // 错误文字
    val hint: Int,                 // 输入提示文字；同时用作公式排版的淡线条色
    val outlineWidthDp: Int = 0,   // >0 时键面 / 对话框 / 导航选中项加该宽度（dp）描边
    val lightSystemBars: Boolean = false, // true = 浅底主题，状态栏/导航栏用深色图标
    val monochrome: Boolean = false,      // 灰阶风格：PluginHost.isEInk() 返回 true
    val ripple: Int = 0x1F000000,  // 图标按钮水波纹按压色
)

/** 插件注册的主题（API 3）；id 匹配 ^[a-z0-9][a-z0-9_-]{0,31}$。 */
data class PluginTheme(
    val id: String,
    val name: String,
    val palette: ThemePalette,
    val description: String = "",
)
```

- **`context`**：宿主 `applicationContext`。插件与宿主同进程、同 UID，可用宿主全部权限（见 §5 安全提示）。
- **`registerToolPage(id, name, description, factory)`**：
  - `id`、`name` 不能为空；同一插件内 `id` 不能重复，否则抛 `IllegalArgumentException`；
  - 宿主按 `pluginId + toolId` 索引，在「插件管理」列出并可通过
    `PluginToolHostActivity` 打开对应页面；
  - `factory(Context)` 在 **UI 线程** 调用，返回要显示的 `View`。
- **`registerConsoleCommand(name, help, handler)`**：
  - `name` 先 `trim().lowercase()`，必须匹配 `^[a-z][a-z0-9_-]{0,31}$`；
  - 同一插件内重名抛 `IllegalArgumentException`；宿主内不同插件同名时先注册者生效；
  - 用户在控制台输入该命令时，`handler` 在宿主后台执行器（非主线程）运行，收到命令后的参数串
    （已 `trim`，无参数为 `""`），返回一行或多行文本结果；handler 抛异常时宿主显示
    `插件命令执行失败：<ExceptionClass>：<message>`；内置控制台命令优先，插件不能覆盖。
- **`evaluate(expr)`**：
  - 语义：把表达式字符串交给宿主计算引擎（Giac JNI，`SymjaEngine.evaluateSync`）同步求值，返回结果字符串；
  - **线程约束：阻塞调用，禁止在主线程调用**（内部走宿主单线程执行器并等待结果）；
  - **超时**：插件层没有强制超时参数；宿主 `SymjaEngine.evaluateSync` 默认 `TIMEOUT_MS = 15_000` ms
    （内核超时后最多再等 5s 取结果）。`plugin-math-tools` 的 `PluginEval.evaluate(expr, timeoutMs)`
    目前只是透传给 `host.evaluate(expr)`，`timeoutMs` 不生效；如调用方在 UI 线程，请自行切后台线程。
- **`createFormulaView(context, tex, plainText, fontSizeSp)`（API 2，批次 79）**：
  - 宿主用 `MathFormulaView`（内部 `TexView` + 外层 `HorizontalScrollView`）渲染 LaTeX：
    **不缩字号**、超宽横向滚动、`TexView` 解析失败自动退回 `plainText`；配色跟随宿主
    MD3 主题 / E-Ink 灰阶；
  - 返回的 `View` 可直接 `addView` 到插件的 `LinearLayout`；返回类型只是 `android.view.View`，
    插件不需要引用宿主 `TexView`/`MathLayout`；
  - 旧 `apiVersion: 1` 插件不受影响；只有 `apiVersion >= 2` 的插件才应调用此方法。
- **`approxDigits()` / `isEInk()`（API 2，批次 79；批次 86 语义调整）**：
  - 分别返回宿主设置里的近似小数位数（默认 10、范围 0..15，与设置页滑动条同源）与当前是否为灰阶主题；
  - 批次 86 起 `isEInk()` 读生效主题的 `palette.monochrome`（E-Ink 主题插件设 `true`），
    `plugin-math-tools` 等已有插件无需改动即可保持 E-Ink 分支；
  - 注意：旧插件若在自己的代码里写死 `eInk = false` 而不用 `isEInk()`，在 E-Ink 主题下不会切到灰阶配色。
- **`registerTheme(theme)`（API 3，批次 86）**：
  - 在 `PluginEntry.onCreate` 里调用，把主题登记到宿主；用户在「设置 → 主题」看到「内置：默认 / 樱花」
    加上所有「已启用且加载成功的插件」注册的主题；
  - `theme.id` 必须匹配 `^[a-z0-9][a-z0-9_-]{0,31}$`、`theme.name` 非空、同一插件内 id 不重复，
    否则抛 `IllegalArgumentException`（该插件加载失败并记录错误）；
  - 用户选中后宿主以 `plugin:<pluginId>:<themeId>` 持久化到 `AppSettings`（键 `theme`）；
  - 宿主所有页面（计算器 / 工具宿主 / 控制台 / 设置 / 插件管理 / 关于 / 对话框 / 键面 / 导航条）
    按 `ThemePalette` 的语义角色取色；内置主题 `palette = null`，仍走 MD3 主题属性（樱花由 `Theme.Cal.Sakura` 覆盖）；
  - 若主题插件被禁用 / 卸载 / 加载失败：`AppThemes.resolve` 回落默认主题，Activity 在 `onResume`
    检测到生效主题标识变化后自动 `recreate()`；
  - 旧版 `"eink"` 存储值按**主题 id** 匹配：任意插件只要注册了 id 为 `eink` 的主题（官方 E-Ink 插件即如此），
    旧存档就会自动命中该主题；没有对应主题时回落默认。
  - 一个插件可以注册多个主题；主题也随插件的启用 / 禁用 / 卸载 / 重载一起注册与注销。
- 注意：`PluginHostImpl` 是宿主实现类，插件不要直接引用它；只依赖 `plugin-api` 里的接口。

### 2.4 `PLUGIN_API_VERSION`

```kotlin
const val PLUGIN_API_VERSION = 3
```

- 当前宿主 API 版本 = **3**（批次 86：新增 `ThemePalette` / `PluginTheme` 与 `PluginHost.registerTheme` 主题注册）；
- 安装（`PluginInstaller.install`）与加载（`PluginLoader.load`）两处都会校验：
  `manifest.apiVersion > PLUGIN_API_VERSION` 直接拒绝；因此 **apiVersion 1（旧插件 1.0.0）、2（math-tools 1.1.x）
  仍可安装/加载**，apiVersion 3 需要批次 86 及之后的宿主，apiVersion 4 会被拒绝；
- 插件按需写 `apiVersion: 1`（只用基础能力）、`apiVersion: 2`（使用 `createFormulaView` / `approxDigits` / `isEInk`）
  或 `apiVersion: 3`（使用 `registerTheme`）；批次 87 的 MCP 服务器插件没有升 API，仍按 `apiVersion: 3` 编译。

### 2.5 `manifest.json` 全部字段与校验规则

| 字段 | 必填 | 类型 | 规则 |
|---|---|---|---|
| `id` | 是 | string | 匹配 `^[a-z0-9][a-z0-9._-]{0,63}$`；也是安装目录名 |
| `name` | 是 | string | 非空（trim 后） |
| `version` | 是 | string | 非空（宿主不做 SemVer 解析，建议 `X.Y.Z`） |
| `apiVersion` | 是 | int（或数字字符串） | `>= 1` 且 `<= PLUGIN_API_VERSION`（当前 3；1=旧插件兼容，2=公式渲染，3=主题注册） |
| `minAppVersion` | 是 | string | 非空；**当前仅解析并在插件库 UI 展示，不做硬门控** |
| `entry` | 是 | string | 匹配 `^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$` |
| `description` | 否 | string | 默认 `""` |
| `permissions` | 否 | string[] | 每项非空字符串；当前解析保存但**未执行权限管控** |

JSON 非法、缺必填字段、字段为空、类型错误、`apiVersion<1` 均抛 `PluginException`；
安装阶段转成 `PluginInstallException` 展示给用户。示例：

```json
{
  "id": "math-tools",
  "name": "高中数学工具",
  "version": "1.1.0",
  "apiVersion": 2,
  "minAppVersion": "2.0.0-beta.6",
  "entry": "com.nonvioce.cal.mathplugin.MathToolsPlugin",
  "description": "高中数学工具插件：17 个常用计算与绘图工具"
}
```

---

## 3. 怎么做一个插件

照 `native/plugin-math-tools/` 抄即可。

### 3.1 Gradle 模块

- 新建 Android Library 模块（`com.android.library` + `org.jetbrains.kotlin.android`），
  `compileSdk = 36`、`minSdk = 24`、JVM 17；
- 依赖只写 **compileOnly**：

```kotlin
dependencies {
    // plugin-api / AppCompat / Material 都由宿主提供，不要打进插件 dex
    compileOnly(project(":plugin-api"))
    compileOnly("androidx.appcompat:appcompat:1.7.0")
    compileOnly("com.google.android.material:material:1.12.0")

    testImplementation(project(":plugin-api"))
    testImplementation("junit:junit:4.13.2")
}
```

- **Kotlin stdlib 由宿主提供**，不要 `implementation(kotlin("stdlib"))`（会把 stdlib 打进 dex，
  既撞重复类又撑大插件）；
- **插件可用运行时** = Android framework（含 `org.json`）+ **Kotlin stdlib**（宿主 release 保留原类名）
  + `:plugin-api` 接口；官方插件的 `compileOnly` Material/AppCompat 公共 API 宿主也保留类名。
  **不要自带 kotlin-stdlib**，也不要依赖宿主内部类 / 其他第三方库（见 §5.9）；
- 入口类放 `src/main/java/.../YourPlugin.kt`，manifest 放 `src/main/assets/manifest.json`。

### 3.2 入口类示例

```kotlin
package com.example.hello

import android.view.View
import android.widget.TextView
import com.nonvioce.cal.plugin.PluginEntry
import com.nonvioce.cal.plugin.PluginHost

class HelloPlugin : PluginEntry {
    override fun onCreate(host: PluginHost) {
        host.registerToolPage(
            id = "hello-page",
            name = "Hello",
            description = "示例工具页",
        ) { ctx ->
            TextView(ctx).apply {
                text = "Hello from plugin"
                textSize = 18f
            } as View
        }
        host.registerConsoleCommand("hello", "打印问候") { args ->
            if (args.isBlank()) "hello" else "hello, $args"
        }
    }
}
```

（`MathToolsPlugin` 额外把 `PluginEval.host = host`，这样插件内部统一走 `PluginHost.evaluate`。）

### 3.3 `packagePluginZip` 任务（`:plugin-math-tools` 现状）

`native/plugin-math-tools/build.gradle.kts` 注册了 `packagePluginZip`：

1. 依赖 `assembleDebug`，从 `build/outputs/aar/*.aar` 取出 `classes.jar`；
2. 调 Android SDK `build-tools/<latest>/d8`：
   `d8 --release --min-api 24 --lib <android-36>/android.jar --output <dexDir> classes.jar`；
3. 校验产出 `classes.dex` 非空；
4. 把 `src/main/assets/manifest.json` 与 `classes.dex` 打成 zip（仅这两个条目），
   输出 `build/dist/math-tools-<pluginVersion>.zip`。

```bash
gradle -p native :plugin-math-tools:packagePluginZip
# 产物：native/plugin-math-tools/build/dist/math-tools-1.1.0.zip
```

发布流程见 `.github/workflows/plugin-release.yml`：推 `plugin-math-tools-v*` tag 后自动编译、跑插件单测、
打包、计算 sha256/字节数、创建 GitHub Release 并更新 `main` 的 `plugins/index.json`。

主题插件 `:plugin-eink-theme` 同样有 `packagePluginZip`（产物 `build/dist/eink-theme-<pluginVersion>.zip`），
发布流程在 `.github/workflows/eink-theme-release.yml`（tag `plugin-eink-theme-v*`）。最小主题插件可照它抄：
入口类只调一次 `host.registerTheme(PluginTheme(...))`，依赖只需 `compileOnly(project(":plugin-api"))`。

MCP 服务器插件 `:plugin-mcp-server` 的 `packagePluginZip` 产物是 `build/dist/mcp-server-<pluginVersion>.zip`，
发布流程在 `.github/workflows/mcp-server-release.yml`（tag `plugin-mcp-server-v*`）。它演示了**不改宿主**也能
做到的事：用 `ServerSocket` 自写极简 HTTP/1.1、用 org.json（Android 自带）做 JSON-RPC，协议层保持纯 JVM
便于 JVM 单测。

---

## 4. 发布与安装

### 4.1 GitHub Release 与 `plugins/index.json`

`main` 分支 `plugins/index.json` 格式：

```json
{
  "plugins": [
    {
      "id": "math-tools",
      "name": "高中数学工具",
      "version": "1.1.0",
      "description": "高中数学工具插件：17 个常用计算与绘图工具",
      "minAppVersion": "2.0.0-beta.6",
      "sha256": "<64 位小写 hex>",
      "sizeBytes": 0,
      "url": "https://github.com/nonvioce/Someone-s-calculator/releases/download/plugin-math-tools-v1.1.0/math-tools-1.1.0.zip"
    }
  ]
}
```

字段校验（`PluginRegistry.parse`）：
- `plugins` 必须为数组；`id/name/version/url` 必填非空；`id` 要过 `isValidId` 且不重复；
- `url` 仅接受 `http://` / `https://`；`sha256` 可选，存在时必须 64 位 hex（不区分大小写，统一转小写）；
- `description`/`minAppVersion` 可选，默认 `""`；`sizeBytes` 可选，非负整数。
- 插件 1.1.0 的 index 条目 `sizeBytes`/`sha256` 以 Release workflow 实际产物为准（上例 `sizeBytes` 只是占位）。
- 宿主默认索引地址：
  `https://raw.githubusercontent.com/nonvioce/Someone-s-calculator/main/plugins/index.json`。

### 4.2 安装流程与限制

- 安装时若索引给了 `sha256`，对整包 zip 做 SHA-256 校验，不匹配直接拒绝；
- 只接受根目录 `manifest.json` + `classes.dex`；拒绝绝对路径、`..`、反斜杠、盘符、重复条目；
  缺失二者、`apiVersion` 过高、manifest 非法都会失败并清理暂存目录；
- 解压到 `pluginsDir/.staging-<nanoTime>` 再整体 `renameTo` 到 `filesDir/plugins/<id>/`（覆盖更新会先删旧目录）；
  解压后所有普通文件设为 **只读**（目录保持可写以便升级/卸载）；
- 限制常量（`PluginInstaller`）：
  - `MAX_ENTRIES = 2048`（zip 条目数上限）
  - `MAX_MANIFEST_BYTES = 262144`（256 KiB，manifest.json 上限）
  - `MAX_UNCOMPRESSED_BYTES = 67108864`（64 MiB，解压总大小上限）
  - `MAX_DOWNLOAD_BYTES = 33554432`（32 MiB，下载上限）
  - 下载超时：连接 10s / 读取 20s；索引拉取超时：连接 8s / 读取 10s，响应体上限 1 MiB；
- 安装目录：`filesDir/plugins/<id>/`（即 `/data/user/0/com.nonvioce.cal/files/plugins/<id>/`）；
- 启用状态与加载错误存在 `SharedPreferences("plugins")` 的 `enabled.<id>` / `error.<id>`；
- 卸载：删除 `filesDir/plugins/<id>/` 并清理启用状态/错误记录（`id` 不合法直接拒绝）。

---

## 5. 开发经验 / 踩坑（都是真机踩过的）

1. **Android 14+ 禁止加载可写 dex（真机 beta.1 → beta.2）**
   `DexClassLoader` 若发现 dex 文件对应用可写，直接抛
   `SecurityException: Writable dex file '.../classes.dex' is not allowed.`。
   修复：`PluginInstaller` 解压后递归把所有普通文件设为只读（`makeFilesReadOnly`），
   `PluginLoader` 加载前再 `ensureDexReadOnly` 兜底，构造 `DexClassLoader` 捕获 `SecurityException`
   后强制只读重试一次。**插件本身无需改 dex，但文件权限必须只读。**

2. **Android 16：dex 文件只读仍报 `ClassNotFoundException`（真机 beta.2 → beta.3）**
   现象：`SecurityException` 消失，但 `Class.forName(entry)` 找不到类
   （`ClassNotFoundException: com.nonvioce.cal.mathplugin.MathToolsPlugin`），
   而 zip 的 `classes.dex` 里确实有 `Lcom/nonvioce/cal/mathplugin/MathToolsPlugin;`。
   根因是 ART 对「从文件路径加载的 dex」的额外限制/打开失败（`DexPathList` 打不开 dex，
   `Class.forName` 表现成 CNFE）。修复：**API 26+ 改用 `InMemoryDexClassLoader`**——
   把 `classes.dex` 读进 `ByteBuffer.allocateDirect(len)`，`put` 后 `flip()` 再构造 loader；
   不走文件路径权限检查，Android 14/16 最稳。API 24/25 回退 `DexClassLoader` 旧逻辑。
   失败文案现在会拼完整 cause 链（`Class ← caused by ...`），一眼看到根因。

3. **dex 里必须真的包含入口类**
   插件模块要确保入口类被编译进 AAR 的 `classes.jar` 且没有被自己模块的 R8 裁掉；
   发布前用 dex 类表核对（见 §6.2）。若入口类缺失，`Class.forName` 同样抛 CNFE，
   但与文件加载失败的区别是 cause 链里不会有 `SecurityException`/`IOException`。

4. **`apiVersion` 必须不超过宿主 `PLUGIN_API_VERSION`**
   宿主当前是 `3`（批次 86）。写 4 会在安装阶段就被拒（`插件需要 API 4，当前宿主仅支持 3`）；
   写 1/2 仍被接受（旧插件兼容），但调用 `createFormulaView` 需要 `apiVersion >= 2`、
   调用 `registerTheme` 需要 `apiVersion >= 3` 的新宿主。

5. **不要把 `plugin-api` / Kotlin stdlib 打进插件 dex**
   `plugin-api` 必须 `compileOnly`；宿主类加载器会提供 `PluginEntry`/`PluginHost`。
   否则插件 dex 里出现同名类，可能出现 `ClassCastException`/`LinkageError`（不同类加载器的 `PluginEntry`）。

6. **插件与宿主同进程、同 UID**
   插件代码以宿主 App 的权限运行，可读写 App 私有目录、发起网络请求等。宿主只能保证
   `onCreate` / 注册回调的异常被 `catch (Throwable)` 兜住并转为「加载失败」文案，
   **不能做沙箱隔离**。只安装可信来源的插件；第三方插件风险自负。

7. **异常隔离**
   `PluginLoader.load` 用 `catch (t: Throwable)` 包住入口类加载、无参构造和 `onCreate`；
   单个插件失败只写错误状态（`error.<id>`）并取消其注册，不影响其它插件与宿主。
   插件内部自己的耗时/危险操作也应自行 try-catch，避免把宿主 UI 线程打崩。

8. **Release 构建 R8 keep 规则**
   宿主 release 开启 R8（`-PenableR8=true`），`proguard-rules.pro` 含 `-repackageclasses 'x'`。
   插件 API 是宿主与插件 dex 的二进制契约，已加 keep 规则：
   `PluginEntry` / `PluginHost` / `PluginToolPage` / `PluginConsoleCommand` 保持原名，
   否则插件按原名实现的接口会被改名，导致 `NoClassDefFoundError` 或 `isAssignableFrom` 失败。
   插件侧如果自己也开 minify，同样需要 keep 入口类。

9. **R8 重打包会把 Kotlin stdlib 改成 `x.*`（真机 beta.3 → beta.4）**
   现象：`InMemoryDexClassLoader` 已找到入口类，但加载时报
   `NoClassDefFoundError: Failed resolution of: Lkotlin/collections/CollectionsKt;
   ← caused by ClassNotFoundException: kotlin.collections.CollectionsKt`。
   根因：`-repackageclasses 'x'` 把未被 keep 的 `kotlin.**`（以及插件引用的 Material 类）
   全部改名；插件 dex 按原名向宿主 classloader 解析就失败。
   修复：宿主 `proguard-rules.pro`（批次 75）保留 `kotlin.**` 完整原名、保留
   `com.google.android.material.**` / `androidx.appcompat.**` 的类名与 public/protected API；
   CI 用 `native/scripts/check_plugin_runtime.py` 解析 release APK dex，缺任一类名直接失败并提示。
   **插件注意事项**：
   - 可用运行时 = Android framework（含 `org.json`）+ **Kotlin stdlib（原名保留）** + `:plugin-api` 接口，
     以及宿主已保留的 Material/AppCompat 公共 API；插件 **不要** 自带 kotlin-stdlib；
   - 宿主开了 R8 且会裁剪/混淆/重打包内部类：**插件不能依赖宿主被混淆/重打包的内部类**，
     只能通过 `:plugin-api` 接口和上面列出的公开运行时交互；
   - 升级宿主依赖/改 keep 规则后，跑 CI 的 `check_plugin_runtime.py` 确认插件引用类名仍可解析。

10. **插件重载与跨实例状态（批次 87，MCP 服务器插件经验）**
    宿主在打开插件管理页、已注册工具页、插件工具宿主页时都会调用 `PluginManager.loadOnStartup`，
    重新加载所有启用插件——插件入口类会被新的 `InMemoryDexClassLoader` 再实例化一次，旧实例的
    静态字段不再可见；但旧实例启动的后台线程 / Socket 并不会自动消失。插件 API 3 也**没有**
    `onDestroy` 回调、没有前台服务。
    - 需要跨重载共享的运行状态（例如运行的服务器端口），用插件自己的 `SharedPreferences` 落盘，
      并配一个随机 token 做实例归属校验（写 `commit()` 保证立即可见）；
    - 需要停掉旧实例时，可以像 `plugin-mcp-server` 那样：旧实例在回环端口上暴露带 token 的
      控制端点（`POST /__control/stop`），新实例探测 `GET /health` 确认身份后请求旧实例自停；
    - 纯插件没有卸载回调：`plugin-mcp-server` 用守护线程看门狗每 2 秒检查宿主 `plugins` 偏好里的
      `enabled.<id>` 与 `filesDir/plugins/<id>` 目录，被禁用 / 卸载后自行停服并清理运行标记；
    - 纯插件也拿不到前台服务：App 进程被系统回收后后台线程随之结束，界面要如实告知用户。

---

## 6. 调试方案

### 6.1 真机看加载失败原因

- 打开「设置 → 插件管理」，已安装插件卡片上会显示
  `加载失败：插件加载失败：<ExceptionClass>：<message> ← caused by <CauseClass>：<message>`。
  这里就是 `PluginLoadResult.Failed` 的原文（`PluginManagerActivity` 原样显示）。
- `logcat`：`PluginLoader` 的日志 tag 是 **`PluginLoader`**（成功 `Log.i`，失败 `Log.e` 带堆栈）：

```bash
adb logcat -s PluginLoader
# 或
adb logcat | grep -i plugin
```

### 6.2 校验插件 zip 与 dex

```bash
# 结构、条目、大小
unzip -l math-tools-1.1.0.zip
unzip -p math-tools-1.1.0.zip manifest.json

# 整包 sha256（与 index.json 对照）
sha256sum math-tools-1.1.0.zip

# 看 dex 是否包含入口类（从 build-tools 用 dexdump）
unzip -o math-tools-1.1.0.zip classes.dex -d /tmp/plugin-check
$ANDROID_HOME/build-tools/35.0.0/dexdump -f /tmp/plugin-check/classes.dex | head
$ANDROID_HOME/build-tools/35.0.0/dexdump /tmp/plugin-check/classes.dex | grep -n "MathToolsPlugin"
# 期望能看到 Class descriptor  'Lcom/nonvioce/cal/mathplugin/MathToolsPlugin;'
```

没有 `dexdump` 时也可用 Python 解析 dex header/string_ids/class_defs（dex 头 4 字节魔数 `dex\n`，
随后 checksum/signature/file_size/header_size/string_ids_size 等即可定位类名）。

### 6.3 本地单测

- 宿主 JVM 单测：`native/app/src/test/java/com/nonvioce/cal/plugin/PluginSystemTest.kt`
  （manifest / registry / zip 安装 / 只读化 / `PluginManager` 状态 / `PluginLoader` 源码契约与 cause 链）。
  真类加载器依赖设备 Android 运行时，JVM 侧只锁源码契约；在 CI 里随 `:app:testDebugUnitTest` 跑。
- 插件单测：
  - `native/plugin-math-tools/src/test/java/com/nonvioce/cal/mathplugin/MathToolsPluginTest.kt`
    （用假 `PluginHost` 断言注册 17 个工具页、`evaluate` 委托等）；
  - `native/plugin-eink-theme/src/test/java/com/nonvioce/cal/einkplugin/EInkThemePluginTest.kt`
    （假 `PluginHost` 断言注册 E-Ink 主题与调色板）；
  - `native/plugin-mcp-server/src/test/java/com/nonvioce/cal/mcpplugin/McpPluginTest.kt`
    （假 `PluginHost` + 真实 `org.json` 断言 MCP 协议、工具命令拼接、HTTP 解析与本地回环收发）；
- 需要真实求值时，宿主测试侧有 `com.nonvioce.cal.tools.TestEngineBridge`（把插件 `PluginEval` 接回
  宿主 Giac 引擎，`Batch12/13/14/16/25Test` 里有 `TestEngineBridge.install()` 的用法）。

```bash
gradle -p native :app:testDebugUnitTest :plugin-math-tools:testDebugUnitTest \
  :plugin-eink-theme:testDebugUnitTest :plugin-mcp-server:testDebugUnitTest
# 本 NAS 不本地编译，以上命令在 GitHub Actions 的 Native (Android) CI 跑
```

### 6.4 手动安装测试包（现状）

- 目前 UI **只有**「官方插件库」安装（`PluginRegistry.fetch()` 读默认索引后 `installFromUrl`），
  没有「从 URL 安装」或「选择本地 zip」的入口；`PluginManager.install(zipFile, sha256)` 是现成的本地安装 API。
- 替代方式（debug / 可调试包，用 `adb run-as` 模拟安装）：
  1. 解压你的测试 zip 到 `files/plugins/<id>/`（文件须与 manifest 的 id 一致）：

     ```bash
     adb shell run-as com.nonvioce.cal mkdir -p files/plugins/math-tools
     adb push math-tools-1.1.0.zip /data/local/tmp/math-tools.zip
     adb shell run-as com.nonvioce.cal unzip -o /data/local/tmp/math-tools.zip -d files/plugins/math-tools
     adb shell run-as com.nonvioce.cal chmod 444 files/plugins/math-tools/classes.dex files/plugins/math-tools/manifest.json
     ```
     （部分设备没有 `unzip`，可先本地解压后 `adb push` 两个文件到 `/data/local/tmp/`，再
     `run-as ... cp` 到插件目录。）
  2. 杀进程重开 App / 进入插件管理：`PluginManager.listInstalled()` 按目录扫描，默认启用（无记录即 true），
     `loadOnStartup` + 进入插件管理页会尝试加载；失败信息同样显示在卡片上。
  3. 卸载可 `adb shell run-as com.nonvioce.cal rm -rf files/plugins/<id>`，或在 UI 里卸载已识别插件。
- 长期建议：在插件管理页加「本地 zip 安装」入口（调用 `PluginManager.install(File)` 并展示 sha256/错误）。

### 6.5 常见错误对照表

| 现象 / 错误文案 | 可能原因 | 处理 |
|---|---|---|
| `SecurityException: Writable dex file ...` | Android 14+ 加载了可写 dex（老安装/手工拷贝未设只读） | 重装插件或 `chmod 444 classes.dex`；确认走只读化安装 |
| `ClassNotFoundException: <entry>` + cause 链无权限异常 | dex 文件打不开（Android 16 文件路径限制）、或 dex 里根本没有入口类、或 `entry` 拼写/包名不一致 | 升级到用 `InMemoryDexClassLoader` 的宿主（beta.3+）；`dexdump` 核对 `L<entry>;`；核对 manifest `entry` |
| `ClassNotFoundException` 且 cause 是 `SecurityException` | 同第 1 行（文件加载被拒） | 重装 / 只读；beta.3 已走内存加载 |
| `入口类未实现 PluginEntry：...` | 入口类没实现 `com.nonvioce.cal.plugin.PluginEntry`，或打进了另一份 `plugin-api` 导致类加载器不同 | 加 `compileOnly(project(":plugin-api"))`，入口类 `: PluginEntry` |
| `插件需要 API N，当前宿主仅支持 3` | `manifest.apiVersion` 高于宿主 `PLUGIN_API_VERSION` | 把 `apiVersion` 降为 ≤3 或升级宿主（API 2 起支持公式渲染，API 3 起支持主题注册） |
| `插件包 sha256 校验失败` | 索引里的 sha256 与下载 zip 不一致（资产被替换/上传错版本） | 核对 Release 资产 `sha256sum` 并重新生成 index.json |
| `插件包缺少 classes.dex` / `插件缺少 classes.dex` | zip 根目录没有 `classes.dex`，或打在了子目录，或 d8 失败产出为空 | 重跑 `packagePluginZip`，`unzip -l` 确认根目录两个文件 |
| `插件包缺少 manifest.json` / `manifest.json ...` | 缺 manifest 或字段/JSON 非法 | 按 §2.5 修正；`id` 需匹配 `^[a-z0-9][a-z0-9._-]{0,63}$` |
| `NoClassDefFoundError` / `ClassCastException`（入口类相关） | 插件 dex 打包了 `plugin-api`/stdlib，或宿主 R8 改名了插件 API | 插件改 `compileOnly`；宿主保留 §5.8 keep 规则 |
| `NoClassDefFoundError: kotlin.collections.CollectionsKt`（或 `x.*`） | 宿主 R8 `-repackageclasses 'x'` 把 kotlin stdlib / Material 类改名重打包 | 宿主升级到 beta.4+（§5.9）；插件不要自带 stdlib |
| `onCreate` 崩溃 / 构造函数异常 | 入口类无 public 无参构造，或初始化代码抛异常 | 看 UI「加载失败」的 cause 链与 `logcat -s PluginLoader` 堆栈 |

---

## 7. 测试与调试：插件测试矩阵（批次 77）

### 7.1 JVM 单测（`native/app/src/test/`）

| 文件 | 覆盖 |
|---|---|
| `plugin/PluginSystemTest.kt` | manifest 必填/默认、registry 坏 JSON/缺字段、zip 安装/traversal/sha、只读化、`PluginManager` 状态持久化/更新/卸载、`PluginLoader` 源码契约与 cause 链 |
| `plugin/Batch77PluginTest.kt` | manifest 类型/边界、`plugins/index.json` 官方索引夹具解析、sha256 向量与大小写、重复条目/条目上限/`manifest.json` 上限/解压 64MiB 上限、目录容错、`installFromUrl`/`download` 非法 URL、proguard keep 与 `check_plugin_runtime.py` 回归 |
| `plugin/MathToolsPluginE2ETest.kt` | `MathToolsPlugin` 注册 17 个工具页（id/名称/描述与 `ToolCatalog` 一致）+ 17 个工具 core 经 `PluginEval → PluginHost.evaluate → TestEngineBridge/SymjaEvalPool` 真实 Giac 求值冒烟（含绘图采样） |
| `plugin/Batch79PluginTest.kt` | 插件 API 版本 2 / 旧插件 apiVersion 1 兼容、`createFormulaView` 宿主实现与插件接线、分布概率分数 TeX、卷积 TeX、错位相减结果 TeX、对称变换 C' 符号修复、1.1.0 manifest/zip/workflow 契约 |
| `plugin/Batch86ThemePluginTest.kt` | 批次 86：`PluginTheme.isValidId`、`plugin:<pluginId>:<themeId>` 存储值往返、旧版 `eink` 迁移路径、各 Activity 按 `ThemePalette` 取色（不再含内置 eInk 分支）、`plugin-eink-theme` 模块 / manifest / 打包版本 / R8 keep / 校验脚本契约 |
| `plugin/Batch86ThemePluginTest.kt` | 批次 86：`PluginTheme.isValidId`、`plugin:<pluginId>:<themeId>` 存储值往返、旧版 `eink` 迁移路径、各 Activity 按 `ThemePalette` 取色（不再含内置 eInk 分支）、`plugin-eink-theme` 模块 / manifest / 打包版本 / R8 keep / 校验脚本契约 |
| `plugin-eink-theme/.../EInkThemePluginTest.kt` | 主题插件模块自身：注册单个 id=`eink` 主题、调色板与旧内置 E-Ink 一致、manifest 文本契约（1.0.0 / apiVersion 3） |
| `plugin/Batch87McpPluginTest.kt` | 批次 87：MCP 服务器插件（纯插件、不改宿主）契约——manifest / 打包版本、宿主 API 仍为 3 且未新增前台服务/API 4 方法、协议/工具命令/HTTP 层/跨实例协调与看门狗源码契约、工具页 UI、CI / 发布工作流 / 文档接入 |
| `plugin-mcp-server/.../McpPluginTest.kt` | MCP 服务器插件模块自身：入口注册工具页 `mcp-server` 与控制台命令 `mcp`、manifest 版本、JSON-RPC（initialize 版本协商 / ping / tools/list / tools/call 6 工具命令拼接与精度钳制 / isError / resources / 错误码 / 批量与通知）、HTTP 路由 / CORS / 控制端点、HTTP 解析上限与真实回环 Socket 收发、端口占用报错 |
| `plugin-math-tools/.../MathToolsPluginTest.kt` | 插件模块自身 3 条：17 页注册、`PluginEval` 委托、manifest 文本契约（1.1.3 / apiVersion 2） |

`PluginSystemTest` / `Batch77PluginTest` 还会读取 `native/app/proguard-rules.pro` 断言：
`PluginEntry`/`PluginHost`/`PluginToolPage`/`PluginConsoleCommand`、`kotlin.**`、Material、AppCompat
的 keep 规则存在；并检查 `native/scripts/check_plugin_runtime.py` 包含对应类名（防批次 74/75 回归）。

### 7.2 真 ART 端到端（`native/app/src/androidTest/`）

`plugin/PluginLoaderInstrumentedTest.kt`（AndroidX runner）在真实 Android 运行时上跑：

1. `PluginManager.install(zip)` → `PluginInstaller` 解压并只读化 `classes.dex`；
2. `PluginManager.loadEnabledPlugins` / `PluginLoader.load` → API 26+ 真 `InMemoryDexClassLoader`
   加载官方插件 zip 的 dex：`math-tools-1.1.5.zip`、`eink-theme-1.0.0.zip`、`mcp-server-1.0.2.zip`；
3. 断言入口 `MathToolsPlugin` 实例化成功、17 个工具页注册且 id/名称正确、无控制台命令、
   错误状态为空；`PluginHostImpl.evaluate` 委托给测试注入的 lambda；
4. 断言 `EInkThemePlugin` 注册 id=`eink` 主题且调色板与宿主约定一致（白底黑字、1dp 描边、monochrome）；
5. 断言 `McpServerPlugin` 注册工具页 `mcp-server`（「MCP 服务器」）与控制台命令 `mcp`，不注册主题；
6. 断言 `apiVersion` 过高与缺 `classes.dex` 的错误文案；`apiVersion = 1` 的旧 manifest 仍加载成功（向后兼容）。

### 7.3 本地 / CI 怎么跑

```bash
# 1) 生成测试用插件 zip（需要 Android SDK build-tools 的 d8）
gradle -p native :plugin-math-tools:packagePluginZip :plugin-eink-theme:packagePluginZip :plugin-mcp-server:packagePluginZip

# 2) 放进 androidTest assets（CI 同款步骤）
mkdir -p native/app/src/androidTest/assets
cp native/plugin-math-tools/build/dist/math-tools-1.1.5.zip \
   native/app/src/androidTest/assets/math-tools-1.1.5.zip
cp native/plugin-eink-theme/build/dist/eink-theme-1.0.0.zip \
   native/app/src/androidTest/assets/eink-theme-1.0.0.zip
cp native/plugin-mcp-server/build/dist/mcp-server-1.0.2.zip \
   native/app/src/androidTest/assets/mcp-server-1.0.2.zip

# 3) 起模拟器（或连真机）后跑 instrumented test
gradle -p native :app:connectedDebugAndroidTest
```

- `Native (Android) CI` 新增独立 job **`android-instrumented`**：
  `reactivecircus/android-emulator-runner@v2`（ubuntu-latest + KVM，API 34 google_apis x86_64）
  启动模拟器后执行 `:app:connectedDebugAndroidTest`，日志/报告作为
  `native-androidtest-<sha>` artifact 上传。
- **模拟器为什么不带 Giac .so**：宿主 APK 只在 arm64-v8a 打 `libgiac_jni.so`；
  CI 的 android-instrumented job 不执行 Giac 原生构建（干净检出没有 `jniLibs/`），
  APK 无原生库即可装到 x86_64 模拟器；测试的求值器是注入的 lambda，**不触发 JNI**。
  若要测真 Giac 求值，请在真机（arm64）或 arm64 模拟器上运行，并先构建 `libgiac_jni.so`。
- release APK 的体积与 R8 keep 校验仍由 `native` / `release` job 负责，
  `check_plugin_runtime.py` 继续对 release APK dex 验 45 个插件运行时类名。
- 只跑 JVM 插件单测：`gradle -p native :app:testDebugUnitTest --tests '*Plugin*'`。

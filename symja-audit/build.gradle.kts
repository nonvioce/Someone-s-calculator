// 纯 JVM 的 Symja 函数审计工程 —— 刻意不依赖 Android / Flutter。
//
// 为什么单独一个工程：真机上「这个函数到底能不能用」只能靠人点，
// 而这里能把 lib/symja_functions.dart 里那 200+ 个名字逐条丢进
// 和 App 完全同版本的 Symja 内核（matheclipse-core 3.2.0）里求值，
// 一次 CI 就把「未实现 / 报错 / 结果不对」的全量清单跑出来。
//
// 本批次新增：APK 体积裁剪的可验证流水线。
//   1. 用和 android/app/build.gradle.kts 完全同版本的依赖（appRuntime）拼出输入；
//   2. 用 ProGuard 7 分别按「整包 keep」（symja-audit/proguard/full-keep.pro）
//      和「细粒度 keep」（android/app/proguard-rules.pro，与 R8 共用）处理；
//   3. 打印原始 / 整包 / 细粒度的 jar/class 字节表；
//   4. 把细粒度产物挂到 test 的运行时 classpath，跑同一套 218 函数审计。
//
// 本机没有 Flutter SDK，也没有 Android 设备；ProGuard 不是 R8，但它能在
// 纯 JVM 上把「收缩后类还在不在、函数还能不能算」变成 CI 里可复现的证据。
//
// 不带 gradle wrapper：CI 用 gradle/actions/setup-gradle 提供 gradle，
// 免得仓库里多一份几十 MB 的二进制。

import java.util.zip.ZipFile

plugins {
    java
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

repositories {
    mavenCentral()
}

// ---------------------------------------------------------------------------
// 配置：App 同版本依赖 + ProGuard CLI
// ---------------------------------------------------------------------------

// 和 android/app/build.gradle.kts 的 release runtimeClasspath 对齐。
// log4j2-android 在 Maven Central 上的默认产物是 jar；prepareShrinkInputs
// 仍保留 AAR 分支（取 classes.jar），以后依赖换成 AAR 时不用改流水线。
val appRuntime = configurations.create("appRuntime") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val proguardCli = configurations.create("proguardCli") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

// ProGuard 7.4.2 能在 JDK 17 上读 jmods，不依赖 Android SDK。
val proguardVersion = "7.4.2"

dependencies {
    // ---- App release 运行时依赖（按 android/app/build.gradle.kts 的依赖表）----
    appRuntime("org.matheclipse:matheclipse-core:3.2.0")
    // 不加 @aar：Maven Central 上这个坐标的默认产物是 jar（不是 aar）。
    // 用默认 packaging，避免把 JAR 强行按 AAR 查找。
    appRuntime("com.celeral:log4j2-android:1.0.0")
    appRuntime("com.google.guava:guava:33.5.0-android")
    appRuntime("org.nanohttpd:nanohttpd:2.3.1")

    proguardCli("com.guardsquare:proguard-base:$proguardVersion")

    // ---- 审计用例 ----
    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    // 编译测试只需要 Symja 的类型；运行时只挂收缩后的 jar（见文件末尾 tasks.test），
    // 这样测试不可能悄悄回退到未收缩的 matheclipse-core。
    testCompileOnly("org.matheclipse:matheclipse-core:3.2.0")
    compileOnly("org.matheclipse:matheclipse-core:3.2.0")
}

configurations.named("appRuntime") {
    resolutionStrategy.force("com.google.guava:guava:33.5.0-android")
}

// ---------------------------------------------------------------------------
// 收缩流水线
// ---------------------------------------------------------------------------

val shrinkDir = layout.buildDirectory.dir("shrink")
val inputJarDir = shrinkDir.map { it.dir("input-jars") }
val fullKeepJar = shrinkDir.map { it.file("full-keep.jar") }
val fineKeepJar = shrinkDir.map { it.file("fine-keep.jar") }
val sizeReportFile = shrinkDir.map { it.file("size-report.txt") }

/**
 * 把 appRuntime 解析出来的 jar/AAR 统一摊平成一组 jar：
 *  - 普通 jar 原样复制；
 *  - AAR 只取里面的 classes.jar（log4j2-android 的 resources 对 ProGuard 无用）。
 */
val prepareShrinkInputs = tasks.register("prepareShrinkInputs") {
    group = "size"
    description = "解析 App 同版本依赖，准备 ProGuard 输入 jar"
    inputs.files(appRuntime)
    outputs.dir(inputJarDir)

    doLast {
        val outDir = inputJarDir.get().asFile
        val aarTmpDir = shrinkDir.get().dir("aar-tmp").asFile
        outDir.deleteRecursively()
        aarTmpDir.deleteRecursively()
        outDir.mkdirs()
        aarTmpDir.mkdirs()

        val sources = appRuntime.files.sortedBy { it.name }
        check(sources.isNotEmpty()) { "appRuntime 没有解析出任何依赖" }

        sources.forEach { src ->
            when {
                src.name.endsWith(".jar", ignoreCase = true) -> {
                    copy {
                        from(src)
                        into(outDir)
                    }
                }

                src.name.endsWith(".aar", ignoreCase = true) -> {
                    // AAR 里的 classes.jar 才是 ProGuard 的输入。
                    val base = src.name.removeSuffix(".aar")
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val tmp = aarTmpDir.resolve(base)
                    copy {
                        from(zipTree(src)) { include("classes.jar") }
                        into(tmp)
                    }
                    val classesJar = tmp.resolve("classes.jar")
                    check(classesJar.isFile) { "AAR 里没有 classes.jar：$src" }
                    copy {
                        from(classesJar)
                        rename { "$base-classes.jar" }
                        into(outDir)
                    }
                }

                else -> logger.warn("跳过非 jar/aar 依赖：$src")
            }
        }

        val jars = outDir.listFiles { f -> f.isFile && f.name.endsWith(".jar") }.orEmpty()
        check(jars.isNotEmpty()) { "输入目录里没有 jar：$outDir" }
        logger.lifecycle("[shrink] 输入 jar ${jars.size} 个：${jars.joinToString { it.name }}")
    }
}

/**
 * 注册一个 ProGuard 7 任务：用 JDK 17 的 jmods 当 library jars，
 * 不依赖 Android SDK；keep 规则由调用方指定。
 */
fun registerProguardTask(
    taskName: String,
    keepRulesFile: File,
    outJar: Provider<RegularFile>,
): TaskProvider<JavaExec> = tasks.register<JavaExec>(taskName) {
    group = "size"
    description = "ProGuard 处理 App 同版本依赖（$taskName）"
    dependsOn(prepareShrinkInputs, "classes")
    classpath = proguardCli
    mainClass.set("proguard.ProGuard")
    maxHeapSize = "3g"

    val configFile = layout.buildDirectory.file("shrink/$taskName.pro").get().asFile
    val inDir = inputJarDir.get().asFile
    val outFile = outJar.get().asFile

    doFirst {
        val inputJars = inDir
            .listFiles { f -> f.isFile && f.name.endsWith(".jar") }
            ?.sortedBy { it.name }
            .orEmpty()
        check(inputJars.isNotEmpty()) { "收缩输入为空：$inDir" }

        val jmods = File(System.getProperty("java.home"), "jmods")
            .listFiles { f -> f.extension == "jmod" }
            ?.sortedBy { it.name }
            .orEmpty()
        check(jmods.isNotEmpty()) {
            "找不到 JDK jmods：${System.getProperty("java.home")}/jmods（CI 必须用 JDK 17）"
        }

        configFile.parentFile.mkdirs()
        configFile.writeText(
            buildString {
                appendLine("# 由 symja-audit/build.gradle.kts 生成，勿手改")
                appendLine("# keep 规则：${keepRulesFile.absolutePath}")
                // 与 R8 的默认 optimize 关闭对齐：本批次只证明「收缩/混淆」后功能正确。
                appendLine("-dontoptimize")
                // 不要加 -dontpreverify：Java 17（class 61）的 JVM 要求 StackMapTable，
                // 关掉预验证会让产物在 <clinit>/构造器分支处抛 VerifyError。
                appendLine("-dontnote")
                appendLine("-ignorewarnings")
                // ServiceLoader 文件里的类名要跟着混淆后的名字一起改。
                appendLine("-adaptresourcefilecontents META-INF/services/**,META-INF/*.properties")
                appendLine(
                    "-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,Exceptions",
                )

                jmods.forEach {
                    appendLine("-libraryjars ${it.absolutePath}(!**.jar;!module-info.class)")
                }

                inputJars.forEach {
                    // 去掉签名文件：类被改过之后 JVM 会拒绝带旧签名的 jar；
                    // module-info 对 ProGuard 7 没意义，直接过滤。
                    val filters = "(!META-INF/*.SF,!META-INF/*.RSA,!META-INF/*.DSA," +
                        "!META-INF/*.EC,!META-INF/versions/**/module-info.class,!module-info.class)"
                    appendLine("-injars ${it.absolutePath}$filters")
                }
                // 把与 App 等价的入口类挂成根，让 ProGuard 能像 R8 一样从入口做可达性分析
                // （否则只输入依赖 jar，细粒度 keep 下所有 Symja 类都会被当成不可达删掉）。
                val rootClasses = layout.buildDirectory.dir("classes/java/main").get().asFile
                check(rootClasses.isDirectory) { "找不到入口类目录：$rootClasses" }
                appendLine("-injars ${rootClasses.absolutePath}(!META-INF/**,!**/module-info.class)")

                appendLine("-outjars ${outFile.absolutePath}")
                // 映射表：审计失败时能把 obfuscated 堆栈还原成原始类名。
                appendLine("-printmapping ${outFile.absolutePath}.map")
                appendLine("-include ${keepRulesFile.absolutePath}")
                // 审计入口本身是 ProGuard 的根（App 构建里对应 Manifest / 组件 / 入口类）。
                // 不 keep 它的话，细粒度规则下 ExprEvaluator 等会被当成不可达删掉。
                appendLine("-keep class AuditRoot { *; }")
                // 测试类是单独编译的、不经过 ProGuard，JVM 按原始类名链接 Symja API；
                // App 侧由 R8 统一改名重写引用不受影响。这里只保留类名，不保留成员，
                // 仍验证成员级收缩后的行为（等价于 R8 混淆改名后的运行语义）。
                appendLine("-keepnames class org.matheclipse.**")
                // 测试类直接按原始方法名调用 ExprEvaluator；App 侧引用会被 R8 统一重写，
                // 审计侧只需保住这个入口的方法名/签名，其余成员仍照常收缩。
                // 只保留测试直接调用的 evaluate(String)（类名由上面的 keepnames 保留）；
                // 不再整类 keep 全部成员，避免审计人为放宽收缩面。
                appendLine("-keep class org.matheclipse.core.eval.ExprEvaluator { public org.matheclipse.core.interfaces.IExpr evaluate(java.lang.String); }")
            },
        )

        args = listOf("@${configFile.absolutePath}")
    }

    doLast {
        check(outFile.isFile && outFile.length() > 0) { "ProGuard 没有产出：$outFile" }
        logger.lifecycle("[shrink] $taskName -> ${outFile.absolutePath} (${outFile.length()} bytes)")
    }
}

val shrinkFullKeep = registerProguardTask(
    taskName = "shrinkFullKeep",
    keepRulesFile = project.file("proguard/full-keep.pro"),
    outJar = fullKeepJar,
)

val shrinkFineKeep = registerProguardTask(
    taskName = "shrinkFineKeep",
    // 关键：这里 include 的就是 App 构建实际使用的规则文件。
    // 审计通过 = 这套规则在 ProGuard 下成立，R8 构建才有依据打开。
    keepRulesFile = project.file("../native/app/proguard-rules.pro"),
    outJar = fineKeepJar,
)

/**
 * 体积表：原始 classpath / 整包 keep / 细粒度 keep。
 *
 * 输出同时打印到 stdout（被 CI 的 tee audit.txt 捕获）和 build/shrink/size-report.txt
 * （被 symja-audit.yml 推到日志分支，NAS 上可以直接拉下来看）。
 */
val sizeReport = tasks.register("sizeReport") {
    group = "size"
    description = "打印 ProGuard 收缩体积对照表"
    dependsOn(prepareShrinkInputs, shrinkFullKeep, shrinkFineKeep)
    outputs.file(sizeReportFile)
    outputs.upToDateWhen { false } // CI 每次都要把表打出来

    doLast {
        fun stats(file: File): LongArray {
            var classBytes = 0L
            var classCount = 0L
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name.endsWith(".class")) {
                        classBytes += entry.size.coerceAtLeast(0L)
                        classCount++
                    }
                }
            }
            return longArrayOf(file.length(), classBytes, classCount)
        }

        fun bytes(n: Long): String = "%,d".format(n)
        fun mb(n: Long): String = "%.2f MB".format(n / 1024.0 / 1024.0)
        fun line(label: String, s: LongArray): String =
            "$label: jar=%s (%s), class=%s (%s), classes=%d".format(
                bytes(s[0]), mb(s[0]), bytes(s[1]), mb(s[1]), s[2],
            )

        val inDir = inputJarDir.get().asFile
        val inputJars = inDir
            .listFiles { f -> f.isFile && f.name.endsWith(".jar") }
            ?.sortedBy { it.name }
            .orEmpty()

        var rawJarBytes = 0L
        var rawClassBytes = 0L
        var rawClassCount = 0L
        inputJars.forEach { jar ->
            val s = stats(jar)
            rawJarBytes += s[0]
            rawClassBytes += s[1]
            rawClassCount += s[2]
        }
        val raw = longArrayOf(rawJarBytes, rawClassBytes, rawClassCount)

        val full = stats(fullKeepJar.get().asFile)
        val fine = stats(fineKeepJar.get().asFile)

        val savedFromFull = full[1] - fine[1]
        val savedPct = if (full[1] == 0L) 0.0 else savedFromFull * 100.0 / full[1]
        val savedFromRaw = raw[1] - fine[1]
        val rawPct = if (raw[1] == 0L) 0.0 else savedFromRaw * 100.0 / raw[1]

        val report = buildString {
            appendLine("================ APK SHRINK SIZE REPORT ================")
            appendLine("proguard=$proguardVersion jdk=${System.getProperty("java.version")}")
            appendLine("input-jars=${inputJars.size}")
            inputJars.forEach { appendLine("  - ${it.name}: ${bytes(it.length())}") }
            appendLine(line("raw-classpath", raw))
            appendLine(line("full-keep", full))
            appendLine(line("fine-keep", fine))
            appendLine(
                "fine vs full: class saved=%s (%s, %.1f%%)".format(
                    bytes(savedFromFull), mb(savedFromFull), savedPct,
                ),
            )
            appendLine(
                "fine vs raw:  class saved=%s (%s, %.1f%%)".format(
                    bytes(savedFromRaw), mb(savedFromRaw), rawPct,
                ),
            )
            appendLine("---- fine-keep 里 class 字节最多的包（Top 25）----")

            val pkgBytes = mutableMapOf<String, LongArray>()
            ZipFile(fineKeepJar.get().asFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (!entry.name.endsWith(".class")) continue
                    val pkg = entry.name.substringBeforeLast('/', missingDelimiterValue = "<default>")
                    val acc = pkgBytes.getOrPut(pkg) { longArrayOf(0L, 0L) }
                    acc[0] += entry.size.coerceAtLeast(0L)
                    acc[1]++
                }
            }
            pkgBytes.entries
                .sortedByDescending { it.value[0] }
                .take(25)
                .forEach { (pkg, v) ->
                    appendLine("  %8s (%8s)  %d classes  %s".format(bytes(v[0]), mb(v[0]), v[1], pkg))
                }
            appendLine("========================================================")
        }

        println(report)
        sizeReportFile.get().asFile.writeText(report)
    }
}

// ---------------------------------------------------------------------------
// 审计：运行时 classpath 只挂细粒度收缩产物
// ---------------------------------------------------------------------------

tasks.test {
    useJUnitPlatform()
    // 先出体积表，再跑审计；CI 的 `gradle test` 一次拿齐两类证据。
    dependsOn(sizeReport)

    // 细粒度 keep 产物。原始 matheclipse-core 只挂在 testCompileOnly，
    // 不会进入 testRuntimeClasspath，所以审计不可能悄悄用到未收缩的类。
    classpath += files(fineKeepJar)

    // log4j2-android 的 Android ContextFactory 在 JVM 上不存在，
    // 用 log4j-api 自带的 Simple 实现跑审计；App 端行为不变。
    systemProperty(
        "log4j2.loggerContextFactory",
        "org.apache.logging.log4j.simple.SimpleLoggerContextFactory",
    )
    systemProperty("log4j2.disable.jmx", "true")

    // 每条 FAIL 都要在 CI 日志里看得见，println 默认会被 Gradle 吞掉
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }

    doFirst {
        val names = classpath.files.map { it.name }
        check(names.contains(fineKeepJar.get().asFile.name)) {
            "test classpath 没有挂上收缩 jar，拒绝跑审计：$names"
        }
    }
}

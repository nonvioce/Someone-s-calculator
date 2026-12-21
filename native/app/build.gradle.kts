import java.io.FileInputStream
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 签名凭据放在 native/key.properties（已被 native/.gitignore 忽略）。
// CI 用仓库 Secrets 还原；本地没有凭据时 release 退回 debug 签名，保证仍可构建。
val keystorePropertiesFile = rootProject.file("key.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}

// 默认版本号单一来源：native/version.properties；release tag 构建可用 -PbuildNumber/-PversionName 覆盖。
val versionProperties = Properties()
val versionPropertiesFile = rootProject.file("version.properties")
if (versionPropertiesFile.exists()) {
    FileInputStream(versionPropertiesFile).use { versionProperties.load(it) }
}

android {
    namespace = "com.nonvioce.cal"
    compileSdk = 36

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Symja 使用 java.time（API 26 才有）；minSdk 24 必须开 desugaring。
        isCoreLibraryDesugaringEnabled = true
    }

    defaultConfig {
        applicationId = "com.nonvioce.cal"
        minSdk = 24
        targetSdk = 36

        // 版本身份规则（硬约束）：versionCode = 2000 + build。
        // main 的 beta.10 是 2018，1.2.4 正式版对应 build 27 → 2027（> 2026）。
        val buildNumber = (project.findProperty("buildNumber") as String?)?.toInt()
            ?: versionProperties.getProperty("buildNumber")?.toIntOrNull()
            ?: 27
        versionCode = 2000 + buildNumber
        versionName = (project.findProperty("versionName") as String?)
            ?: versionProperties.getProperty("versionName")
            ?: "1.2.4"

        // Symja 约 42k 方法，必须 multiDex。
        multiDexEnabled = true

        // 批次 10：只保留中文/英文资源，裁掉 Material/AppCompat 的其他语言翻译。
        resourceConfigurations += listOf("zh", "en")
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        }
    }

    // 关于页与更新检查读 BuildConfig.VERSION_NAME（Gradle versionName），
    // 不允许在 Kotlin 里硬编码版本号；AGP 8+ 默认关闭 buildConfig，这里显式打开。
    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            // 刻意不加 applicationIdSuffix：applicationId 必须保持 com.nonvioce.cal，
            // 否则 artifact 连覆盖安装都谈不上（签名问题另说）。
            versionNameSuffix = "-debug"
        }
        release {
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            // 与 main 一致：R8 默认关闭，等 symja-audit 的 218 函数审计全绿后再打开。
            val enableR8 = providers.gradleProperty("enableR8").getOrElse("false").toBoolean()
            isMinifyEnabled = enableR8
            isShrinkResources = enableR8
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/ASL2.0",
                "META-INF/*.kotlin_module",
                "META-INF/INDEX.LIST",
                "META-INF/maven/**",
                "META-INF/*.version",
                "META-INF/*.md",
                "**/module-info.class",
                // 批次 10：清 jar 里的文档/OSGi 源码/无运行时用途的元数据；
                // 保留 META-INF/services、Log4j2/charsets 配置与 xsd（ServiceLoader/资源加载不受影响）。
                "doc/**",
                "OSGI-OPT/**",
                "colors.txt",
                "kotlin-tooling-metadata.json",
                "**/*.version",
                // log4j2 的插件描述文件由 log4j2-android 提供，合并多个 jar 会冲突。
                "Log4j2Plugins.dat",
                // 批次 17 第 2/3 刀：第三方 jar 里 R8 已裁掉消费方 / App 语言不含 fr 的资源。
                // 依据（旧 release APK / R8 mapping 核对）：
                //  · new-joe-kuo 只被 Hipparchus SobolSequenceGenerator 读取，该类已被 R8 移除；
                //  · Hipparchus 本地化异常仅有 *_fr.utf8，执行时按 Locale 找，zh/en 不读取；
                //  · .aut / .xsd / commons-codec bm 语言表 / tablesaw / snuggletex /
                //    chocosolver 模板 / args4j / cream 都是已无调用方的资源；
                //  · META-INF/services、log4j / nanohttpd / apfloat / Symja 运行资源全部保留。
                "assets/org/hipparchus/random/new-joe-kuo-6.21201",
                "assets/org/hipparchus/**/*_fr.utf8",
                "**/*.aut",
                "**/*.xsd",
                "tech.tablesaw/**",
                "uk/ac/ed/ph/snuggletex/**",
                "uk.ac.ed.ph.snuggletex/**",
                // 批次 22：commons-codec bm 目录已删，父目录 dmrules.txt 同属未使用语言包。
                "org/apache/commons/codec/language/**",
                // 批次 22：kotlinx-coroutines 调试探针 + jar 内的 LICENSE/NOTICE 文本
                // （运行时不需要；项目根 LICENSES/ 保留完整第三方许可）。
                "DebugProbesKt.bin",
                "META-INF/*LICENSE*",
                "META-INF/*NOTICE*",
                "jp/ac/kobe_u/cs/cream/**",
                "jp.ac.kobe_u.cs.cream/**",
                "org/kohsuke/args4j/**",
                "com/baeldung/**",
                "org/ehcache/sizeof/impl/sizeof-agent.jar",
                "**/*_template.html",
                "org/chocosolver/memory/**/*.template",
            )
            pickFirsts += setOf("**/*.xsd")
        }
    }

    testOptions {
        unitTests.all {
            // parity golden 由 Dart 侧生成；CI 通过环境变量指过来。
            // 本地没生成时指向仓库根的 parity/build/golden.json，测试会给出明确失败信息。
            val fromEnv = System.getenv("PARITY_GOLDEN")
            val goldenFile = if (!fromEnv.isNullOrBlank()) rootProject.file(fromEnv)
                else rootProject.file("../parity/build/golden.json")
            it.systemProperty("parity.golden", goldenFile.absolutePath)
            it.inputs.file(goldenFile).optional()
            it.testLogging {
                // 批次 46：BATCH* 诊断输出要进 native-build.log，便于无 token 拉日志核对。
                showStandardStreams = true
                events("passed", "skipped", "failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    // MD3 View 体系：Material Components + AppCompat（core 由它们传递引入）。
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    // MCP 服务器 HTTP 载体（批次 7）；坐标与 Flutter 侧 android/app/build.gradle 一致。
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // 求值内核：原生直连，不再走 MethodChannel。
    implementation("org.matheclipse:matheclipse-core:3.2.0")
    runtimeOnly("com.celeral:log4j2-android:1.0.0")
    implementation("com.google.guava:guava:33.5.0-android")

    testImplementation("junit:junit:4.13.2")
    // Android 的 org.json 在本地 JVM 单测里是空实现，测试侧显式引入实现。
    testImplementation("org.json:json:20240303")

    // 批次 20：choco-solver 5.0.1 -> org.ehcache:sizeof:0.4.3 声明
    // org.slf4j:slf4j-api:[1.7.32,1.7.9999) 动态版本区间，Gradle 需查
    // maven-metadata.xml；阿里云 public 缺该元数据回落到 Maven Central 被 429。
    // 钉死到 1.7.x 末版，避免再查元数据（choco-solver 自身用 slf4j-nop 1.7.36）。
    constraints {
        implementation("org.slf4j:slf4j-api:1.7.36")
    }
}

configurations.all {
    resolutionStrategy {
        force("com.google.guava:guava:33.5.0-android")
    }
}

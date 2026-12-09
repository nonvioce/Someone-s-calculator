// 纯 JVM 的 Symja 函数审计工程 —— 刻意不依赖 Android / Flutter。
//
// 为什么单独一个工程：真机上「这个函数到底能不能用」只能靠人点，
// 而这里能把 lib/symja_functions.dart 里那 200+ 个名字逐条丢进
// 和 App 完全同版本的 Symja 内核（matheclipse-core 3.2.0）里求值，
// 一次 CI 就把「未实现 / 报错 / 结果不对」的全量清单跑出来。
//
// 不带 gradle wrapper：CI 用 gradle/actions/setup-gradle 提供 gradle，
// 免得仓库里多一份几十 MB 的二进制。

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

dependencies {
    // 和 android/app/build.gradle.kts 里 App 用的完全是同一个版本 ——
    // 版本一漂，审计结论就不能代表真机了。
    implementation("org.matheclipse:matheclipse-core:3.2.0")

    testImplementation(platform("org.junit:junit-bom:5.10.2"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // 每条 FAIL 都要在 CI 日志里看得见，println 默认会被 Gradle 吞掉
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

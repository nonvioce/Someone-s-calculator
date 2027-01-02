// 原生重写工程的独立 Gradle 根。与仓库根目录的 Flutter 工程互不影响。
// 版本与 main 的 Flutter 工程保持一致：AGP 9.3.1 / Kotlin 2.4.20 / Gradle 9.5.0。
pluginManagement {
    repositories {
        // 国内镜像优先，回落官方源（与 android/settings.gradle.kts 一致）
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

plugins {
    id("com.android.application") version "9.3.1" apply false
    id("com.android.library") version "9.3.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
}

rootProject.name = "cal-native"
include(":app", ":plugin-api", ":plugin-math-tools", ":plugin-eink-theme", ":plugin-mcp-server", ":plugin-complex-analysis")

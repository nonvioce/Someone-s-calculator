import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val pluginVersion = "1.0.1"

android {
    namespace = "com.nonvioce.cal.mcpplugin"
    compileSdk = 36

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        minSdk = 24
    }

    testOptions {
        unitTests.all {
            it.testLogging {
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
    // 运行时由宿主提供：插件 dex 不打包 plugin-api / AppCompat / Material，只做编译期校验。
    compileOnly(project(":plugin-api"))
    compileOnly("androidx.appcompat:appcompat:1.7.0")
    compileOnly("com.google.android.material:material:1.12.0")

    testImplementation(project(":plugin-api"))
    testImplementation("junit:junit:4.13.2")
    // Android 自带的 org.json 在纯 JVM 单测里是桩实现，测试里换真实现。
    testImplementation("org.json:json:20240303")
}

/**
 * 把 library 的 classes 用 Android SDK d8 转成 classes.dex，
 * 连同 manifest.json 打成 build/dist/mcp-server-<version>.zip。
 */
tasks.register("packagePluginZip") {
    group = "distribution"
    description = "打包 MCP 服务器插件 zip（d8 --min-api 24）"
    dependsOn("assembleDebug")
    doLast {
        val androidHome = System.getenv("ANDROID_HOME")
            ?: System.getenv("ANDROID_SDK_ROOT")
            ?: error("缺少 ANDROID_HOME / ANDROID_SDK_ROOT")
        val d8 = File(androidHome, "build-tools")
            .listFiles().orEmpty()
            .filter { File(it, "d8").canExecute() }
            .maxByOrNull { it.name }
            ?.let { File(it, "d8") }
            ?: error("找不到 d8（$androidHome/build-tools）")
        val androidJar = File(androidHome, "platforms/android-36/android.jar")
            .takeIf { it.isFile }
            ?: File(androidHome, "platforms").listFiles().orEmpty()
                .map { File(it, "android.jar") }
                .filter { it.isFile }
                .maxByOrNull { it.parentFile.name }
            ?: error("找不到 android.jar（$androidHome/platforms）")

        val aar = File(layout.buildDirectory.get().asFile, "outputs/aar")
            .listFiles().orEmpty()
            .firstOrNull { it.isFile && it.name.endsWith(".aar") }
            ?: error("找不到 AAR（请先执行 assembleDebug）")

        val work = File(layout.buildDirectory.get().asFile, "plugin-package")
        work.deleteRecursively()
        work.mkdirs()

        val classesJar = File(work, "classes.jar")
        ZipFile(aar).use { zip ->
            val entry = zip.getEntry("classes.jar")
                ?: error("AAR 缺少 classes.jar：${aar.absolutePath}")
            zip.getInputStream(entry).use { input ->
                classesJar.outputStream().use { output -> input.copyTo(output) }
            }
        }

        val dexDir = File(layout.buildDirectory.get().asFile, "plugin-package/dex").apply { mkdirs() }
        val process = ProcessBuilder(
            d8.absolutePath,
            "--release",
            "--min-api",
            "24",
            "--lib",
            androidJar.absolutePath,
            "--output",
            dexDir.absolutePath,
            classesJar.absolutePath,
        ).redirectErrorStream(true).start()
        val d8Output = process.inputStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        check(exit == 0) { "d8 失败（exit=$exit）：\n$d8Output" }
        val dex = File(dexDir, "classes.dex")
        check(dex.isFile && dex.length() > 0) { "d8 未产出 classes.dex：\n$d8Output" }

        val manifest = File(projectDir, "src/main/assets/manifest.json")
        check(manifest.isFile) { "缺少 manifest.json" }

        val distDir = File(layout.buildDirectory.get().asFile, "dist").apply { mkdirs() }
        val outZip = File(distDir, "mcp-server-$pluginVersion.zip")
        ZipOutputStream(outZip.outputStream()).use { zos ->
            for ((name, file) in listOf("manifest.json" to manifest, "classes.dex" to dex)) {
                zos.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        println("plugin_zip=${outZip.absolutePath} bytes=${outZip.length()}")
    }
}

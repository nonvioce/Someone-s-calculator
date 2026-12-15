// 顶层构建脚本只做清理与统一 buildDir；具体配置在 app/build.gradle.kts。
tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

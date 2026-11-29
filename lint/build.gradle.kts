import org.gradle.api.JavaVersion

// 自定义 Lint 规则模块（纯 Java，避免引入 kotlin-jvm 插件与项目 Kotlin 版本耦合）。
// 仅 compileOnly 依赖 lint-api（运行时不打包，lint 在宿主 AGP 进程加载）。
plugins {
    `java-library`
}

dependencies {
    compileOnly(libs.lint.api)
    compileOnly(libs.lint.checks)
    // kotlin-stdlib 跟随项目 Kotlin 版本（= 版本目录里的 kotlin），不单独升级：
    // Kotlin 2.4.x 需要配套的 KSP 2.4.x，而 KSP 目前只到 2.3.14 → 整条工具链被卡在 2.3 线。
    //noinspection GradleDependencyUpdate
    compileOnly(libs.kotlin.stdlib)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

plugins {
    alias(libs.plugins.android.application) apply false
    // ⚠️ AGP 9.0 起**内置 Kotlin 支持**，`org.jetbrains.kotlin.android` 插件不再需要
    //    （见 https://kotl.in/gradle/agp-built-in-kotlin）。Compose 编译器插件仍需单独声明。
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

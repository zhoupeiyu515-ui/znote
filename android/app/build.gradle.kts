import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // ⚠️ 不声明 `org.jetbrains.kotlin.android` —— AGP 9.0 起内置 Kotlin 支持
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * 签名配置来自 `keystore.properties`（**不入库**，见根 `.gitignore`）。
 *
 * - 文件存在 → release 用**专用签名密钥**（`znote-release.jks`）。
 *   专用密钥是 App 内更新的前提：Android 要求覆盖安装必须**同签名**，
 *   而 debug keystore 是 SDK 自动生成的**公开密钥** → 任何人可伪造同签名 APK 覆盖安装。
 * - 文件缺失 → 回落到 debug keystore，保证**无密钥环境（新克隆 / CI）仍可构建**。
 *
 * ⚠️ 换密钥后，已安装的旧签名版本**无法覆盖安装** → 需卸载重装一次（会丢本地数据）。
 */
val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasReleaseKeystore = keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "app.znote"
    // ⚠️ compileSdk 37：最新版 androidx（core-ktx 1.19 / compose-ui 1.12.1）要求 compileSdk ≥ 37。
    //    AGP 9.5 支持的最大 API level 正是 37。
    compileSdk = 37

    defaultConfig {
        applicationId = "app.znote"
        // ⚠️ minSdk 31（Android 12）：对齐 M3 动态取色（Material You 需 API 31+）。
        //    ⚠️ **不是** 因为 trigram —— trigram tokenizer 需 SQLite ≥ 3.34.0，
        //    对应 **Android 14 / API 33**；Android 12/13 自带的是 3.32a，**没有** trigram。
        //    因此本项目在运行期探测 trigram 可用性，不可用时降级为 LIKE 检索
        //    （见 data/ZNoteDb.kt 的 trigramAvailable）。
        minSdk = 31
        // targetSdk 保持 36：compileSdk 只影响「能用哪些 API」，
        // targetSdk 决定「运行时行为」—— 阶段 A 不需要追新行为。
        targetSdk = 36
        // ⚠️ **每次发版必须 +1** —— App 内更新靠比较 versionCode 决定要不要提示更新
        //    （规格见 `docs/SPEC-update.md`）。漏递增 = 用户收不到更新提示。
        versionCode = 2
        versionName = "0.2.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // AGP 9 已移除 android.kotlinOptions，改用 Kotlin DSL 的 compilerOptions
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("znoteRelease") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // material-icons-extended 有 2000+ 图标 → 必须开启 R8 收缩，否则包体巨大
            isMinifyEnabled = true
            isShrinkResources = true
            // ⚠️ 优先用**专用签名密钥**（keystore.properties）；缺失时回落 debug keystore，
            //    以保证无密钥环境仍可构建。
            //    为什么不能一直用 debug keystore：它是 SDK 自动生成的**公开密钥**
            //    （密码固定 `android`）→ 任何人可签出同签名 APK 覆盖安装本应用，
            //    与 D26 的 T3 威胁模型冲突；且 App 内更新依赖签名长期不变。
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("znoteRelease")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    // Material 图标全集 —— D30 决定采用 M3 视觉，官方图标集比自绘更全
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.kotlinx.coroutines.test)
    // JVM 单元测试：Android 的 org.json 在单元测试运行时不可用，需显式引入
    testImplementation(libs.junit)
    testImplementation(libs.json)
}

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

// ---------------------------------------------------------------- Rust core → .so

/**
 * **Rust core 的产物**（`core-bridge/`）—— UniFFI 绑定层。
 *
 * | 用途 | 产物 | 由谁加载 |
 * |---|---|---|
 * | APK | `jniLibs/<abi>/libznote_core_bridge.so` | Android 运行时 `System.loadLibrary` |
 * | JVM 单元测试 | `target/release/znote_core_bridge.dll` | JVM `System.loadLibrary` |
 *
 * ⚠️ **两侧用同一份 Kotlin 绑定**（`src/main/java/uniffi/znote_core_bridge/`，由
 * `tools/gen_bridge_kotlin.py` 生成）—— 差别只有 native 库本身。
 * 所以**单元测试在 JVM 上真调 Rust**（加载 Windows 的 .dll），**不需要真机或模拟器**。
 *
 * ⚠️ **只编译本机已装好的 Rust target** —— 少一个 ABI 就少一个，少装不会导致构建失败。
 * ⚠️ 因此 APK 可能只含 arm64-v8a（个人自用 + 现在的主流真机都是 arm64）。
 */

/** Rust Android target → Android ABI 目录名（Gradle 的 jniLibs 约定）。 */
val rustTargetAbis = mapOf(
    "aarch64-linux-android" to "arm64-v8a",
    "armv7-linux-androideabi" to "armeabi-v7a",
    "x86_64-linux-android" to "x86_64",
    "i686-linux-android" to "x86",
)

/**
 * Rust Android target → NDK 的 target triple。
 *
 * ⚠️ **带 API level**（21）—— NDK 的 clang 靠这个决定链接的系统库版本。
 * ⚠️ 本项目 minSdk = 30 → 用 21 作为编译目标完全够（向下兼容）。
 */
val androidTriples = mapOf(
    "aarch64-linux-android" to "aarch64-linux-android21",
    "armv7-linux-androideabi" to "armv7-linux-androideabi21",
    "x86_64-linux-android" to "x86_64-linux-android21",
    "i686-linux-android" to "i686-linux-android21",
)

/** cargo 可执行文件（Windows 上 rustup 的代理通常不在 PATH 上）。 */
val cargoExe: File = run {
    val candidates = listOfNotNull(
        System.getenv("CARGO_HOME")?.let { File(it, "bin/cargo.exe") },
        System.getenv("CARGO_HOME")?.let { File(it, "bin/cargo") },
        File(System.getProperty("user.home"), ".cargo/bin/cargo.exe"),
        File(System.getProperty("user.home"), ".cargo/bin/cargo"),
    )
    candidates.firstOrNull { it.exists() }
        ?: throw GradleException(
            "找不到 cargo —— Rust core 的 .so 依赖它。\n" +
                "· 装 Rust：https://rustup.rs （然后 rustup target add aarch64-linux-android）\n" +
                "· 若 cargo 已装却找不到：设置用户级环境变量 CARGO_HOME，并**重启终端 / Android Studio**\n" +
                "  （Gradle daemon 继承的是启动时的环境变量 —— 改了不重启就找不到；\n" +
                "  先跑一次 ./gradlew --stop 也可以）。"
        )
}

/** Android SDK 根目录（`local.properties` 的 `sdk.dir`）。 */
val androidSdkDir: File = rootProject.file("local.properties")
    .takeIf { it.exists() }
    ?.let { props ->
        Properties().apply { props.inputStream().use { load(it) } }.getProperty("sdk.dir")
    }
    ?.let { File(it) }
    ?: throw GradleException("找不到 android/local.properties 里的 sdk.dir")

/**
 * **中继更新源地址**（可选）—— 来自 `android/local.properties` 的 `relay.updateUrl`。
 *
 * ⚠️ **不入库**（`local.properties` 在 `.gitignore` 里）—— 中继地址属于环境配置，
 *    不该进版本库、也不该硬编码在源码里。
 * ⚠️ **没配就是空串** → 客户端跳过中继这个候选源（局域网自动发现照常可用），
 *    所以没部署中继也不影响其它路径。
 */
val relayUpdateUrl: String = rootProject.file("local.properties")
    .takeIf { it.exists() }
    ?.let { props ->
        Properties().apply { props.inputStream().use { load(it) } }.getProperty("relay.updateUrl")
    }
    ?.trim()
    ?.trimEnd('/')
    ?: ""

/** NDK 目录（取版本号最大的那个 side-by-side NDK）。 */
val ndkDir: File = File(androidSdkDir, "ndk")
    .listFiles { f: File -> f.isDirectory }
    ?.sortedByDescending { it.name }
    ?.firstOrNull()
    ?: throw GradleException(
        "找不到 NDK（${File(androidSdkDir, "ndk")} 下为空）。" +
            "Rust core 的 .so 需要 NDK 的 clang 来链接 —— " +
            "装法：sdkmanager \"ndk/27.0.12077973\"。"
    )

/** NDK 的 LLVM 工具链目录。 */
val ndkBinDir = File(
    ndkDir,
    "toolchains/llvm/prebuilt/${System.getProperty("os.name").let {
        if (it.startsWith("Windows")) "windows-x86_64" else "linux-x86_64"
    }}/bin"
)

/** Rust workspace 根（`core-bridge` 的上一级）。 */
val rustWorkspaceDir = rootProject.file("..").canonicalFile
val rustBridgeDir = File(rustWorkspaceDir, "core-bridge")

/**
 * 生成 `core-bridge/.cargo/config.toml` —— **路径不硬编码**。
 *
 * ⚠️ 为什么用 `clang.exe` 而不是 NDK 自带的 `aarch64-linux-android21-clang.cmd`：
 * `.cmd` 是批处理脚本，cargo 用 `CreateProcess` 直接 spawn 会失败
 * （"不是有效的 Win32 应用程序"）。`clang.exe` 才是真可执行文件，
 * 目标架构通过 `--target=` 传给 linker。
 *
 * ⚠️ **`strip=none` 是硬要求**：UniFFI 的 metadata 存在 `.symtab` 里，
 * 而 workspace 的 release profile 是 `strip = true` → 剥掉后
 * `uniffi-bindgen` 读不到 metadata（"No UniFFI metadata found"）。
 * 运行时不需要 metadata（只有**生成绑定**时需要），但我们要用同一份 .so 生成绑定。
 */
val generateRustCargoConfig = tasks.register("generateRustCargoConfig") {
    // ⚠️ 下面这些必须是**普通值**（File / String / Map）—— 配置缓存不允许
    //    task 的执行体引用 Gradle 对象（layout / Provider / 脚本级 lazy）。
    val ndkBin = ndkBinDir
    val configFile = File(layout.buildDirectory.get().asFile, "rustCargoConfig.toml")
    val abiMap = rustTargetAbis
    // ⚠️ **必须在配置块内取值** —— 写在 doLast 里等于让闭包捕获脚本实例，
    //    配置缓存存盘时会报 "cannot serialize Gradle script object references"。
    val triples = androidTriples
    inputs.dir(ndkBinDir)
    outputs.file(configFile)
    notCompatibleWithConfigurationCache("需要读 NDK 目录并写文件到源码树")
    doLast {
        configFile.parentFile.mkdirs()
        val targets = abiMap.keys.map { target ->
            val triple = triples.getValue(target)
            """
            [target.$target]
            linker = "${File(ndkBin, "clang.exe").invariantSeparatorsPath}"
            ar = "${File(ndkBin, "llvm-ar.exe").invariantSeparatorsPath}"
            rustflags = ["-C", "link-arg=--target=$triple", "-C", "strip=none"]
            """.trimIndent()
        }
        // ⚠️ **宿主（Windows）库静态链接 CRT** —— 否则它依赖 `VCRUNTIME140.dll`，
        //    而 JVM 进程加载它时可能找不到那个 MSVC 运行时
        //    （症状：`UnsatisfiedLinkError: 找不到指定的模块`）。
        //    静态化后宿主库自包含，JVM 直接能加载。
        val hostSection = """
            [target.x86_64-pc-windows-msvc]
            rustflags = ["-C", "target-feature=+crt-static"]
            """.trimIndent()
        configFile.writeText((targets + listOf(hostSection)).joinToString("\n\n"))
        logger.lifecycle("已生成 ${configFile.path}")
    }
}

/** 交叉编译 Android 的 `.so`（每个已安装 target 一个 ABI）。 */
val buildRustAndroidLibs = tasks.register("buildRustAndroidLibs") {
    dependsOn(generateRustCargoConfig)
    val cargo = cargoExe.absolutePath
    val workspace = rustWorkspaceDir
    val abiMap = rustTargetAbis
    val triples = androidTriples
    val ndkBin = ndkBinDir
    val cargoConfigFile = File(layout.buildDirectory.get().asFile, "rustCargoConfig.toml")
    val outDir = File(layout.buildDirectory.get().asFile, "rustLibs")
    // ⚠️ 同上：路径必须在配置块内算好，doLast 里不能碰 `layout`（Gradle 对象）
    val unstrippedRoot = File(layout.buildDirectory.get().asFile, "rustLibsUnstripped")
    inputs.dir(rustBridgeDir)
    outputs.dir(outDir)
    notCompatibleWithConfigurationCache("需要执行 cargo 交叉编译")
    doLast {
        // 执行期探测已安装的 Rust target —— 少装一个 ABI 就少编一个，
        // 不能因为网络原因没装齐就让整个构建挂掉。
        // ⚠️ 读 **rustup 的 toolchain 目录**而不是跑 `rustup target list` ——
        //    后者要求 rustup 在 PATH 上（Windows 上通常不在）。
        val rustupHome = System.getenv("RUSTUP_HOME")
            ?: File(System.getProperty("user.home"), ".rustup").absolutePath
        val installed = File(rustupHome, "toolchains").listFiles()
            ?.flatMap { tc -> File(tc, "lib/rustlib").listFiles()?.toList().orEmpty() }
            ?.map { it.name }
            ?.toSet()
            .orEmpty()
        val targets = abiMap.keys.filter { it in installed }
        if (targets.isEmpty()) {
            throw GradleException(
                "本机没有装任何 Rust Android target。装一个：\n" +
                    "  rustup target add aarch64-linux-android\n" +
                    "（其余：armv7-linux-androideabi / x86_64-linux-android / i686-linux-android）"
            )
        }
        targets.forEach { target ->
            val abi = abiMap.getValue(target)
            val dest = File(outDir, abi)
            dest.mkdirs()
            logger.lifecycle("编译 Rust core → $abi（$target）")
            // ⚠️ **cc-rs 的 C 编译器必须显式给**（环境变量形式）——
            //    `[target.X]` 段里的 linker 设置**不会**变成环境变量，
            //    而 cc-rs 会去找 `<target>-clang`（NDK 里叫 `aarch64-linux-android21-clang`，
            //    是 Unix 脚本 / `.cmd` 批处理，Windows 上都不能被直接 spawn）。
            //    → 用真正的 `clang.exe` + `--target=` 参数（CFLAGS）。
            val clang = File(ndkBin, "clang.exe").absolutePath
            val ar = File(ndkBin, "llvm-ar.exe").absolutePath
            val envKey = target.replace('-', '_')
            val triple = triples.getValue(target)
            val builder = ProcessBuilder(
                cargo, "--config", cargoConfigFile.absolutePath,
                "build", "--release", "--target", target,
            )
                .directory(workspace)
                .redirectErrorStream(true)
            builder.environment().apply {
                put("CC_$envKey", clang)
                put("CFLAGS_$envKey", "--target=$triple")
                put("AR_$envKey", ar)
                put("CARGO_TARGET_${envKey.uppercase()}_LINKER", clang)
            }
            val proc = builder.start()
            val log = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            if (code != 0) {
                throw GradleException("cargo build --target $target 失败：\n$log")
            }
            val so = File(
                workspace,
                "target/$target/release/libznote_core_bridge.so",
            )
            if (!so.exists()) {
                throw GradleException("没找到产物：${so.path}")
            }
            // ⚠️ **两份产物**：
            //   - `rustLibsUnstripped/`：**不剥离** —— UniFFI 的 metadata 在 `.symtab` 里，
            //     剥离后 `uniffi-bindgen` 读不到（"No UniFFI metadata found"）→ 生成绑定用这份。
            //   - `rustLibs/`：**剥离** —— 打进 APK。未剥离的 .so 是 4.5MB/ABI，
            //     剥离后 0.5MB → APK 小 16MB（对「应用内更新」下载体积影响很大）。
            val unstrippedDir = File(unstrippedRoot, abi)
            unstrippedDir.mkdirs()
            so.copyTo(File(unstrippedDir, "libznote_core_bridge.so"), overwrite = true)

            val stripped = File(dest, "libznote_core_bridge.so")
            so.copyTo(stripped, overwrite = true)
            val stripTool = File(ndkBin, "llvm-strip.exe")
            if (stripTool.exists()) {
                val p = ProcessBuilder(stripTool.absolutePath, "--strip-unneeded", stripped.absolutePath)
                    .redirectErrorStream(true)
                    .start()
                val log = p.inputStream.bufferedReader().readText()
                if (p.waitFor() != 0) {
                    throw GradleException("llvm-strip 失败（$abi）：" + log)
                }
            }
        }
    }
}

/**
 * `uniffi-bindgen` 可执行文件（装 UniFFI CLI 时附带）。
 *
 * ⚠️ Windows 上 rustup 的代理通常不在 PATH 上 → 从 `CARGO_HOME` / `~/.cargo/bin` 找。
 */
val uniffiBindgenExe: File = run {
    val candidates = listOfNotNull(
        System.getenv("CARGO_HOME")?.let { File(it, "bin/uniffi-bindgen.exe") },
        System.getenv("CARGO_HOME")?.let { File(it, "bin/uniffi-bindgen") },
        File(System.getProperty("user.home"), ".cargo/bin/uniffi-bindgen.exe"),
        File(System.getProperty("user.home"), ".cargo/bin/uniffi-bindgen"),
    )
    candidates.firstOrNull { it.exists() }
        ?: throw GradleException(
            "找不到 uniffi-bindgen —— Kotlin 绑定要靠它从 .so 里生成。" +
                "装法：cargo install uniffi --version 0.32.2 --features cli"
        )
}

/**
 * 从刚编出的 `.so` **生成 Kotlin 绑定**。
 *
 * ⚠️ **生成物放 build 目录、不进仓库** —— 每次构建都重新生成，
 *    所以 Rust 侧改了导出函数，Kotlin 侧**不可能漂移**。
 * ⚠️ 需要 `.so` 里带 UniFFI metadata —— 所以交叉编译必须 `strip=none`
 *    （metadata 在 `.symtab` 里，见上面 generateRustCargoConfig 的说明）。
 */
val generateRustKotlinBindings = tasks.register("generateRustKotlinBindings") {
    dependsOn(buildRustAndroidLibs)
    val bindgen = uniffiBindgenExe.absolutePath
    // ⚠️ 用**未剥离**的那份 —— UniFFI metadata 在 `.symtab` 里，剥离后读不到
    val soFile = File(
        layout.buildDirectory.get().asFile,
        "rustLibsUnstripped/arm64-v8a/libznote_core_bridge.so",
    )
    val outDir = File(layout.buildDirectory.get().asFile, "generated/rustKotlin")
    inputs.file(soFile)
    outputs.dir(outDir)
    notCompatibleWithConfigurationCache("需要执行 uniffi-bindgen 写生成物")
    doLast {
        outDir.deleteRecursively()
        outDir.mkdirs()
        // 用哪个 ABI 的 .so 生成都行 —— metadata 与架构无关（这里固定用 arm64）。
        val proc = ProcessBuilder(
            bindgen, "generate",
            "--library", soFile.absolutePath,
            "--language", "kotlin",
            "--out-dir", outDir.absolutePath,
            "--no-format",
        )
            .redirectErrorStream(true)
            .start()
        val log = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        if (code != 0) {
            throw GradleException("uniffi-bindgen 生成 Kotlin 绑定失败：" + log)
        }
        logger.lifecycle("已生成 Kotlin 绑定 → ${outDir.absolutePath}")
    }
}

/** 编译**宿主平台**的 native 库 —— 给 JVM 单元测试用（Android 的 .so 是 ELF，JVM 加载不了）。 */
val buildRustHostLib = tasks.register("buildRustHostLib") {
    // cargo 会读 `core-bridge/.cargo/config.toml` → 必须显式声明依赖，
    // 否则 Gradle 检测到「隐式依赖」而报错（且可能用旧配置构建）。
    dependsOn(generateRustCargoConfig)
    val cargo = cargoExe.absolutePath
    val workspace = rustWorkspaceDir
    val cargoConfigFile = File(layout.buildDirectory.get().asFile, "rustCargoConfig.toml")
    val outDir = File(layout.buildDirectory.get().asFile, "rustHostLib")
    inputs.dir(rustBridgeDir)
    outputs.dir(outDir)
    notCompatibleWithConfigurationCache("需要执行 cargo 编译宿主库")
    doLast {
        logger.lifecycle("编译 Rust core → 宿主库（供 JVM 单元测试）")
        val proc = ProcessBuilder(
            cargo, "--config", cargoConfigFile.absolutePath,
            "build", "--release", "-p", "core-bridge",
        )
            .directory(workspace)
            .redirectErrorStream(true)
            .start()
        val log = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        if (code != 0) {
            throw GradleException("cargo build -p core-bridge 失败：\n$log")
        }
        // ⚠️ **必须按扩展名精确匹配** —— `target/release` 里同名文件还有
        //    `.d`（依赖信息）、`.rlib`、`.dll.lib`、`.pdb` 等，
        //    只按前缀匹配会选中 `.d`（那不是库文件）。
        val hostExts = listOf("dll", "so", "dylib")
        val lib = File(workspace, "target/release")
            .listFiles { f: File -> f.name.startsWith("znote_core_bridge") && f.extension in hostExts }
            ?.firstOrNull()
            ?: throw GradleException(
                "没找到宿主产物（target/release/znote_core_bridge.{dll,so,dylib}）"
            )
        val dest = File(outDir, lib.name)
        dest.parentFile.mkdirs()
        lib.copyTo(dest, overwrite = true)
    }
}

android {
    namespace = "app.znote"
    // ⚠️ compileSdk 37：最新版 androidx（core-ktx 1.19 / compose-ui 1.12.1）要求 compileSdk ≥ 37。
    //    AGP 9.5 支持的最大 API level 正是 37。
    compileSdk = 37

    defaultConfig {
        applicationId = "app.znote"
        // ⚠️ minSdk 30（Android 11）。
        //    ⚠️ **不是** 因为 trigram —— trigram tokenizer 需 SQLite ≥ 3.34.0，
        //    对应 **Android 14 / API 33**；Android 11/12/13 自带的是 3.28 / 3.32a，**都没有** trigram。
        //    因此本项目在运行期探测 trigram 可用性，不可用时降级为 LIKE 检索
        //    （见 data/ZNoteDb.kt 的 trigramAvailable）—— **Android 12/13 同样走这条降级路径**。
        //    V2.21：原为 31（理由是「对齐 M3 动态取色」），但该理由已随 D35 失效
        //    （Material You 动态取色已弃用，改固定品牌色板）+ V2.11 移除 Modifier.blur
        //    → 代码已无 API 31+ 硬依赖，故降到 30 以覆盖 Android 11 设备。
        //    代价：Android 11 无系统侧滑返回动画（走传统返回键），其余无差异。
        minSdk = 30
        // ⚠️ 数据层 instrumented 测试（`src/androidTest`）—— `NoteStore` 的 SQL / 删除恢复 /
        //    搜索 / 导入写库依赖真实 Android SQLite，JVM 单测无法执行。
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // targetSdk 保持 36：compileSdk 只影响「能用哪些 API」，
        // targetSdk 决定「运行时行为」—— 阶段 A 不需要追新行为。
        targetSdk = 36
        // ⚠️ **每次发版必须 +1** —— App 内更新靠比较 versionCode 决定要不要提示更新
        //    （规格见 `docs/SPEC-update.md`）。漏递增 = 用户收不到更新提示。
        // V2.20：更新通道免配置（自动发现 + 多源）+ INTERNET 权限
        // V2.21：递增到 8 —— 真机验证「发现新版本 → 下载 → 校验 → 安装」全链路
        // V2.22：递增到 9 —— 验证**应用内**的完整升级链路（v8 → v9），
        //        重点是「系统安装确认页会不会真的被拉起来」（V2.21 的缺陷 ①）
        // V2.24：递增到 10 —— **自己构造 CONFIRM_INSTALL Intent**（系统的 EXTRA_INTENT
        //        在 vivo 上拉不起来，实测见下）；v10 装在手机上、v11 作为待装新版
        // V2.24：递增到 11 —— 作为**待装的新版**，走真实升级路径（v10 → v11）
        // V2.24：递增到 12 —— **修复「下载后文件丢失 → FileNotFoundException 崩进程」**
        //        （真机 crash buffer 实测）+ 自建 CONFIRM_INSTALL Intent + 失败可见
        // V2.25：递增到 17 —— **阶段 B 地基三件套**（删除语义按 D27 读法 A' 重写 +
        //        NavHost 导航骨架 + 删除→撤销→回收站→恢复闭环）
        // V2.82：递增到 18 —— **界面问题一批修复**（返回上一级 / 弹层实底 / 自建 Snackbar /
        //        底栏 ripple / 更新屏重排 / 文案）；作为 0.18.0 发布给真机走一次更新
        // V2.102：20 —— 黑白墨稿视觉换代（D70）+ 底栏 D 款 + 弹层 / 转场收口 → 0.20.0
        // V2.110：21 —— 黑白墨稿全量对齐（V2.103–V2.108 逐屏 / 组件 / token）+ 预测性返回圆角（D71）→ 0.21.0
        // V2.112：22 —— 0.21.1：含 V2.111 返回动画统一（缩小）+ 真机 0.21.0 两个观感修复（底栏线框 / 我的页行高）
        // V2.116：23 —— 0.22.0：V2.113–V2.115 设计稿 27 屏对照缺口补齐（搜索高亮 / 动效档位 / 详情分段 /
        //        属性编辑 / 类型色 / 提前提醒 / 窗口时长 / 笔记动作 / 存储管理 / 回收站清删 D73 /
        //        剪贴板建议 / 底栏 tab 统一左右平移）
        // V2.119：24 —— 0.23.0：V2.118 界面批修（待整理顶部 / Snackbar 4 秒顶替 / 今日「计划」空态去按钮 /
        //        「收集箱」→「待整理」/ 全部屏时间线锚点 ±3 天 + 「M 月 ▾」年月日选择器 + 同状态不出点 +
        //        段标相对词 + 卡片左缘条 / 「记一条」草稿）
        // V2.126：25 —— 0.24.0：V2.120–V2.125（V2.120 草稿光标落末尾 / V2.121 侧滑返回手感 D76 /
        //        V2.122 记一条改对话框式输入条 D77 / V2.123 UX 走查缺陷修复 Fix 1–10 /
        //        V2.124 owner 11 条产品决策 / V2.125 底栏直接跳转无转场 D78）
        // V2.127：26 —— 0.24.1：三条路径阻断修复（A 待办勾选框 / B 详情页日期统一 TimelineDatePickerDialog /
        //        C 今日屏空态区分「有 N 条在计划里」）
        versionCode = 26
        versionName = "0.24.1"

        // ⚠️ **中继更新源地址**（SPEC-update §4.6）—— 从 `local.properties` 读，
        //    **不硬编码在源码里**（地址会变，且不该进版本库）。
        //    没配 → 空串 → 客户端跳过中继这个候选源（局域网自动发现照常可用）。
        buildConfigField("String", "RELAY_UPDATE_URL", "\"${relayUpdateUrl}\"")
    }

    buildFeatures {
        compose = true
        // ⚠️ BuildConfig —— 承载上面那个中继地址（AGP 8 起默认关闭）。
        buildConfig = true
    }

    // Rust core 的 `.so`（每个 ABI 一个目录）—— 由 buildRustAndroidLibs 生成
    // ⚠️ 必须给**具体路径**而不是 Provider —— AGP 9 不允许把 Provider 加进 SourceSet API
    //    （它无法判断该目录是「生成物（只读）」还是「静态源（可写）」）。
    sourceSets.getByName("main") {
        jniLibs.srcDir(File(layout.buildDirectory.get().asFile, "rustLibs"))
        // UniFFI 生成的 Kotlin 绑定（**每次构建重新生成** → 不会与 Rust 漂移）
        // ⚠️ 必须用 `kotlin.srcDir` —— AGP 9 的 `java.srcDir` **只对 Java 生效**，
        //    Kotlin 源要走 `kotlin` 源集（否则编译报 "Unresolved reference 'uniffi'"）。
        kotlin.srcDir(File(layout.buildDirectory.get().asFile, "generated/rustKotlin"))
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
    // NavHost —— 阶段 B 的导航骨架（SPEC-ui §5 差距 #1）
    implementation(libs.androidx.navigation.compose)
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

    // ⚠️ JNA 的 **aar** 变体 —— Android 端必须用它（jar 变体的 native 库不含 Android 平台支持）。
    //    UniFFI 生成的 Kotlin 绑定靠 JNA 做 `Native.register`。
    implementation(libs.jna) {
        artifact { type = "aar" }
    }

    testImplementation(libs.kotlinx.coroutines.test)
    // JVM 单元测试侧用 **jar** 变体（单元测试跑在 JVM 上，不是 Android）→ 同一坐标的默认变体
    testImplementation(libs.jna)
    // JVM 单元测试：Android 的 org.json 在单元测试运行时不可用，需显式引入
    testImplementation(libs.junit)
    testImplementation(libs.json)

    // instrumented 测试（数据层 NoteStore —— 真实 SQLite / 迁移语义，见 src/androidTest）
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

/**
 * 打包 `.so` 前必须先交叉编译。
 *
 * ⚠️ `preBuild` 依赖它 —— 否则 APK 里没有 native 库，
 * 运行期 `System.loadLibrary` 直接 `UnsatisfiedLinkError`。
 */
tasks.named("preBuild") {
    dependsOn(buildRustAndroidLibs, generateRustKotlinBindings)
}

/**
 * JVM 单元测试**真调 Rust** —— 加载宿主平台的 native 库。
 *
 * ⚠️ Android 的 `.so` 是 ELF，JVM 加载不了 → 这里用同一份 Kotlin 绑定 +
 * 宿主平台的 `.dll`（Windows）/ `.so`（Linux/macOS）。
 * 绑定代码完全相同 → 测出来的就是 APK 里跑的那套逻辑。
 */
tasks.withType<Test>().configureEach {
    dependsOn(buildRustHostLib)
    val hostLibDir = File(layout.buildDirectory.get().asFile, "rustHostLib").absolutePath
    systemProperty(
        "java.library.path",
        hostLibDir + File.pathSeparator + System.getProperty("java.library.path"),
    )
    // ⚠️ **UniFFI 的库路径覆盖** —— JNA 按 `jna.library.path` → `java.library.path` 找，
    //    在 Gradle 的 test worker 里这条链不可靠（症状：UnsatisfiedLinkError
    //    「找不到指定的模块」）。UniFFI 生成的绑定支持直接给绝对路径：
    //    系统属性 `uniffi.component.<crate>.libraryOverride`。
    systemProperty(
        "uniffi.component.znote_core_bridge.libraryOverride",
        File(hostLibDir, "znote_core_bridge.dll").absolutePath,
    )
    // 让测试里能拿到「Rust 是否真的被调用」的证据
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
    }
}

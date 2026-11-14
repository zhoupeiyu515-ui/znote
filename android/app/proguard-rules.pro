# 阶段 A 不开启混淆（isMinifyEnabled = false），此文件为占位。
# 阶段 B/C 接入 Rust core（UniFFI）后，需要在此保留 JNI/UniFFI 反射相关的 keep 规则。

# ---- UniFFI + JNA（Rust core 桥接层）----
#
# ⚠️ **2026-11-13 真机崩溃的根因** —— release 构建开了 R8（`isMinifyEnabled = true`），
#    而 UniFFI 生成的绑定里有一堆 `com.sun.jna.Structure` 子类
#    （`RustBuffer` / `ForeignBytes` / `UniffiRustCallStatus` / `UProperty` …）。
#    **JNA 通过反射读这些类的字段**（`@Structure.FieldOrder` + `@JvmField`）→
#    R8 把字段裁剪/改名 → 运行时 JNA 找不到字段 →
#    `UnsatisfiedLinkError: Can't obtain peer field ID for class com.sun.jna.Pointer`
#    → **App 每次启动都崩**（数据库建完就死）。
#
# ⚠️ 之前没暴露的原因：V2.18 时代的导出只有 String 进出，**根本没走到 Structure 那条路**；
#    V2.25 新增了结构体/字节缓冲相关的导出 → 才踩到。
#
# 依据：UniFFI 官方「Using UniFFI in Android apps」给出的 JNA 后端 keep 规则。

# 生成的绑定整体保留（体量很小，不影响包体积）
-keep class uniffi.** { *; }

# JNA 的结构体子类：字段必须原样保留（JNA 靠反射按名字读）
-keepclassmembers class * extends com.sun.jna.Structure { *; }
-keepclassmembers class * {
    @com.sun.jna.Structure$FieldOrder <fields>;
}

# JNA 自身（它自带部分 consumer rules，这里补全）
-keep class com.sun.jna.** { *; }
-dontwarn com.sun.jna.**

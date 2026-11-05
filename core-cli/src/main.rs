//! Z-Note `core-cli` —— 核心的命令行封装。
//!
//! **这个二进制不是一次性脚手架**，它有三个长期职责：
//!
//! 1. **同步内核测试驱动器**（最关键）：驱动两个「假设备」互相写入，
//!
//!    验证同字段并发 / 跨字段并发 / 删除 vs 编辑 / 离线恢复 / 时钟回拨
//!    ——这是验证同步内核是否成立的关键一步（见 `docs/HANDOFF.md` 步骤 4）。
//! 2. **桌面入口**：将来的「桌面端」只做这个 CLI 的 GUI 外壳，
//!
//!    不重复实现 core 里的任何规则。
//! 3. **iOS 复用的入口**：Swift 侧通过 NDK 调用同一份 core，CLI 是其等价物。
//!
//! 另有一项辅助职责：**导出黄金向量**（`vectors` 子命令）——
//! 让其他语言的实现（当前是 Android 侧的 Kotlin）能对着 Rust 的权威输出做等价性断言。

mod vectors;

use core_model::LamportClock;

fn main() {
    let args: Vec<String> = std::env::args().collect();

    match args.get(1).map(String::as_str) {
        Some("vectors") => match args.get(2).map(String::as_str) {
            Some("typedef") => {
                let out = vectors::typedef_vectors();
                println!("{out}");
            }
            _ => {
                eprintln!("用法: core-cli vectors typedef");
                std::process::exit(2);
            }
        },
        _ => print_help(),
    }
}

fn print_help() {
    let mut clock = LamportClock::new();
    clock.next_lamport();

    println!("core-cli {} — 骨架，尚未实现子命令", env!("CARGO_PKG_VERSION"));
    println!("当前 lamport: {}", clock.current());
    println!();
    println!("子命令：");
    println!("  vectors typedef   导出类型定义的黄金向量（JSON，stdout）");
    println!("  sync-sim          两个假设备 + 假中继，跑同步内核验证（计划中）");
    println!("  note              直接读写本地库（将来的桌面入口，计划中）");
    println!();
    println!("详见 docs/HANDOFF.md");
}

//! 对比度审计门禁 —— 接进 `cargo test`。
//!
//! **为什么要它**：`docs/SPEC-ui.md:377` 写着「对比度 | 由**固定色板**保证 ——
//! 改色必须自己核」，但「自己核」是**口头纪律**。`docs/design-tokens.json` 有
//! **85 个色 token × 深浅两套 = 170 个值**（`docs/TASKS.md` T-P1-01），
//! 靠人眼必漏；而 `core-cli/tests/tokens.rs` 的 24 条断言只管「JSON 与 Kotlin
//! 逐值相等」，**零对比度断言** —— 它管「两端一样不一样」，不管「看得清看不清」。
//!
//! 实现：调用 `tools/check_contrast.py`（Python，无第三方依赖）。
//!
//! ⚠️ **Python 不可用时必须显式失败，不能静默跳过** —— 与
//! `core-cli/tests/docs_consistency.rs` 的处理**刻意不同**：
//!
//! - 文档门禁跳过是安全的（文档漂移不会让构建产物出错）；
//! - **对比度门禁跳过是危险的** —— 它一旦静默跳过，就再没有东西盯着
//!   「改色导致文字看不清」这件事，而门禁**自己**静静放过漂移是最坏的失败模式
//!   （V2.44 的教训）。所以这里用 `panic!` 明确报错，**不 return**。
//!
//! **反向验证要求**：改这个门禁的检查逻辑后，必须注入不达标 token 确认它会红
//! （见 `docs/CHANGES-2026-11-22-contrast-gate.md` §6）。
//!
//! ⚠️ **门禁里不跑 `cargo test`** —— 本测试会被 `cargo test` 调起，
//! 若门禁里再跑 `cargo test` 就是**无限递归**
//! （同 `tools/check_docs_consistency.py` 里记录的坑）。

use std::path::PathBuf;
use std::process::Command;

fn repo_root() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("core-cli 的父目录应是仓库根")
        .to_path_buf()
}

/// 跑 Python 脚本 → `(退出码, stdout, stderr)`。
///
/// ⚠️ Python 缺失时 **panic**（不静默跳过）—— 见模块文档的说明。
fn run_script(script: &PathBuf, args: &[&str]) -> (Option<i32>, String, String) {
    let root = repo_root();
    let output = Command::new("python")
        .arg(script)
        .args(args)
        .current_dir(&root)
        .output()
        .unwrap_or_else(|e| {
            panic!(
                "对比度门禁无法启动 python（{}）—— **门禁不能静默跳过**。\n\
                 请安装 Python 3 并确保 `python` 在 PATH 上，或把该门禁从 \
                 `cargo test` 链路里显式摘掉（并在本文件里注明）。\n\
                 脚本：{}",
                e,
                script.display()
            )
        });
    (
        output.status.code(),
        String::from_utf8_lossy(&output.stdout).to_string(),
        String::from_utf8_lossy(&output.stderr).to_string(),
    )
}

#[test]
fn contrast_gate_all_green() {
    let root = repo_root();
    let script = root.join("tools").join("check_contrast.py");
    assert!(script.exists(), "门禁脚本不存在：{}", script.display());

    let (code, stdout, stderr) = run_script(&script, &[]);

    assert!(
        code == Some(0),
        "对比度门禁未通过（退出码 {:?}）。\n\
         —— 有配对不达标：改**唯一落点** `docs/design-tokens.json`，\n\
         再跑 `python tools/gen_color_kt.py && python tools/gen_html_css.py`。\n\
         ⚠️ 禁止为了让门禁过而放宽阈值或删断言。\n\
         --- stdout ---\n{}\n--- stderr ---\n{}",
        code,
        stdout,
        stderr
    );

    // 门禁自身的健全性：它必须真的做了检查（防止脚本被改成空转而假绿）。
    assert!(
        stdout.contains("[contrast-gate] pairs="),
        "门禁输出里没有「[contrast-gate] pairs=」计数 —— 脚本可能没在跑检查。\n{}",
        stdout
    );
}

/// **门禁自检** —— 证明脚本自己的 alpha 合成与 WCAG 算式是对的。
///
/// ⚠️ 这一条比「门禁全绿」更重要：若脚本的合成算错了，它会**带着错误的算式**
/// 报出「全绿」—— 那样门禁就永远不会红。参考值取自 **WCAG 官方锚点**
/// （`#767676`→白 = 4.54:1 等）与 `docs/DESIGN-ui.md` §1.1 记录的实测值。
#[test]
fn contrast_gate_self_test_compositing_and_wcag() {
    let root = repo_root();
    let script = root.join("tools").join("check_contrast.py");

    let (code, stdout, stderr) = run_script(&script, &["--self-test"]);

    assert!(
        code == Some(0),
        "对比度门禁自检未通过（退出码 {:?}）—— 脚本自己的 alpha 合成或 WCAG 算式有问题。\n\
         --- stdout ---\n{}\n--- stderr ---\n{}",
        code,
        stdout,
        stderr
    );

    assert!(
        stdout.contains("self-test:"),
        "自检输出格式异常 —— 脚本可能被改坏了。\n{}",
        stdout
    );
}

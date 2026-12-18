//! 文档一致性门禁 —— 接进 `cargo test`。
//!
//! **为什么要它**：项目里「同一事实被两处各自维护」造成过大量漂移
//! （屏数 / 路由数 / 测试数 / 决策编号 / 失效路径 / 断链）。
//! 手工记忆同步不可靠 → 把检查做成**已在跑的命令链**里的一环：
//! `cargo test` 一旦变红，就是文档漂了。
//!
//! 实现：调用 `tools/check_docs_consistency.py`（Python，无第三方依赖）。
//! Python 不可用时**跳过**而不是失败 —— 门禁不该在没装 Python 的机器上把构建搞挂。
//!
//! **反向验证要求**：改这个门禁的检查逻辑后，必须注入漂移确认它会红
//! （见 `docs/AUDIT-docs-2026-11-21.md` §5.2）。首版门禁曾因正则写错而**静默放过一半漂移**。

use std::path::PathBuf;
use std::process::Command;

fn repo_root() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("core-cli 的父目录应是仓库根")
        .to_path_buf()
}

#[test]
fn 文档一致性门禁_全绿() {
    let root = repo_root();
    let script = root.join("tools").join("check_docs_consistency.py");
    assert!(script.exists(), "门禁脚本不存在：{}", script.display());

    let out = match Command::new("python")
        .arg(&script)
        .current_dir(&root)
        .output()
    {
        Ok(o) => o,
        Err(e) => {
            // Python 不可用 → 跳过（不把构建搞挂）
            eprintln!("跳过文档一致性门禁（python 不可用：{}）", e);
            return;
        }
    };

    let stdout = String::from_utf8_lossy(&out.stdout);
    let stderr = String::from_utf8_lossy(&out.stderr);

    assert!(
        out.status.success(),
        "文档一致性门禁未通过（退出码 {:?}）。\n--- stdout ---\n{}\n--- stderr ---\n{}",
        out.status.code(),
        stdout,
        stderr
    );

    // 门禁自身的健全性：它必须真的做了检查（防止脚本被改成空转而假绿）
    assert!(
        stdout.contains("项检查"),
        "门禁输出里没有「项检查」计数 —— 脚本可能没在跑检查。\n{}",
        stdout
    );
}

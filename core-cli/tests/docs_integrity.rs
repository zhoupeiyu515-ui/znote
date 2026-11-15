//! 决策文档的完整性测试 —— **编号不许被批量损坏**。
//!
//! ## 背景：一次真实事故
//!
//! 2026-11-15 的审计发现 commit `fa69e44` 把 [`docs/DESIGN-decisions.md`](../../docs/DESIGN-decisions.md)
//! 里的 **237 行**做了「字符 `3` → 字符 `.`」的等长批量替换：
//!
//! ```text
//! | D3  | 主端 | …      →  | D.  | 主端 | …
//! | D13 | 仲裁 | …      →  | D1. | 仲裁 | …
//! | D23 | 仲裁比较器 | … →  | D2. | 仲裁比较器 | …
//! ### D38 · 一级导航 …   →  ### D.8 · 一级导航 …
//! Material Design 3      →  Material Design .
//! minSdk = 31            →  minSdk = .1
//! ```
//!
//! 后果：D30–D38 全部编号损坏，**36 个文件约 220 处交叉引用**（`CLAUDE.md`、
//! `PRODUCT-plan.md`、`CHANGELOG.md`、`SPEC-screens.md` 以及 14 个 Kotlin/Rust 文件的注释）
//! 指向空锚点 —— 以后查「为什么这样设计」就查不到了。
//!
//! ## 为什么这个测试值得存在
//!
//! **这种损坏不影响编译、不影响单元测试、不影响 clippy** —— 没有任何常规门禁能发现它。
//! 它只在**语义层**坏掉：编号还在那个位置，只是编号错了。
//!
//! 所以必须有一条**专门盯它**的断言 —— 与 `tokens.rs`（盯色板漂移）同一个思路：
//! **让「会悄悄漂移的东西」有一个会变红的地方。**
//!
//! ## 三条断言
//!
//! 1. D30–D38 的决策标题必须逐个存在（缺一个 = 编号被批量改写过）。
//! 2. 全文必须仍含足量数字 `'3'`（损坏版本会是 0）。
//! 3. 不得出现损坏后的特征形态（`### D.0`、`D.1` 等）。

use std::fs;
use std::path::{Path, PathBuf};

fn repo_root() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .parent()
        .expect("core-cli 的父目录应是仓库根")
        .to_path_buf()
}

fn decisions_doc() -> String {
    let path = repo_root().join("docs/DESIGN-decisions.md");
    fs::read_to_string(&path).unwrap_or_else(|e| panic!("读不到 {}: {e}", path.display()))
}

/// D30–D38 的标题必须齐全。
///
/// ⚠️ **为什么是 30–38**：这九条是「设计即数据」之后的全部决策 ——
///    D30 视觉反转、D31 差异化共存、D32 明文出设备、D33 空间画布、
///    D34 应用内更新、D35 视觉体系定案、D36 采纳外部 PRD、D37 语音转写、
///    D38 一级导航。**它们被引用得最密集**（见 `CLAUDE.md` §1.3 约束 16–19）。
///
/// ⚠️ **函数名保持 snake_case 的 ASCII** —— 中文标识符会触发 `non_snake_case`
///    警告，而 CI 的门禁是 `clippy -D warnings` → **警告即失败**。
///    （测试名可以用中文，那不受此限。）
#[test]
fn decisions_d30_to_d38_headings_present() {
    let doc = decisions_doc();

    for n in 30u32..=38 {
        let needle = format!("### D{n} ");
        assert!(
            doc.contains(&needle),
            "决策文档缺少 `{needle}` —— 编号可能被批量损坏（事故：2026-11-15 的 fa69e44）"
        );
    }
}

/// 全文必须仍含足量数字 `'3'`。
///
/// 损坏版本（字符 `3` 全被替换成 `.`）里这个计数是 **0**；
/// 正常版本是 **372**。阈值取 100 —— 留足余量，仍能抓住整类事故。
#[test]
fn digit_three_count_is_healthy() {
    let doc = decisions_doc();
    let count = doc.chars().filter(|c| *c == '3').count();

    assert!(
        count >= 100,
        "决策文档里数字 '3' 只有 {count} 处（正常约 370）—— \
         疑似发生了批量字符替换（事故：2026-11-15 的 fa69e44）"
    );
}

/// 不得出现损坏后的特征形态。
///
/// 损坏后 `D30` → `D.0`、`D31` → `D.1`、……、`D38` → `D.8`。
/// 注意 `D.0` 这个形态**只在损坏后出现** —— 正常文档里不存在。
#[test]
fn no_corrupted_decision_ids() {
    let doc = decisions_doc();

    for n in 0u32..=9 {
        let needle = format!("D.{n}");
        assert!(
            !doc.contains(&needle),
            "决策文档出现 `{needle}` —— 这是批量损坏后的编号形态（应为 D3{n}）"
        );
    }
}

/// `Material Design 3` 这类含数字 3 的术语也不能被削掉。
///
/// 这是「连带误伤」的探测点 —— 事故里 `Material Design 3` → `Material Design .`、
/// `minSdk = 31` → `minSdk = .1`、`T3` → `T.`。
#[test]
fn key_terms_keep_their_digits() {
    let doc = decisions_doc();

    for needle in [
        "Material Design 3",
        "minSdk = 31",
        "定档 T3",
        "可见期默认 3 天",
    ] {
        assert!(
            doc.contains(needle),
            "决策文档缺少 `{needle}` —— 该术语被批量字符替换削掉了（事故：2026-11-15）"
        );
    }
}

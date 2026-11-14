//! 回收站 —— **墓碑的可见视图**（`SPEC-core-model.md` §3.7）。
//!
//! ## 铁律
//!
//! 1. **绝不物理删除**（D14 / `CLAUDE.md` §7.2）—— 可见期只决定
//!    「在不在回收站里看得见」，**不决定数据是否还在**。
//! 2. **超期只淡出**，条目**仍在**回收站里、**仍可恢复**。
//! 3. **可见期是本地设置**（不参与同步）→ 各设备的可见期可以不同，
//!    **不影响数据一致性**。
//!
//! ## 为什么把判定放在 core-model
//!
//! Android 侧要用 SQL 过滤回收站，而 SQL 里的条件与这里的判定**必须一致**
//! （否则会出现「回收站里显示有、点进去没有」这类漂移）。
//! 规则只有一份（`CLAUDE.md` §3.2「Android 侧不得复制实现 core 的规则」）。

/// 一天（毫秒）。
const DAY_MS: i64 = 86_400_000;

/// 默认可见期（天）—— `SPEC-core-model.md` §3.7.2。
pub const DEFAULT_VISIBLE_DAYS: i64 = 3;

/// 可见期允许的范围（天）。
pub const MIN_VISIBLE_DAYS: i64 = 1;
/// 可见期允许的范围（天）。
pub const MAX_VISIBLE_DAYS: i64 = 30;

/// 判定条目是否在回收站的可见期内。
///
/// 规则：`deleted_at + 可见期 > now`（`SPEC-core-model.md` §3.7.2）。
///
/// ⚠️ `deleted_at <= 0` → 从未删除 → **不在**回收站。
///
/// ⚠️ `visible_days` 为负数时一律**不在**可见期内（视为「立即过期」）——
///    但这**不代表数据被删除**（D14）。
///
/// # 参数
/// - `deleted_at` —— 删除时刻（wall clock，毫秒）
/// - `visible_days` —— 可见期（天）
/// - `now` —— 当前时刻（wall clock，毫秒）
///
/// # 错误
/// 无。纯函数。
#[must_use]
pub fn is_visible_in_trash(deleted_at: i64, visible_days: i64, now: i64) -> bool {
    if deleted_at <= 0 || visible_days < 0 {
        return false;
    }
    deleted_at.saturating_add(visible_days.saturating_mul(DAY_MS)) > now
}

/// 剩余可见天数（向上取整；**负数 = 已过期**）。
///
/// ⚠️ **负数不表示「不可恢复」** —— 只表示「不在可见期内」（超期只淡出，D14）。
///    `0` 表示「从未删除」。
///
/// # 参数
/// - `deleted_at` —— 删除时刻（wall clock，毫秒）
/// - `visible_days` —— 可见期（天）
/// - `now` —— 当前时刻（wall clock，毫秒）
///
/// # 错误
/// 无。纯函数。
#[must_use]
pub fn remaining_visibility_days(deleted_at: i64, visible_days: i64, now: i64) -> i64 {
    if deleted_at <= 0 {
        return 0;
    }
    let deadline = deleted_at.saturating_add(visible_days.saturating_mul(DAY_MS));
    let remaining_ms = deadline - now;
    if remaining_ms <= 0 {
        return -1;
    }
    // 向上取整：「还剩 1 天」在只剩 1 小时时也要显示 1 天
    (remaining_ms + DAY_MS - 1) / DAY_MS
}

#[cfg(test)]
mod tests {
    use super::*;

    const DAY: i64 = DAY_MS;

    #[test]
    fn 刚删除就在可见期内() {
        let now = 1_700_000_000_000;
        assert!(is_visible_in_trash(now, 3, now));
    }

    #[test]
    fn 从未删除不在回收站() {
        let now = 1_700_000_000_000;
        assert!(!is_visible_in_trash(0, 3, now));
        assert!(!is_visible_in_trash(-1, 3, now));
        assert_eq!(remaining_visibility_days(0, 3, now), 0);
    }

    #[test]
    fn 恰好到期算过期() {
        // 规则是 `deleted_at + 可见期 > now` → 恰好相等时**不在**可见期内
        let now = 1_700_000_000_000;
        let deleted_at = now - 3 * DAY;
        assert!(!is_visible_in_trash(deleted_at, 3, now));
        assert_eq!(remaining_visibility_days(deleted_at, 3, now), -1);
    }

    #[test]
    fn 过期一毫秒仍算可见() {
        let now = 1_700_000_000_000;
        let deleted_at = now - 3 * DAY + 1;
        assert!(is_visible_in_trash(deleted_at, 3, now));
    }

    #[test]
    fn 剩余天数向上取整() {
        let now = 1_700_000_000_000;
        // 剩 1 毫秒 → 显示 1 天
        assert_eq!(remaining_visibility_days(now - 3 * DAY + 1, 3, now), 1);
        // 剩 2 天整
        assert_eq!(remaining_visibility_days(now - DAY, 3, now), 2);
    }

    #[test]
    fn 负可见期一律不可见() {
        let now = 1_700_000_000_000;
        assert!(!is_visible_in_trash(now, -1, now));
    }
}

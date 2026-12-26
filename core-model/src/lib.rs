//! Z-Note `core-model` —— 类型系统、数据模型与合并算法。
//!
//! **纯逻辑层**：不依赖 IO、网络、Android 或任何 OS API。
//! 这使得合并算法可以用穷举与属性测试完整验证（`docs/SPEC-core-model.md` §7）。
//!
//! 权威规格：[`docs/SPEC-core-model.md`](../../docs/SPEC-core-model.md)
//! 决策史：[`docs/DESIGN-decisions.md`](../../docs/DESIGN-decisions.md)
//!
//! # 三条设计原则
//!
//! 1. **存储层不认识业务概念**——表里没有 `kind` / `status` 硬编码列，
//!    业务概念只存在于 [`types::TypeDef`] 里，是数据不是代码。
//! 2. **定义是数据，行为是代码**——类型/字段/状态选项/图标/排序改了同步即生效，
//!    不用发版；渲染与交互逻辑是代码，需要发版。
//! 3. **一切写入都是「对某属性的一个值」，带版本**。

pub mod export;
pub mod filter;
pub mod import;
pub mod merge;
pub mod trash;
pub mod types;
pub mod typedef;

pub use export::{
    iso_utc, local_time_text, to_json as export_to_json, to_markdown as export_to_markdown,
    ExportBlock, ExportOptions, ExportType, PropertyTombstone, EXPORT_FORMAT_VERSION,
};
pub use filter::{
    add_days, eval as eval_filter, parse as parse_filter, parse_checked, preset_view, week_bounds,
    CompareOp, FilterContext, FilterError, FilterExpr, Literal, LiteralKind, PresetView,
    PSEUDO_PROP_TYPE, PRESET_VIEWS,
};
pub use import::{parse_export_json, ImportError, ImportedArchive, IMPORT_FORMAT};
pub use merge::{
    apply_block_deletion, block_deletion_meta, cmp_arbitration, cmp_arbitration_meta,
    cmp_block_deletion, cmp_property, merge_maps, property_event_meta, resolve, resolve_all,
    LamportClock,
};
pub use trash::{
    is_visible_in_trash, remaining_visibility_days, DEFAULT_VISIBLE_DAYS, MAX_VISIBLE_DAYS,
    MIN_VISIBLE_DAYS,
};
pub use types::{
    block_id_for_type, is_valid_identifier, type_id_from_block_id, Block, BlockId, DefinitionError,
    DeviceId, Dir, PropDef, Property, SortKey, SortSpec, TypeDef, TypeId, UiHint, Value,
    ValueError, ValueOption, ValueType, WriteError, Writer, META_BLOCK_PREFIX, TYPE_BLOCK_PREFIX,
};
pub use typedef::{decode_type_def, encode_type_def, TypeDefCodecError};

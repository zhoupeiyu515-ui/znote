//! 导入（D65）—— 把导出的 JSON **解析回内存里的类型定义与块**。
//!
//! ## 为什么放在 core-model
//!
//! 导出格式是**数据形状**（`docs/SPEC-core-model.md` §11.5）。既然格式只有一份
//! （[`crate::export`]），**解析也必须只有一份** —— 否则「写得出、读不回」的漂移
//! 迟早发生（`CLAUDE.md` §3.2「Android 侧不得复制实现 core 的规则」）。
//!
//! ## 这个模块做什么 / 不做什么
//!
//! | 做 | 不做 |
//! |---|---|
//! | JSON → [`ImportedArchive`] | 碰数据库（写库在 Android 侧，一个事务里） |
//! | 格式校验（`format` / `version` / 字段形状 / 值编码 / 类型定义自洽） | 合并策略（只增不改 —— 那是调用方的事，D65） |
//! | **可读**的错误（哪一条、哪个字段、为什么） | 分配 lamport / 设备元信息（导出格式里没有，由本地写入时补） |
//!
//! ⚠️ **校验失败一律整份拒绝**（`Result::Err`），**不产出半份数据** ——
//! 调用方拿到 `Ok` 就说明整份文件形状合法、可以进事务；拿到 `Err` 就一个字节都不该写。
//!
//! ## 与导出格式的对应
//!
//! 反序列化直接走 `serde_json`（`core-model` 早已是依赖）—— 但**字段形状是手写的**，
//! 因为 `export::to_json` 的 JSON 形状与 `TypeDef` 的 serde 表示**不同**
//! （`defaults` 是 JSON 对象而不是 `[key, value]` 数组、`value_type` / `writer` /
//! `ui_hint` / `dir` 是字面量字符串）→ 手工解码比「给类型加 serde 属性」更可控，
//! 也不会把导出形状反向绑到数据模型上。
//!
//! `Value` 例外：它的 `{"t":..,"v":..}` 与 serde 的 `#[serde(tag, content)]` 形状
//! **逐字节相同** → 直接 `serde_json::from_value::<Value>`，不解第二份。

use crate::export::{ExportBlock, PropertyTombstone, EXPORT_FORMAT_VERSION};
use crate::types::{
    Dir, PropDef, SortKey, SortSpec, TypeDef, UiHint, Value, ValueOption, ValueType, Writer,
};
use serde_json::{Map, Value as Json};
use std::collections::BTreeMap;
use thiserror::Error;

/// 导出文件顶层 `format` 字段的固定值（与 [`crate::export::to_json`] 一致）。
pub const IMPORT_FORMAT: &str = "znote-export";

/// 解析一份导出 JSON 的结果 —— **内存里的**类型定义与块（尚未写库）。
#[derive(Debug, Clone, PartialEq)]
pub struct ImportedArchive {
    /// 文件里的类型定义（按文件顺序；`type_id` 不重复）。
    pub types: Vec<TypeDef>,
    /// 文件里的块（按文件顺序；`id` 不重复）。
    pub blocks: Vec<ExportBlock>,
}

/// 导入解析 / 校验失败的原因。
///
/// ⚠️ 这些文案会**直接展示给用户**（`SPEC-core-model.md` §11.6）——
///    所以每条都要能说清「哪里不对」，且**不含用户的正文内容**
///    （`CLAUDE.md` §7.2：日志与错误信息里不得出现 value 明文）。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum ImportError {
    /// 根本不是 JSON（空文件 / 截断 / 语法错误）。
    #[error("不是合法的 JSON：{reason}")]
    InvalidJson {
        /// `serde_json` 给出的原因。
        reason: String,
    },
    /// 顶层 `format` 不是 `znote-export`（可能是别的 JSON 文件）。
    #[error("不是 Z-Note 导出文件：`format` 应为 `{expected}`，实际为 `{found}`")]
    UnsupportedFormat {
        /// 文件里的 `format` 值。
        found: String,
        /// 期望值（恒定 `znote-export`）。
        expected: &'static str,
    },
    /// 导出版本不受支持（当前只支持 v1）。
    #[error("不支持的导出版本 `{found}`（本版本只支持 v{supported}）")]
    UnsupportedVersion {
        /// 文件里的 `version` 值。
        found: u64,
        /// 本版本支持的版本号。
        supported: u32,
    },
    /// 某个字段缺失或取值非法 —— 字段路径 + 原因都能读（不含正文）。
    #[error("导出文件字段非法（{field}）：{reason}")]
    Malformed {
        /// 字段路径（如 `blocks[2].properties.body`）。
        field: String,
        /// 原因（固定短语 / 枚举变体名，不含正文）。
        reason: String,
    },
}

/// 解析并校验一份**导出 JSON**。
///
/// 校验顺序：JSON 语法 → 顶层 `format` → `version` → `exported_at` 存在 →
/// `types` / `blocks` 逐条字段形状 → 类型定义自洽（[`TypeDef::validate`]）。
///
/// **任何一处不合格都整份报错** —— 调用方拿到 `Err` 就不该写库（D65）。
///
/// ⚠️ **不做合并判断**（以下都不是错误，是调用方的事）：块引用的 `type_id`
///   在文件里没有、块已存在、类型已存在、`blocks` 为空数组。
///
/// # Errors
///
/// - 非 JSON → [`ImportError::InvalidJson`]
/// - `format` 不符 → [`ImportError::UnsupportedFormat`]
/// - `version` 不是 1 → [`ImportError::UnsupportedVersion`]
/// - 字段缺失 / 类型不对 / 值编码非法 / 类型定义不自洽 → [`ImportError::Malformed`]
pub fn parse_export_json(text: &str) -> Result<ImportedArchive, ImportError> {
    let root: Json = serde_json::from_str(text).map_err(|e| ImportError::InvalidJson {
        reason: e.to_string(),
    })?;
    let obj = root
        .as_object()
        .ok_or_else(|| malformed("$", "顶层必须是 JSON 对象"))?;

    // ---- format（先判它 —— 别的 JSON 文件应该得到「不是 Z-Note 导出文件」，不是别的错）----
    let format = req_str(obj, "$", "format")?;
    if format != IMPORT_FORMAT {
        return Err(ImportError::UnsupportedFormat {
            found: format,
            expected: IMPORT_FORMAT,
        });
    }

    // ---- version（schema 准入：不支持的版本一律不读）----
    let version = req_u64(obj, "$", "version")?;
    if version != u64::from(EXPORT_FORMAT_VERSION) {
        return Err(ImportError::UnsupportedVersion {
            found: version,
            supported: EXPORT_FORMAT_VERSION,
        });
    }

    // ---- exported_at（格式要求它存在且是字符串；导入不用它）----
    req_str(obj, "$", "exported_at")?;

    // ---- types ----
    let raw_types = req_array(obj, "$", "types")?;
    let mut types: Vec<TypeDef> = Vec::with_capacity(raw_types.len());
    let mut seen_types: BTreeMap<String, ()> = BTreeMap::new();
    for (i, raw) in raw_types.iter().enumerate() {
        let path = format!("types[{i}]");
        let def = decode_type(raw, &path)?;
        if seen_types.insert(def.type_id.clone(), ()).is_some() {
            return Err(malformed(
                format!("{path}.type_id"),
                "同一类型在文件里出现了两次",
            ));
        }
        types.push(def);
    }

    // ---- blocks ----
    let raw_blocks = req_array(obj, "$", "blocks")?;
    let mut blocks: Vec<ExportBlock> = Vec::with_capacity(raw_blocks.len());
    let mut seen_blocks: BTreeMap<String, ()> = BTreeMap::new();
    for (i, raw) in raw_blocks.iter().enumerate() {
        let path = format!("blocks[{i}]");
        let block = decode_block(raw, &path)?;
        if seen_blocks.insert(block.id.clone(), ()).is_some() {
            return Err(malformed(
                format!("{path}.id"),
                "同一块在文件里出现了两次",
            ));
        }
        blocks.push(block);
    }

    Ok(ImportedArchive { types, blocks })
}

// ---------------------------------------------------------------- 类型定义

/// 解码一个类型定义（`types[i]`）。
fn decode_type(v: &Json, path: &str) -> Result<TypeDef, ImportError> {
    let obj = as_object(v, path)?;
    let type_id = req_str(obj, path, "type_id")?;
    let label = req_str(obj, path, "label")?;
    let icon = opt_str(obj, path, "icon")?;
    let schema_version = req_u32(obj, path, "schema_version")?;

    let raw_props = req_array(obj, path, "props")?;
    let mut props: Vec<PropDef> = Vec::with_capacity(raw_props.len());
    for (i, raw) in raw_props.iter().enumerate() {
        props.push(decode_prop(raw, &format!("{path}.props[{i}]"))?);
    }

    let raw_defaults = field(obj, path, "defaults")?
        .as_object()
        .ok_or_else(|| malformed(format!("{path}.defaults"), "应为 JSON 对象"))?;
    let mut defaults: BTreeMap<String, Value> = BTreeMap::new();
    for (key, raw) in raw_defaults {
        defaults.insert(
            key.clone(),
            decode_value(raw, &format!("{path}.defaults.{key}"))?,
        );
    }

    let sort_spec = decode_sort_spec(
        field(obj, path, "sort_spec")?,
        &format!("{path}.sort_spec"),
    )?;

    let def = TypeDef {
        type_id,
        label,
        icon,
        props,
        // ⚠️ 按 key 字典序落成 Vec —— `TypeDef.defaults` 是 Vec，但 JSON 里是对象
        //    （对象无顺序）→ 归一化成确定的顺序，保证「同一份文件解析两次结果相同」。
        defaults: defaults.into_iter().collect(),
        sort_spec,
        schema_version,
    };
    // 与写入路径同一套自洽校验：解出来的定义必须能用（key 合法且不重复、
    // 枚举字面量合法且不重复、默认值类型对得上、defaults 引用已声明属性）。
    def.validate()
        .map_err(|e| malformed(path, format!("类型定义不自洽：{e}")))?;
    Ok(def)
}

/// 解码一个属性定义（`types[i].props[j]`）。
fn decode_prop(v: &Json, path: &str) -> Result<PropDef, ImportError> {
    let obj = as_object(v, path)?;
    let key = req_str(obj, path, "key")?;
    let label = req_str(obj, path, "label")?;

    let vt_literal = req_str(obj, path, "value_type")?;
    let value_type = ValueType::from_literal(&vt_literal).ok_or_else(|| {
        malformed(
            format!("{path}.value_type"),
            format!("未知的值类型 `{vt_literal}`"),
        )
    })?;

    let raw_values = req_array(obj, path, "values")?;
    let mut values: Vec<ValueOption> = Vec::with_capacity(raw_values.len());
    for (i, raw) in raw_values.iter().enumerate() {
        values.push(decode_value_option(raw, &format!("{path}.values[{i}]"))?);
    }

    let required = req_bool(obj, path, "required")?;

    let writer_literal = req_str(obj, path, "writer")?;
    let writer = Writer::from_literal(&writer_literal).ok_or_else(|| {
        malformed(
            format!("{path}.writer"),
            format!("未知的写入者 `{writer_literal}`"),
        )
    })?;

    let hint_literal = req_str(obj, path, "ui_hint")?;
    let ui_hint = UiHint::from_literal(&hint_literal).ok_or_else(|| {
        malformed(
            format!("{path}.ui_hint"),
            format!("未知的 UI 角色 `{hint_literal}`"),
        )
    })?;

    let default_value = match obj.get("default_value") {
        None | Some(Json::Null) => None,
        Some(raw) => Some(decode_value(raw, &format!("{path}.default_value"))?),
    };
    let max_len = match obj.get("max_len") {
        None | Some(Json::Null) => None,
        Some(raw) => Some(u32_of(raw, &format!("{path}.max_len"))?),
    };

    Ok(PropDef {
        key,
        label,
        value_type,
        values,
        required,
        writer,
        ui_hint,
        default_value,
        max_len,
    })
}

/// 解码一个枚举选项（`types[i].props[j].values[k]`）。
fn decode_value_option(v: &Json, path: &str) -> Result<ValueOption, ImportError> {
    let obj = as_object(v, path)?;
    let value = req_str(obj, path, "value")?;
    let label = req_str(obj, path, "label")?;
    let color = opt_str(obj, path, "color")?;
    let terminal = req_bool(obj, path, "terminal")?;
    let order = i32_of(field(obj, path, "order")?, &format!("{path}.order"))?;
    Ok(ValueOption {
        value,
        label,
        color,
        terminal,
        order,
    })
}

/// 解码排序规格（`types[i].sort_spec`）。
fn decode_sort_spec(v: &Json, path: &str) -> Result<SortSpec, ImportError> {
    let obj = as_object(v, path)?;
    let primary = decode_sort_key(
        field(obj, path, "primary")?,
        &format!("{path}.primary"),
    )?;
    let fallback = match field(obj, path, "fallback")? {
        Json::Null => None,
        other => Some(decode_sort_key(other, &format!("{path}.fallback"))?),
    };
    Ok(SortSpec { primary, fallback })
}

/// 解码排序键（`{prop, dir}`）。
fn decode_sort_key(v: &Json, path: &str) -> Result<SortKey, ImportError> {
    let obj = as_object(v, path)?;
    let prop = req_str(obj, path, "prop")?;
    let dir_literal = req_str(obj, path, "dir")?;
    let dir = Dir::from_literal(&dir_literal).ok_or_else(|| {
        malformed(
            format!("{path}.dir"),
            format!("未知的排序方向 `{dir_literal}`"),
        )
    })?;
    Ok(SortKey { prop, dir })
}

// ---------------------------------------------------------------- 块

/// 解码一个块（`blocks[i]`）。
///
/// ⚠️ 块的版本元信息（块级墓碑的 `deleted_*` 与属性级墓碑的 4 个 meta 字段）
///    **按文件原样**读出 —— 它们是导出时那台设备写下的仲裁依据，不是本机时间。
///    属性**存活值**没有版本元信息（导出格式里没有）→ 由调用方在写库时补。
fn decode_block(v: &Json, path: &str) -> Result<ExportBlock, ImportError> {
    let obj = as_object(v, path)?;
    let id = req_str(obj, path, "id")?;
    if id.is_empty() {
        return Err(malformed(format!("{path}.id"), "块 ID 不能为空"));
    }
    let type_id = req_str(obj, path, "type_id")?;
    if type_id.is_empty() {
        return Err(malformed(format!("{path}.type_id"), "类型 ID 不能为空"));
    }
    let created_at = req_i64(obj, path, "created_at")?;
    let updated_at = req_i64(obj, path, "updated_at")?;
    let deleted = req_bool(obj, path, "deleted")?;
    let deleted_at = req_i64(obj, path, "deleted_at")?;
    let deleted_lamport = req_u64(obj, path, "deleted_lamport")?;
    let deleted_device = req_str(obj, path, "deleted_device")?;
    let deleted_instance = req_str(obj, path, "deleted_instance")?;

    let raw_props = field(obj, path, "properties")?
        .as_object()
        .ok_or_else(|| malformed(format!("{path}.properties"), "应为 JSON 对象"))?;
    let mut properties: BTreeMap<String, Value> = BTreeMap::new();
    for (key, raw) in raw_props {
        if key.is_empty() {
            return Err(malformed(format!("{path}.properties"), "属性 key 不能为空"));
        }
        properties.insert(
            key.clone(),
            decode_value(raw, &format!("{path}.properties.{key}"))?,
        );
    }

    let raw_tombstones = field(obj, path, "property_tombstones")?
        .as_object()
        .ok_or_else(|| malformed(format!("{path}.property_tombstones"), "应为 JSON 对象"))?;
    let mut property_tombstones: BTreeMap<String, PropertyTombstone> = BTreeMap::new();
    for (key, raw) in raw_tombstones {
        if key.is_empty() {
            return Err(malformed(
                format!("{path}.property_tombstones"),
                "属性 key 不能为空",
            ));
        }
        property_tombstones.insert(
            key.clone(),
            decode_property_tombstone(raw, &format!("{path}.property_tombstones.{key}"))?,
        );
    }

    Ok(ExportBlock {
        id,
        type_id,
        created_at,
        updated_at,
        deleted,
        deleted_at,
        deleted_lamport,
        deleted_device,
        deleted_instance,
        properties,
        property_tombstones,
    })
}

/// 解码一个属性级墓碑（`blocks[i].property_tombstones.<key>`）。
fn decode_property_tombstone(v: &Json, path: &str) -> Result<PropertyTombstone, ImportError> {
    let obj = as_object(v, path)?;
    Ok(PropertyTombstone {
        deleted_at: req_i64(obj, path, "deleted_at")?,
        deleted_lamport: req_u64(obj, path, "deleted_lamport")?,
        deleted_device: req_str(obj, path, "deleted_device")?,
        deleted_instance: req_str(obj, path, "deleted_instance")?,
    })
}

// ---------------------------------------------------------------- 值

/// 解码一个属性值（`{"t":..,"v":..}` —— 与 serde 的 `Value` 表示逐字节相同）。
fn decode_value(v: &Json, path: &str) -> Result<Value, ImportError> {
    let value: Value = serde_json::from_value(v.clone())
        .map_err(|e| malformed(path, format!("值编码非法：{e}")))?;
    // NaN / ±Infinity 会被 serde_json 写成 `null`（写得出去读不回来）→ 与写入侧
    // 同一条约束（SPEC-core-model.md §6 用例 20 / INV-11）。
    if !value.is_finite() {
        return Err(malformed(path, "数值必须是有限值"));
    }
    Ok(value)
}

// ---------------------------------------------------------------- JSON 取值工具

/// 造一条字段级错误。
fn malformed(field: impl Into<String>, reason: impl Into<String>) -> ImportError {
    ImportError::Malformed {
        field: field.into(),
        reason: reason.into(),
    }
}

/// 取对象视图。
fn as_object<'a>(v: &'a Json, path: &str) -> Result<&'a Map<String, Json>, ImportError> {
    v.as_object()
        .ok_or_else(|| malformed(path, "应为 JSON 对象"))
}

/// 取必填字段。
fn field<'a>(obj: &'a Map<String, Json>, path: &str, key: &str) -> Result<&'a Json, ImportError> {
    obj.get(key)
        .ok_or_else(|| malformed(path, format!("缺少字段 `{key}`")))
}

/// 取必填字符串字段。
fn req_str(obj: &Map<String, Json>, path: &str, key: &str) -> Result<String, ImportError> {
    field(obj, path, key)?.as_str().map(str::to_owned).ok_or_else(|| {
        malformed(format!("{path}.{key}"), "应为字符串")
    })
}

/// 取可空字符串字段（缺失或 `null` → `None`）。
fn opt_str(
    obj: &Map<String, Json>,
    path: &str,
    key: &str,
) -> Result<Option<String>, ImportError> {
    match obj.get(key) {
        None | Some(Json::Null) => Ok(None),
        Some(Json::String(s)) => Ok(Some(s.clone())),
        Some(_) => Err(malformed(
            format!("{path}.{key}"),
            "应为字符串或 null",
        )),
    }
}

/// 取必填布尔字段。
fn req_bool(obj: &Map<String, Json>, path: &str, key: &str) -> Result<bool, ImportError> {
    field(obj, path, key)?.as_bool().ok_or_else(|| {
        malformed(format!("{path}.{key}"), "应为布尔值")
    })
}

/// 取必填数组字段。
fn req_array<'a>(
    obj: &'a Map<String, Json>,
    path: &str,
    key: &str,
) -> Result<&'a Vec<Json>, ImportError> {
    field(obj, path, key)?.as_array().ok_or_else(|| {
        malformed(format!("{path}.{key}"), "应为数组")
    })
}

/// 取必填 `i64` 字段（**整数** —— `1.0` / `"1"` 都不算）。
fn req_i64(obj: &Map<String, Json>, path: &str, key: &str) -> Result<i64, ImportError> {
    i64_of(field(obj, path, key)?, &format!("{path}.{key}"))
}

/// 取必填 `u64` 字段。
fn req_u64(obj: &Map<String, Json>, path: &str, key: &str) -> Result<u64, ImportError> {
    u64_of(field(obj, path, key)?, &format!("{path}.{key}"))
}

/// 取必填 `u32` 字段。
fn req_u32(obj: &Map<String, Json>, path: &str, key: &str) -> Result<u32, ImportError> {
    u32_of(field(obj, path, key)?, &format!("{path}.{key}"))
}

/// `i64`（整数）。
fn i64_of(v: &Json, path: &str) -> Result<i64, ImportError> {
    v.as_i64()
        .ok_or_else(|| malformed(path, "应为 64 位整数"))
}

/// `u64`（非负整数）。
fn u64_of(v: &Json, path: &str) -> Result<u64, ImportError> {
    v.as_u64()
        .ok_or_else(|| malformed(path, "应为非负整数"))
}

/// `u32`（非负整数且不越界）。
fn u32_of(v: &Json, path: &str) -> Result<u32, ImportError> {
    let n = u64_of(v, path)?;
    u32::try_from(n).map_err(|_| malformed(path, "应为 32 位非负整数"))
}

/// `i32`（整数且不越界）。
fn i32_of(v: &Json, path: &str) -> Result<i32, ImportError> {
    let n = i64_of(v, path)?;
    i32::try_from(n).map_err(|_| malformed(path, "应为 32 位整数"))
}

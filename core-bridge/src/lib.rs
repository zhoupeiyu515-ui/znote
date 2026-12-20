//! `core-bridge` —— **Rust core → Android 的 UniFFI 绑定层**。
//!
//! ## 边界（`CLAUDE.md` §2.3 的目录职责）
//!
//! - 本 crate **只做绑定**，不含任何业务规则 —— 规则全在 `core-model`。
//! - **不含 Android 依赖**：本 crate 是普通 Rust crate，能在 Windows 上编译与测试；
//!   只有产物（`.so`）被 Gradle 打进 APK。
//! - ⚠️ **首批只接 `core-model` 的类型定义编解码**（`typedef`）—— 最小闭环：
//!   一次跑通就证明「Rust → .so → JNI → Kotlin」整条链路真的能用。
//!
//! ## 为什么用「扁平 record」而不是直接导出 core-model 的类型
//!
//! `core-model` 的 `Value` 是**带数据的枚举**（`Text(String)` / `Num(f64)` / …）。
//! UniFFI 的枚举导出在 Kotlin 后端的支持面有限，**带数据的变体在不同语言后端
//! 生成结果不一致** —— 那是"看起来能编译、跑起来形状不对"的陷阱。
//!
//! 所以这里用**扁平 record**（`kind` + 各变体的可选字段）承载 `Value`：
//! 生成的 Kotlin 一定是普通 `data class`，字段一一对应，形状确定。
//! **规则（编码顺序、校验、默认值合法性）仍然全在 Rust 侧** —— 本 crate 只搬运数据。
//!
//! ## 字面量的唯一来源
//!
//! `value_type` / `writer` / `ui_hint` / `dir` 全部以**字符串字面量**跨 FFI，
//! 取值来自 `core-model` 自己的 `as_literal()` / `variant_name()` / `from_literal()` ——
//! **不在本 crate 里另写一套映射**（那正是「复制实现 core 的规则」）。

// ⚠️ 命名空间只能含标识符字符 —— 连字符会让宏生成的常量名非法（编译期报错）。
uniffi::setup_scaffolding!("znote_core_bridge");

use core_model::typedef::TypeDefCodecError;
use core_model::{
    Dir, PropDef, SortKey, SortSpec, TypeDef, UiHint, Value, ValueOption, ValueType, Writer,
};

/// 类型定义编解码在桥接层的错误。
///
/// ⚠️ 变体与 `core-model` 的 `TypeDefCodecError` **一一对应** ——
/// Kotlin 侧靠它区分「标识符非法 / 缺字段 / 取值非法 / key 重复」。
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum BridgeError {
    /// 标识符不合法（属性 key / 枚举字面量 / 类型 ID）。
    #[error("{kind} `{value}` 不合法：只允许 `[A-Za-z0-9_-]`，长度 1..=64")]
    InvalidIdentifier {
        /// 标识符种类。
        kind: String,
        /// 出问题的字面量。
        value: String,
    },
    /// 必填字段缺失。
    #[error("类型定义缺少必填字段 `{field}`")]
    MissingField {
        /// 缺失字段的路径。
        field: String,
    },
    /// 已知 key 的取值非法。
    #[error("类型定义字段 `{key}` 取值非法：{reason}")]
    InvalidValue {
        /// 出问题的 key。
        key: String,
        /// 原因。
        reason: String,
    },
    /// 同一属性重复定义。
    #[error("类型定义中属性 `{key}` 重复定义")]
    DuplicateProp {
        /// 重复的属性 key。
        key: String,
    },
    /// 同一枚举选项重复定义。
    #[error("属性 `{prop}` 的枚举选项 `{literal}` 重复定义")]
    DuplicateValueOption {
        /// 所属属性 key。
        prop: String,
        /// 重复的枚举字面量。
        literal: String,
    },
    /// 其它编解码错误。
    ///
    /// ⚠️ 字段叫 `reason` 而不是 `message` —— UniFFI 生成的 Kotlin 侧是
    /// `sealed class BridgeException : Exception`，而 `Exception` 已经有
    /// `message` 属性 → 变体里再叫 `message` 会**编译冲突**（REDECLARATION）。
    #[error("{reason}")]
    Other {
        /// 错误描述。
        reason: String,
    },
    /// 类型定义本身不合法（key 字符集 / 重复定义 / 默认值不自洽等）。
    ///
    /// 对应 `core-model` 的 `TypeDefCodecError::InvalidDefinition`。
    #[error("{reason}")]
    InvalidDefinition {
        /// 错误描述。
        reason: String,
    },
}

impl From<TypeDefCodecError> for BridgeError {
    fn from(e: TypeDefCodecError) -> Self {
        match e {
            TypeDefCodecError::InvalidIdentifier { kind, value } => {
                Self::InvalidIdentifier { kind: kind.to_owned(), value }
            }
            TypeDefCodecError::MissingField { field } => Self::MissingField { field },
            TypeDefCodecError::InvalidValue { key, reason } => {
                Self::InvalidValue { key, reason: reason.to_owned() }
            }
            TypeDefCodecError::DuplicateProp { key } => Self::DuplicateProp { key },
            TypeDefCodecError::DuplicateValueOption { prop, literal } => {
                Self::DuplicateValueOption { prop, literal }
            }
            TypeDefCodecError::InvalidDefinition(e) => Self::InvalidDefinition {
                reason: e.to_string(),
            },
            other => Self::Other {
                reason: other.to_string(),
            },
        }
    }
}

/// 属性值 —— **扁平 record**（见模块文档「为什么用扁平 record」）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UValue {
    /// 变体名：`Text` / `Num` / `Bool` / `Date` / `Tags` / `Ref` / `Enum`。
    pub kind: String,
    /// `Text` / `Date` / `Enum` 的载荷。
    pub text: Option<String>,
    /// `Num` 的载荷。
    pub num: Option<f64>,
    /// `Bool` 的载荷。
    pub flag: Option<bool>,
    /// `Tags` / `Ref` 的载荷。
    pub list: Option<Vec<String>>,
}

/// 扁平编解码里的一条 —— `key` 是路径（如 `prop/body/label`）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UEntry {
    /// 条目 key。
    pub key: String,
    /// 条目的值。
    pub value: UValue,
}

/// 枚举值的一个选项。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UValueOption {
    /// 实际存储的字面量。
    pub value: String,
    /// 显示名。
    pub label: String,
    /// 颜色。
    pub color: Option<String>,
    /// 是否终态。
    pub terminal: bool,
    /// 排序权重。
    pub order: i32,
}

/// 一个属性的定义。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UPropDef {
    /// 属性 key。
    pub key: String,
    /// 显示名。
    pub label: String,
    /// 值类型字面量（`Text` / `Num` / …）。
    pub value_type: String,
    /// 枚举选项（**枚举属于属性，不属于类型**）。
    pub values: Vec<UValueOption>,
    /// 是否必填。
    pub required: bool,
    /// 写入者字面量（`User` / `System`）。
    pub writer: String,
    /// UI 角色字面量（`Title` / `Body` / …）。
    pub ui_hint: String,
    /// 默认值。
    pub default_value: Option<UValue>,
    /// 明文字节上限。
    pub max_len: Option<u32>,
}

/// 排序键。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct USortKey {
    /// 属性 key。
    pub prop: String,
    /// 方向字面量（`Asc` / `Desc`）。
    pub dir: String,
}

/// 排序规格。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct USortSpec {
    /// 主排序键。
    pub primary: USortKey,
    /// 兜底排序键。
    pub fallback: Option<USortKey>,
}

/// 一个类型的定义。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UTypeDef {
    /// 类型 ID。
    pub type_id: String,
    /// 显示名。
    pub label: String,
    /// 图标。
    pub icon: Option<String>,
    /// 属性定义。
    pub props: Vec<UPropDef>,
    /// 默认值（**保持顺序** —— Rust 侧按 key 字典序输出）。
    pub defaults: Vec<UEntry>,
    /// 排序规格。
    pub sort_spec: USortSpec,
    /// schema 版本。
    pub schema_version: u32,
}

// ---------------------------------------------------------------- 转换

fn value_to_ffi(value: &Value) -> UValue {
    match value {
        Value::Text(v) => UValue {
            kind: "Text".to_owned(),
            text: Some(v.clone()),
            num: None,
            flag: None,
            list: None,
        },
        Value::Num(v) => UValue {
            kind: "Num".to_owned(),
            text: None,
            num: Some(*v),
            flag: None,
            list: None,
        },
        Value::Bool(v) => UValue {
            kind: "Bool".to_owned(),
            text: None,
            num: None,
            flag: Some(*v),
            list: None,
        },
        Value::Date(v) => UValue {
            kind: "Date".to_owned(),
            text: Some(v.clone()),
            num: None,
            flag: None,
            list: None,
        },
        Value::Tags(v) => UValue {
            kind: "Tags".to_owned(),
            text: None,
            num: None,
            flag: None,
            list: Some(v.clone()),
        },
        Value::Ref(v) => UValue {
            kind: "Ref".to_owned(),
            text: None,
            num: None,
            flag: None,
            list: Some(v.clone()),
        },
        Value::Enum(v) => UValue {
            kind: "Enum".to_owned(),
            text: Some(v.clone()),
            num: None,
            flag: None,
            list: None,
        },
    }
}

fn value_from_ffi(value: &UValue) -> Result<Value, BridgeError> {
    Ok(match value.kind.as_str() {
        "Text" => Value::Text(require_text(value)?),
        "Num" => Value::Num(
            value
                .num
                .ok_or_else(|| BridgeError::Other {
                    reason: "Num 变体缺少 num 载荷".to_owned(),
                })?,
        ),
        "Bool" => Value::Bool(
            value
                .flag
                .ok_or_else(|| BridgeError::Other {
                    reason: "Bool 变体缺少 flag 载荷".to_owned(),
                })?,
        ),
        "Date" => Value::Date(require_text(value)?),
        "Tags" => Value::Tags(
            value
                .list
                .clone()
                .ok_or_else(|| BridgeError::Other {
                    reason: "Tags 变体缺少 list 载荷".to_owned(),
                })?,
        ),
        "Ref" => Value::Ref(
            value
                .list
                .clone()
                .ok_or_else(|| BridgeError::Other {
                    reason: "Ref 变体缺少 list 载荷".to_owned(),
                })?,
        ),
        "Enum" => Value::Enum(require_text(value)?),
        other => {
            return Err(BridgeError::Other {
                reason: format!("未知的 Value 变体：`{other}`"),
            })
        }
    })
}

fn require_text(value: &UValue) -> Result<String, BridgeError> {
    value.text.clone().ok_or_else(|| BridgeError::Other {
        reason: format!("{} 变体缺少 text 载荷", value.kind),
    })
}

fn typedef_to_ffi(def: &TypeDef) -> UTypeDef {
    UTypeDef {
        type_id: def.type_id.clone(),
        label: def.label.clone(),
        icon: def.icon.clone(),
        props: def.props.iter().map(prop_to_ffi).collect(),
        defaults: def
            .defaults
            .iter()
            .map(|(k, v)| UEntry {
                key: k.clone(),
                value: value_to_ffi(v),
            })
            .collect(),
        sort_spec: USortSpec {
            primary: USortKey {
                prop: def.sort_spec.primary.prop.clone(),
                dir: def.sort_spec.primary.dir.as_literal().to_owned(),
            },
            fallback: def.sort_spec.fallback.as_ref().map(|k| USortKey {
                prop: k.prop.clone(),
                dir: k.dir.as_literal().to_owned(),
            }),
        },
        schema_version: def.schema_version,
    }
}

fn prop_to_ffi(prop: &PropDef) -> UPropDef {
    UPropDef {
        key: prop.key.clone(),
        label: prop.label.clone(),
        value_type: prop.value_type.variant_name().to_owned(),
        values: prop
            .values
            .iter()
            .map(|v| UValueOption {
                value: v.value.clone(),
                label: v.label.clone(),
                color: v.color.clone(),
                terminal: v.terminal,
                order: v.order,
            })
            .collect(),
        required: prop.required,
        writer: prop.writer.as_literal().to_owned(),
        ui_hint: prop.ui_hint.as_literal().to_owned(),
        default_value: prop.default_value.as_ref().map(value_to_ffi),
        max_len: prop.max_len,
    }
}

fn typedef_from_ffi(def: &UTypeDef) -> Result<TypeDef, BridgeError> {
    Ok(TypeDef {
        type_id: def.type_id.clone(),
        label: def.label.clone(),
        icon: def.icon.clone(),
        props: def
            .props
            .iter()
            .map(|p| {
                Ok(PropDef {
                    key: p.key.clone(),
                    label: p.label.clone(),
                    value_type: ValueType::from_literal(&p.value_type).ok_or_else(|| {
                        BridgeError::InvalidValue {
                            key: format!("prop/{}/value_type", p.key),
                            reason: format!("未知的 value_type `{}`", p.value_type),
                        }
                    })?,
                    values: p
                        .values
                        .iter()
                        .map(|v| {
                            Ok(ValueOption {
                                value: v.value.clone(),
                                label: v.label.clone(),
                                color: v.color.clone(),
                                terminal: v.terminal,
                                order: v.order,
                            })
                        })
                        .collect::<Result<Vec<_>, BridgeError>>()?,
                    required: p.required,
                    writer: Writer::from_literal(&p.writer).ok_or_else(|| BridgeError::InvalidValue {
                        key: format!("prop/{}/writer", p.key),
                        reason: format!("未知的 writer `{}`", p.writer),
                    })?,
                    ui_hint: UiHint::from_literal(&p.ui_hint).ok_or_else(|| {
                        BridgeError::InvalidValue {
                            key: format!("prop/{}/ui_hint", p.key),
                            reason: format!("未知的 ui_hint `{}`", p.ui_hint),
                        }
                    })?,
                    default_value: match &p.default_value {
                        Some(v) => Some(value_from_ffi(v)?),
                        None => None,
                    },
                    max_len: p.max_len,
                })
            })
            .collect::<Result<Vec<_>, BridgeError>>()?,
        defaults: def
            .defaults
            .iter()
            .map(|e| Ok((e.key.clone(), value_from_ffi(&e.value)?)))
            .collect::<Result<Vec<_>, BridgeError>>()?,
        sort_spec: SortSpec {
            primary: SortKey {
                prop: def.sort_spec.primary.prop.clone(),
                dir: Dir::from_literal(&def.sort_spec.primary.dir).ok_or_else(|| {
                    BridgeError::InvalidValue {
                        key: "sort/primary/dir".to_owned(),
                        reason: format!("未知的 dir `{}`", def.sort_spec.primary.dir),
                    }
                })?,
            },
            fallback: match &def.sort_spec.fallback {
                Some(k) => Some(SortKey {
                    prop: k.prop.clone(),
                    dir: Dir::from_literal(&k.dir).ok_or_else(|| BridgeError::InvalidValue {
                        key: "sort/fallback/dir".to_owned(),
                        reason: format!("未知的 dir `{}`", k.dir),
                    })?,
                }),
                None => None,
            },
        },
        schema_version: def.schema_version,
    })
}

// ---------------------------------------------------------------- 导出

/// **编码**类型定义为扁平条目列表。
///
/// @param type_def 类型定义（FFI 形状）
/// @returns 扁平条目（顺序确定 —— props 按 key 排序、values 按字面量排序、defaults 按 key 排序）
///
/// # Errors
///
/// 类型定义本身不合法（重复 key / 标识符非法等）时返回 [`BridgeError`]。
#[uniffi::export]
pub fn encode_type_def(type_def: UTypeDef) -> Result<Vec<UEntry>, BridgeError> {
    let def = typedef_from_ffi(&type_def)?;
    let entries = core_model::typedef::encode_type_def(&def)?;
    Ok(entries
        .iter()
        .map(|(key, value)| UEntry {
            key: key.clone(),
            value: value_to_ffi(value),
        })
        .collect())
}

/// **解码**扁平条目为类型定义。
///
/// @param type_id 类型 ID（由调用方提供 —— `type:todo` 块 ID 已隐含它）
/// @param entries 扁平条目
///
/// # Errors
///
/// 必填字段缺失 / 取值非法 / 标识符非法 / key 重复 → [`BridgeError`]。
#[uniffi::export]
pub fn decode_type_def(type_id: String, entries: Vec<UEntry>) -> Result<UTypeDef, BridgeError> {
    let entries: Vec<(String, Value)> = entries
        .iter()
        .map(|e| Ok((e.key.clone(), value_from_ffi(&e.value)?)))
        .collect::<Result<Vec<_>, BridgeError>>()?;
    let def = core_model::typedef::decode_type_def(&type_id, &entries)?;
    Ok(typedef_to_ffi(&def))
}

/// **校验**类型定义的自洽性（属性 key 合法且不重复、枚举字面量合法且不重复、
/// 默认值类型与声明一致、`defaults` 引用已声明的属性）。
///
/// # Errors
///
/// 校验不通过 → [`BridgeError`]。
#[uniffi::export]
pub fn validate_type_def(type_def: UTypeDef) -> Result<(), BridgeError> {
    let def = typedef_from_ffi(&type_def)?;
    def.validate().map_err(|e| BridgeError::Other {
        reason: e.to_string(),
    })
}

/// **编码后立即解码** —— 往返一致性自检（供 Android 侧做启动期断言）。
///
/// # Errors
///
/// 编码或解码失败 → [`BridgeError`]。
#[uniffi::export]
pub fn roundtrip_type_def(type_def: UTypeDef) -> Result<UTypeDef, BridgeError> {
    let def = typedef_from_ffi(&type_def)?;
    let entries = core_model::typedef::encode_type_def(&def)?;
    let back = core_model::typedef::decode_type_def(&def.type_id, &entries)?;
    Ok(typedef_to_ffi(&back))
}

// ---------------------------------------------------------------- 墓碑与仲裁

/// 一个属性的当前值 —— **扁平 record**（与 `core-model` 的 `Property` 逐字段对应）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UProperty {
    /// 所属块。
    pub block_id: String,
    /// 属性键。
    pub key: String,
    /// 当前值。
    pub value: UValue,
    /// 写入的逻辑时钟。
    pub lamport: u64,
    /// 写入设备。
    pub device_id: String,
    /// 设备实例。
    pub instance: String,
    /// 墙钟（仅显示排序）。
    pub ts: i64,
    /// 属性级墓碑：该属性已删除，块本身还在。
    pub deleted: bool,
    /// 属性级删除的逻辑时钟。
    pub deleted_lamport: u64,
    /// 属性级删除的写入设备。
    pub deleted_device: String,
    /// 属性级删除的设备实例。
    pub deleted_instance: String,
    /// 属性级删除时间（墙钟，仅回收站可见期用）。
    pub deleted_at: i64,
}

/// 块级**删除状态** —— 扁平 record（`core-model` 的 `Block` 的删除相关 5 个字段）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UBlockDeletion {
    /// 所属块（**用于校验两侧是同一个块**）。
    pub block_id: String,
    /// 是否已删除。
    pub deleted: bool,
    /// 删除时间（墙钟，仅显示 / 回收站可见期）。
    pub deleted_at: i64,
    /// 删除状态的逻辑时钟。
    pub deleted_lamport: u64,
    /// 删除状态的写入设备。
    pub deleted_device: String,
    /// 删除状态的设备实例。
    pub deleted_instance: String,
}

fn property_to_ffi(prop: &core_model::Property) -> UProperty {
    UProperty {
        block_id: prop.block_id.clone(),
        key: prop.key.clone(),
        value: value_to_ffi(&prop.value),
        lamport: prop.lamport,
        device_id: prop.device_id.clone(),
        instance: prop.instance.clone(),
        ts: prop.ts,
        deleted: prop.deleted,
        deleted_lamport: prop.deleted_lamport,
        deleted_device: prop.deleted_device.clone(),
        deleted_instance: prop.deleted_instance.clone(),
        deleted_at: prop.deleted_at,
    }
}

fn property_from_ffi(prop: &UProperty) -> Result<core_model::Property, BridgeError> {
    Ok(core_model::Property {
        block_id: prop.block_id.clone(),
        key: prop.key.clone(),
        value: value_from_ffi(&prop.value)?,
        lamport: prop.lamport,
        device_id: prop.device_id.clone(),
        instance: prop.instance.clone(),
        ts: prop.ts,
        deleted: prop.deleted,
        deleted_lamport: prop.deleted_lamport,
        deleted_device: prop.deleted_device.clone(),
        deleted_instance: prop.deleted_instance.clone(),
        deleted_at: prop.deleted_at,
    })
}

/// 把块级删除状态转成一个**占位 `Block`** —— 只为复用 `core-model` 的合并规则。
///
/// ⚠️ `id` / `type_id` / 时间戳是**占位值**，**不会外泄**
///    （调用方只取回删除相关的 5 个字段）。
fn block_from_deletion(d: &UBlockDeletion) -> core_model::Block {
    let mut b = core_model::Block::new(d.block_id.clone(), "".to_owned(), 0);
    b.deleted = d.deleted;
    b.deleted_at = d.deleted_at;
    b.deleted_lamport = d.deleted_lamport;
    b.deleted_device = d.deleted_device.clone();
    b.deleted_instance = d.deleted_instance.clone();
    b
}

/// **合并两个属性**（属性级墓碑参与仲裁，`SPEC-core-model.md` §3.6.3）。
///
/// @param local 本地当前值
/// @param incoming 远端（或本地新产生）的属性写入
/// @returns 合并后的属性 —— **墓碑与写入同层级 → 走 LWW → 再写一次即复活**
///
/// # Errors
///
/// - 两侧不是同一个属性（`block_id` / `key` 不同）→ [`BridgeError::InvalidValue`]。
/// - `value` 的变体非法（未知 `kind` / 缺载荷）→ [`BridgeError::Other`]。
#[uniffi::export]
pub fn merge_property(local: UProperty, incoming: UProperty) -> Result<UProperty, BridgeError> {
    let l = property_from_ffi(&local)?;
    let r = property_from_ffi(&incoming)?;
    if l.block_id != r.block_id || l.key != r.key {
        return Err(BridgeError::InvalidValue {
            key: l.key.clone(),
            reason: format!(
                "两侧不是同一个属性：{}#{} vs {}#{}",
                l.block_id,
                l.key,
                r.block_id,
                r.key
            ),
        });
    }
    Ok(property_to_ffi(&core_model::resolve(&l, &r)))
}

/// **合并两个块的删除状态**（`SPEC-core-model.md` §3.3.1 读法 A'）。
///
/// @param local 本地当前删除状态
/// @param incoming 远端（或本地新产生）的**块级状态写入**（删除 / 恢复）
/// @returns 合并后的删除状态 —— **大者胜；平手保持先到的值**
///
/// ⚠️ **只有块级状态写入能进这个函数** —— 普通编辑（属性写）**不参与**块级仲裁。
///    Android 侧**不要**把属性写喂进来（那会复活已删的块，违反 INV-6）。
///
/// # Errors
///
/// 两侧不是同一个块 → [`BridgeError::InvalidValue`]。
#[uniffi::export]
pub fn merge_block_deletion(
    local: UBlockDeletion,
    incoming: UBlockDeletion,
) -> Result<UBlockDeletion, BridgeError> {
    if local.block_id != incoming.block_id {
        return Err(BridgeError::InvalidValue {
            key: incoming.block_id,
            reason: "两侧不是同一个块".to_owned(),
        });
    }
    // 用 `core-model` 的 `apply_block_deletion` —— **规则只此一份**，桥接层只搬数据。
    let merged = core_model::apply_block_deletion(
        &block_from_deletion(&local),
        &block_from_deletion(&incoming),
    );
    Ok(UBlockDeletion {
        block_id: local.block_id,
        deleted: merged.deleted,
        deleted_at: merged.deleted_at,
        deleted_lamport: merged.deleted_lamport,
        deleted_device: merged.deleted_device,
        deleted_instance: merged.deleted_instance,
    })
}

/// **下一个 lamport** —— **严格大于** `max_seen`。
///
/// ⚠️ **不在 Kotlin 侧实现这条规则**（`CLAUDE.md` §3.2）：属性级撤销要求
///   「恢复的 lamport 必须严格大于删除的 lamport」（`SPEC-core-model.md` §3.6.3 /
///   §3.6.5）。墙钟毫秒做不到（同毫秒平手 / 时钟回拨）→ 撤销会失效。
///
/// @param max_seen 此前观察到的最大 lamport（本地所有写入的最大值）
/// @returns 严格大于 `max_seen` 的 lamport
#[uniffi::export]
#[must_use]
pub fn lamport_next_after(max_seen: u64) -> u64 {
    core_model::LamportClock::next_after(max_seen)
}

/// **仲裁元信息比较** —— 返回 `-1` / `0` / `1`。
///
/// ⚠️ **必须逐字节与中继一致**（D23）：Rust 的 `str::cmp` 是 **UTF-8 字节序**，
///   Kotlin 的 `String.compareTo` 是 **UTF-16 码元序** → 非 ASCII 时结果不同
///   → 收敛性被破坏。
///
/// @param a_lamport A 的 lamport
/// @param a_device A 的设备
/// @param a_instance A 的实例
/// @param b_lamport B 的 lamport
/// @param b_device B 的设备
/// @param b_instance B 的实例
/// @returns `-1` = A 输，`0` = 平手，`1` = A 赢
#[uniffi::export]
#[must_use]
pub fn cmp_arbitration_meta(
    a_lamport: u64,
    a_device: String,
    a_instance: String,
    b_lamport: u64,
    b_device: String,
    b_instance: String,
) -> i8 {
    match core_model::cmp_arbitration_meta(
        (a_lamport, a_device.as_str(), a_instance.as_str()),
        (b_lamport, b_device.as_str(), b_instance.as_str()),
    ) {
        std::cmp::Ordering::Less => -1,
        std::cmp::Ordering::Equal => 0,
        std::cmp::Ordering::Greater => 1,
    }
}

/// **回收站可见期判定** —— 权威定义（`SPEC-core-model.md` §3.7.2）。
///
/// ⚠️ Android 侧 SQL 里的过滤条件**必须与本函数一致** —— 两侧漂移 =
///   「回收站里显示有、点进去没有」。
///
/// @param deleted_at 删除时刻（墙钟，毫秒）
/// @param visible_days 可见期（天）
/// @param now 当前时刻（墙钟，毫秒）
/// @returns 是否在回收站的可见期内
#[uniffi::export]
#[must_use]
pub fn is_visible_in_trash(deleted_at: i64, visible_days: i64, now: i64) -> bool {
    core_model::is_visible_in_trash(deleted_at, visible_days, now)
}

/// **回收站剩余可见天数** —— 向上取整；**负数 = 已过期**（但仍可恢复，D14）。
///
/// @param deleted_at 删除时刻（墙钟，毫秒）
/// @param visible_days 可见期（天）
/// @param now 当前时刻（墙钟，毫秒）
/// @returns 剩余天数（`0` = 从未删除；负数 = 已过期）
#[uniffi::export]
#[must_use]
pub fn remaining_visibility_days(deleted_at: i64, visible_days: i64, now: i64) -> i64 {
    core_model::remaining_visibility_days(deleted_at, visible_days, now)
}

// ---------------------------------------------------------------- 视图 filter

/// 一个待导出的**块**（FFI 扁平形状）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UExportBlock {
    /// 块 ID。
    pub block_id: String,
    /// 类型 ID。
    pub type_id: String,
    /// 创建时间（墙钟，毫秒）。
    pub created_at: i64,
    /// 更新时间（墙钟，毫秒）。
    pub updated_at: i64,
    /// 是否已删除（块级墓碑）。
    pub deleted: bool,
    /// 删除时间（墙钟，毫秒）。
    pub deleted_at: i64,
    /// 删除状态的逻辑时钟。
    pub deleted_lamport: u64,
    /// 删除状态的写入设备。
    pub deleted_device: String,
    /// 删除状态的设备实例。
    pub deleted_instance: String,
    /// 存活属性（key → 值）。
    pub properties: Vec<UExportProperty>,
    /// 属性级墓碑（key → 墓碑元信息）。
    pub property_tombstones: Vec<UPropertyTombstone>,
}

/// 一条待导出的属性。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UExportProperty {
    /// 属性 key。
    pub key: String,
    /// 属性值。
    pub value: UValue,
}

/// 属性级墓碑的元信息。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UPropertyTombstone {
    /// 属性 key。
    pub key: String,
    /// 删除时间（墙钟，毫秒）。
    pub deleted_at: i64,
    /// 删除的逻辑时钟。
    pub deleted_lamport: u64,
    /// 删除的写入设备。
    pub deleted_device: String,
    /// 删除的设备实例。
    pub deleted_instance: String,
}

/// 导出选项（FFI 形状）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UExportOptions {
    /// 导出时间（墙钟，毫秒）。
    pub exported_at: i64,
    /// 只导出某个类型（`None` = 全部）。
    pub type_filter: Option<String>,
    /// 是否包含回收站里的条目。
    pub include_trashed: bool,
    /// 导出时间的**本地时间文本**（`None` → 用 UTC 并标注「UTC」）。
    pub exported_at_local: Option<String>,
}

/// 导入归档（FFI 形状）—— `import_json` 的产物（D65）。
///
/// ⚠️ 只是**解析后的数据**（`ImportedArchive`）：还没判断哪些已存在、
///    还没写库 —— 合并（只增不改）与写库在 Android 侧一个事务里做。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UImportArchive {
    /// 文件里的类型定义（按文件顺序）。
    pub types: Vec<UTypeDef>,
    /// 文件里的块（按文件顺序）。
    pub blocks: Vec<UExportBlock>,
}

/// 求值 filter 所需的块上下文（FFI 扁平形状）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UFilterContext {
    /// 块的类型 ID。
    pub type_id: String,
    /// 块的属性（key → 值）。
    pub properties: Vec<UExportProperty>,
}

/// 一个预置视图（FFI 形状）。
#[derive(Clone, Debug, PartialEq, uniffi::Record)]
pub struct UPresetView {
    /// 视图 ID（路由用）。
    pub id: String,
    /// 显示名。
    pub label: String,
    /// 过滤表达式 —— `None` 表示**不是 filter 视图**（「最近」是时间窗视图）。
    pub expr: Option<String>,
}

/// **全部预置视图** —— 权威清单（`SPEC-core-model.md` §11.2.2）。
///
/// ⚠️ Android 侧**不复制**这份清单（`CLAUDE.md` §3.2）→ 每次要显示视图列表时
///    调本函数拿 —— 清单变了自动跟着变。
#[uniffi::export]
#[must_use]
pub fn preset_views() -> Vec<UPresetView> {
    core_model::PRESET_VIEWS
        .iter()
        .map(|v| UPresetView {
            id: v.id().to_owned(),
            label: v.label().to_owned(),
            expr: match v {
                core_model::PresetView::Filter { expr, .. } => Some((*expr).to_owned()),
                core_model::PresetView::Recent { .. } => None,
            },
        })
        .collect()
}

/// 按 ID 取预置视图的**过滤表达式** —— `None` = 不是 filter 视图或 ID 不存在。
#[uniffi::export]
#[must_use]
pub fn preset_view_expr(id: String) -> Option<String> {
    match core_model::preset_view(&id) {
        Some(core_model::PresetView::Filter { expr, .. }) => Some((*expr).to_owned()),
        _ => None,
    }
}

/// 按 ID 取预置视图的**显示名** —— `None` = ID 不存在。
#[uniffi::export]
#[must_use]
pub fn preset_view_label(id: String) -> Option<String> {
    core_model::preset_view(&id).map(|v| v.label().to_owned())
}


/// **解析并校验** filter 表达式 —— 引用的属性必须存在。
///
/// ⚠️ **规则全在 Rust**（`core-model::filter`）—— Android 侧**不复制**这套文法
///    （`CLAUDE.md` §3.2）。
///
/// @param src 表达式文本
/// @param visible_types 当前可见的类型定义（属性的并集 = 合法属性集）
///
/// # Errors
///
/// 语法错误 / 引用未知属性 / 字面量类型不匹配 → [`BridgeError`]。
#[uniffi::export]
pub fn parse_filter(src: String, visible_types: Vec<UTypeDef>) -> Result<(), BridgeError> {
    let defs: Vec<core_model::TypeDef> = visible_types
        .iter()
        .map(typedef_from_ffi)
        .collect::<Result<Vec<_>, BridgeError>>()?;
    let refs: Vec<&core_model::TypeDef> = defs.iter().collect();
    core_model::parse_checked(&src, &refs)
        .map(|_| ())
        .map_err(filter_error_to_bridge)
}

/// **求值** filter 表达式。
///
/// @param src 表达式文本（**先经 [`parse_filter`] 校验**）
/// @param ctx 块的上下文
/// @param today 「今天」（ISO8601 日期字符串）—— `today` / `today+N d` 的基准
/// @param visible_types 当前可见的类型定义
///
/// # Errors
///
/// 语法错误 / 引用未知属性 → [`BridgeError`]。
#[uniffi::export]
pub fn eval_filter(
    src: String,
    ctx: UFilterContext,
    today: String,
    visible_types: Vec<UTypeDef>,
) -> Result<bool, BridgeError> {
    let defs: Vec<core_model::TypeDef> = visible_types
        .iter()
        .map(typedef_from_ffi)
        .collect::<Result<Vec<_>, BridgeError>>()?;
    let refs: Vec<&core_model::TypeDef> = defs.iter().collect();
    let expr = core_model::parse_checked(&src, &refs).map_err(filter_error_to_bridge)?;

    // 求值上下文：块 + 它的属性
    let mut props = std::collections::BTreeMap::new();
    for p in &ctx.properties {
        props.insert(p.key.clone(), value_from_ffi(&p.value)?);
    }
    // 类型定义：按块的 `type_id` 取（找不到就用第一个可见类型）
    let def = refs
        .iter()
        .find(|t| t.type_id == ctx.type_id)
        .copied()
        .or_else(|| refs.first().copied());
    let ctx_adapter = FfiFilterContext {
        type_id: ctx.type_id,
        props,
        type_def: def,
    };
    Ok(core_model::eval_filter(&expr, &ctx_adapter, &today))
}

/// FFI 侧的 filter 求值上下文。
struct FfiFilterContext<'a> {
    type_id: String,
    props: std::collections::BTreeMap<String, core_model::Value>,
    type_def: Option<&'a core_model::TypeDef>,
}

impl core_model::FilterContext for FfiFilterContext<'_> {
    fn type_id(&self) -> &str {
        &self.type_id
    }
    fn prop(&self, key: &str) -> Option<core_model::Value> {
        self.props.get(key).cloned()
    }
    fn type_def(&self) -> Option<&core_model::TypeDef> {
        self.type_def
    }
}

/// `core-model` 的 filter 错误 → `BridgeError`。
fn filter_error_to_bridge(e: core_model::FilterError) -> BridgeError {
    BridgeError::Other {
        reason: e.to_string(),
    }
}

// ---------------------------------------------------------------- 导出

/// **导出为 JSON** —— 完整镜像（类型定义 + 块 + 墓碑）。
///
/// ⚠️ **格式规则全在 Rust**（`core-model::export`）—— Android 侧只负责
///    从 SQLite 读数据、组装 [`UExportBlock`]、把结果写出去。
///
/// @param types 类型定义（**全部导出** —— 即使只导一个类型的块，类型定义也要全带）
/// @param blocks 待导出的块
/// @param options 导出选项
///
/// # Errors
///
/// 类型定义非法 / 属性的值变体非法 → [`BridgeError`]。
#[uniffi::export]
pub fn export_json(
    types: Vec<UTypeDef>,
    blocks: Vec<UExportBlock>,
    options: UExportOptions,
) -> Result<String, BridgeError> {
    let export_types = export_types_from_ffi(&types)?;
    let export_blocks = export_blocks_from_ffi(&blocks)?;
    let opts = export_options_from_ffi(&options);
    Ok(core_model::export_to_json(
        &export_types,
        &export_blocks,
        &opts,
    ))
}

/// **导出为 Markdown** —— 人类可读（按类型分组 / 属性按声明顺序 / 回收站独立章节）。
///
/// # Errors
///
/// 类型定义非法 / 属性的值变体非法 → [`BridgeError`]。
#[uniffi::export]
pub fn export_markdown(
    types: Vec<UTypeDef>,
    blocks: Vec<UExportBlock>,
    options: UExportOptions,
) -> Result<String, BridgeError> {
    let export_types = export_types_from_ffi(&types)?;
    let export_blocks = export_blocks_from_ffi(&blocks)?;
    let opts = export_options_from_ffi(&options);
    Ok(core_model::export_to_markdown(
        &export_types,
        &export_blocks,
        &opts,
    ))
}

/// **解析导出 JSON** —— 导入回填的第一步（D65）。
///
/// ⚠️ **格式与校验规则全在 Rust**（`core-model::import`）—— Android 侧只负责
///    「选文件 → 读文本 → 交给本函数 → 预览确认 → 写库」。
///
/// 校验失败（非 JSON / `format` 不符 / `version` 不支持 / 字段缺失或非法）→
/// [`BridgeError::Other`]，**不产出半份数据** —— 调用方拿到 `Err` 就不该写任何东西。
///
/// @param text 导出文件全文（UTF-8）
/// @returns 解析后的类型定义与块（尚未判断已存在 / 尚未写库）
///
/// # Errors
///
/// 文件不是合法导出 → [`BridgeError`]（`reason` 是可直接给用户看的中文原因）。
#[uniffi::export]
pub fn import_json(text: String) -> Result<UImportArchive, BridgeError> {
    let archive = core_model::parse_export_json(&text).map_err(import_error_to_bridge)?;
    Ok(UImportArchive {
        types: archive.types.iter().map(typedef_to_ffi).collect(),
        blocks: archive.blocks.iter().map(export_block_to_ffi).collect(),
    })
}

/// `core-model` 的导入错误 → `BridgeError`。
///
/// ⚠️ `ImportError` 的 `Display` **不含 value 明文**（只含字段路径与原因）→ 可安全透传。
fn import_error_to_bridge(e: core_model::ImportError) -> BridgeError {
    BridgeError::Other {
        reason: e.to_string(),
    }
}

/// 一个导出块（core → FFI）。
fn export_block_to_ffi(b: &core_model::export::ExportBlock) -> UExportBlock {
    UExportBlock {
        block_id: b.id.clone(),
        type_id: b.type_id.clone(),
        created_at: b.created_at,
        updated_at: b.updated_at,
        deleted: b.deleted,
        deleted_at: b.deleted_at,
        deleted_lamport: b.deleted_lamport,
        deleted_device: b.deleted_device.clone(),
        deleted_instance: b.deleted_instance.clone(),
        properties: b
            .properties
            .iter()
            .map(|(key, value)| UExportProperty {
                key: key.clone(),
                value: value_to_ffi(value),
            })
            .collect(),
        property_tombstones: b
            .property_tombstones
            .iter()
            .map(|(key, t)| UPropertyTombstone {
                key: key.clone(),
                deleted_at: t.deleted_at,
                deleted_lamport: t.deleted_lamport,
                deleted_device: t.deleted_device.clone(),
                deleted_instance: t.deleted_instance.clone(),
            })
            .collect(),
    }
}

/// 类型定义（FFI → core）。
fn export_types_from_ffi(
    types: &[UTypeDef],
) -> Result<Vec<core_model::export::ExportType>, BridgeError> {
    types
        .iter()
        .map(|t| {
            Ok(core_model::export::ExportType {
                def: typedef_from_ffi(t)?,
            })
        })
        .collect()
}

/// 块（FFI → core）。
fn export_blocks_from_ffi(
    blocks: &[UExportBlock],
) -> Result<Vec<core_model::export::ExportBlock>, BridgeError> {
    blocks
        .iter()
        .map(|b| {
            let mut properties = std::collections::BTreeMap::new();
            for p in &b.properties {
                properties.insert(p.key.clone(), value_from_ffi(&p.value)?);
            }
            let mut tombstones = std::collections::BTreeMap::new();
            for t in &b.property_tombstones {
                tombstones.insert(
                    t.key.clone(),
                    core_model::export::PropertyTombstone {
                        deleted_at: t.deleted_at,
                        deleted_lamport: t.deleted_lamport,
                        deleted_device: t.deleted_device.clone(),
                        deleted_instance: t.deleted_instance.clone(),
                    },
                );
            }
            Ok(core_model::export::ExportBlock {
                id: b.block_id.clone(),
                type_id: b.type_id.clone(),
                created_at: b.created_at,
                updated_at: b.updated_at,
                deleted: b.deleted,
                deleted_at: b.deleted_at,
                deleted_lamport: b.deleted_lamport,
                deleted_device: b.deleted_device.clone(),
                deleted_instance: b.deleted_instance.clone(),
                properties,
                property_tombstones: tombstones,
            })
        })
        .collect()
}

/// 导出选项（FFI → core）。
fn export_options_from_ffi(o: &UExportOptions) -> core_model::export::ExportOptions {
    core_model::export::ExportOptions {
        exported_at: o.exported_at,
        type_filter: o.type_filter.clone(),
        include_trashed: o.include_trashed,
        exported_at_local: o.exported_at_local.clone(),
    }
}

// ---------------------------------------------------------------- 恢复码（S22）

/// **生成 12 词恢复码** —— S22 首次设置向导用。
///
/// 走 `core-crypto` 的 [`core_crypto::RootSeed`]：`generate()` → `to_mnemonic()`
/// （16 字节熵 = 128 bit，在 BIP39 里恒对应 12 词）。
///
/// ⚠️ **恢复码 = seed 本身** —— 调用方**不得**把它写进日志 / 剪贴板 / 崩溃上报
///    （`CLAUDE.md` §7.2）。本函数只负责生成，落盘与展示策略在 Android 侧。
///
/// # Errors
///
/// 系统熵源不可用 → [`BridgeError::Other`]。
/// 助记词编码意外产出空串（`bip39` 理论上不会失败）→ 同样报 [`BridgeError::Other`] ——
/// **宁可报错也不返回空串**（空串在 UI 上会变成 12 个空白格，用户以为"抄了"其实没抄）。
#[uniffi::export]
pub fn recovery_generate() -> Result<String, BridgeError> {
    let seed = core_crypto::RootSeed::generate().map_err(crypto_error_to_bridge)?;
    let mnemonic = seed.to_mnemonic();
    if mnemonic.is_empty() {
        return Err(BridgeError::Other {
            reason: "恢复码生成失败：助记词为空".to_owned(),
        });
    }
    Ok(mnemonic)
}

/// **校验恢复码** —— 用户输入 / 抄录回来的一串词是否是一条合法的 12 词助记词。
///
/// ⚠️ **规则全在 Rust**（`core-crypto` 的 `RootSeed::from_mnemonic`）——
///    BIP39 的**校验和**不是「12 个英文单词」就能过 → Android 侧不得自己写一套判定
///    （`CLAUDE.md` §3.2）。
///
/// @param mnemonic 用户输入的词串（空格分隔；首尾空白由 `bip39` 的解析器容忍）
/// @return `true` = 合法（校验和也对）；`false` = 非法（词数不对 / 有词不在词表 / 校验和错）
#[uniffi::export]
#[must_use]
pub fn recovery_validate(mnemonic: String) -> bool {
    core_crypto::RootSeed::from_mnemonic(&mnemonic).is_ok()
}

/// `core-crypto` 的错误 → `BridgeError`。
///
/// ⚠️ `CryptoError` 的 `Display` **不含密钥 / 密文 / 明文**（见其文档）→ 可以安全透传。
fn crypto_error_to_bridge(e: core_crypto::CryptoError) -> BridgeError {
    BridgeError::Other {
        reason: e.to_string(),
    }
}

// ---------------------------------------------------------------- 测试

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> UTypeDef {
        UTypeDef {
            type_id: "todo".to_owned(),
            label: "待办".to_owned(),
            icon: Some("check".to_owned()),
            props: vec![UPropDef {
                key: "body".to_owned(),
                label: "内容".to_owned(),
                value_type: "Text".to_owned(),
                values: Vec::new(),
                required: true,
                writer: "User".to_owned(),
                ui_hint: "Body".to_owned(),
                default_value: None,
                max_len: Some(8192),
            }],
            defaults: Vec::new(),
            sort_spec: USortSpec {
                primary: USortKey {
                    prop: "body".to_owned(),
                    dir: "Asc".to_owned(),
                },
                fallback: None,
            },
            schema_version: 1,
        }
    }

    #[test]
    fn 编码解码往返一致() {
        let def = sample();
        let entries = encode_type_def(def.clone()).unwrap();
        assert!(!entries.is_empty());
        let back = decode_type_def("todo".to_owned(), entries).unwrap();
        assert_eq!(back.type_id, def.type_id);
        assert_eq!(back.label, def.label);
        assert_eq!(back.props.len(), 1);
    }

    #[test]
    fn 未知字面量被拒() {
        let mut def = sample();
        def.props[0].value_type = "Nope".to_owned();
        let err = encode_type_def(def).unwrap_err();
        assert!(matches!(err, BridgeError::InvalidValue { .. }));
    }

    #[test]
    fn 缺必填字段被拒() {
        let entries: Vec<UEntry> = vec![UEntry {
            key: "schema_version".to_owned(),
            value: UValue {
                kind: "Num".to_owned(),
                text: None,
                num: Some(1.0),
                flag: None,
                list: None,
            },
        }];
        let err = decode_type_def("todo".to_owned(), entries).unwrap_err();
        assert!(matches!(err, BridgeError::MissingField { .. }));
    }

    // ───────────────────── 视图 filter ─────────────────────

    fn filter_type() -> UTypeDef {
        UTypeDef {
            type_id: "todo".to_owned(),
            label: "待办".to_owned(),
            icon: None,
            props: vec![
                UPropDef {
                    key: "body".to_owned(),
                    label: "内容".to_owned(),
                    value_type: "Text".to_owned(),
                    values: Vec::new(),
                    required: true,
                    writer: "User".to_owned(),
                    ui_hint: "Title".to_owned(),
                    default_value: None,
                    max_len: Some(8192),
                },
                UPropDef {
                    key: "status".to_owned(),
                    label: "状态".to_owned(),
                    value_type: "Enum".to_owned(),
                    values: vec![UValueOption {
                        value: "inbox".to_owned(),
                        label: "收集箱".to_owned(),
                        color: None,
                        terminal: false,
                        order: 0,
                    }],
                    required: false,
                    writer: "User".to_owned(),
                    ui_hint: "Badge".to_owned(),
                    default_value: None,
                    max_len: None,
                },
                UPropDef {
                    key: "due".to_owned(),
                    label: "截止".to_owned(),
                    value_type: "Date".to_owned(),
                    values: Vec::new(),
                    required: false,
                    writer: "User".to_owned(),
                    ui_hint: "Row".to_owned(),
                    default_value: None,
                    max_len: None,
                },
            ],
            defaults: Vec::new(),
            sort_spec: USortSpec {
                primary: USortKey {
                    prop: "body".to_owned(),
                    dir: "Asc".to_owned(),
                },
                fallback: None,
            },
            schema_version: 1,
        }
    }

    #[test]
    fn filter解析校验通过() {
        assert!(parse_filter("status == \"inbox\"".to_owned(), vec![filter_type()]).is_ok());
        assert!(parse_filter("has due".to_owned(), vec![filter_type()]).is_ok());
    }

    #[test]
    fn filter引用未知属性被拒() {
        let err = parse_filter("nosuch = 1".to_owned(), vec![filter_type()]).unwrap_err();
        assert!(matches!(err, BridgeError::Other { .. }), "实际 {err:?}");
    }

    #[test]
    fn filter求值走权威规则() {
        let ctx = UFilterContext {
            type_id: "todo".to_owned(),
            properties: vec![UExportProperty {
                key: "status".to_owned(),
                value: UValue {
                    kind: "Enum".to_owned(),
                    text: Some("open".to_owned()),
                    num: None,
                    flag: None,
                    list: None,
                },
            }],
        };
        let types = vec![filter_type()];
        assert!(eval_filter(
            "status == \"open\"".to_owned(),
            ctx.clone(),
            "2026-11-13".to_owned(),
            types.clone(),
        )
        .unwrap());
        assert!(!eval_filter(
            "status == \"inbox\"".to_owned(),
            ctx,
            "2026-11-13".to_owned(),
            types,
        )
        .unwrap());
    }

    #[test]
    fn 预置视图清单非空且id唯一() {
        let views = preset_views();
        assert!(!views.is_empty(), "预置视图清单不能为空");
        let mut ids: Vec<&str> = views.iter().map(|v| v.id.as_str()).collect();
        let total = ids.len();
        ids.sort_unstable();
        ids.dedup();
        assert_eq!(ids.len(), total, "预置视图 ID 必须唯一");
    }

    #[test]
    fn 预置视图的表达式可解析() {
        for v in preset_views() {
            let Some(expr) = v.expr else { continue };
            assert!(
                parse_filter(expr.clone(), vec![filter_type()]).is_ok(),
                "预置视图 `{}` 的表达式 `{expr}` 解析失败",
                v.label
            );
        }
    }

    // ───────────────────── 导出 ─────────────────────

    fn sample_block() -> UExportBlock {
        UExportBlock {
            block_id: "01ABCDEFGHJKMNPQRSTVWXYZ01".to_owned(),
            type_id: "todo".to_owned(),
            created_at: 1_762_300_000_000,
            updated_at: 1_762_300_000_000,
            deleted: false,
            deleted_at: 0,
            deleted_lamport: 0,
            deleted_device: String::new(),
            deleted_instance: String::new(),
            properties: vec![UExportProperty {
                key: "body".to_owned(),
                value: UValue {
                    kind: "Text".to_owned(),
                    text: Some("开会讨论定价方案".to_owned()),
                    num: None,
                    flag: None,
                    list: None,
                },
            }],
            property_tombstones: Vec::new(),
        }
    }

    fn sample_options() -> UExportOptions {
        UExportOptions {
            exported_at: 1_762_300_000_000,
            type_filter: None,
            include_trashed: true,
            exported_at_local: None,
        }
    }

    #[test]
    fn 导出json含类型与块() {
        let json = export_json(
            vec![filter_type()],
            vec![sample_block()],
            sample_options(),
        )
        .unwrap();
        assert!(json.contains("\"format\": \"znote-export\""), "{json}");
        assert!(json.contains("\"type_id\": \"todo\""), "{json}");
        assert!(json.contains("开会讨论定价方案"), "{json}");
    }

    #[test]
    fn 导出markdown按类型分组() {
        let md = export_markdown(
            vec![filter_type()],
            vec![sample_block()],
            sample_options(),
        )
        .unwrap();
        assert!(md.contains("## 待办"), "{md}");
        assert!(md.contains("### 开会讨论定价方案"), "{md}");
    }

    // ───────────────────── 导入（D65）─────────────────────

    #[test]
    fn import_json解析export_json的产物() {
        let types = vec![filter_type()];
        let blocks = vec![sample_block()];
        let json = export_json(types.clone(), blocks.clone(), sample_options()).unwrap();

        let archive = import_json(json).expect("自己导出的 JSON 必须能读回来");
        assert_eq!(archive.types, types, "类型定义必须原样回来");
        assert_eq!(archive.blocks, blocks, "块必须原样回来（含属性与墓碑）");
    }

    #[test]
    fn import_json拒绝非导出文件() {
        let err = import_json("{}".to_owned()).unwrap_err();
        match err {
            BridgeError::Other { reason } => {
                assert!(reason.contains("format"), "原因应指出 format：{reason}")
            }
            other => panic!("应为 Other，实际 {other:?}"),
        }
        let err = import_json("not json".to_owned()).unwrap_err();
        assert!(matches!(err, BridgeError::Other { .. }));
    }

    #[test]
    fn import_json保留块级与属性级墓碑() {
        let mut b = sample_block();
        b.deleted = true;
        b.deleted_at = 1_762_250_000_000;
        b.deleted_lamport = 42;
        b.deleted_device = "local".to_owned();
        b.deleted_instance = "a".to_owned();
        b.property_tombstones = vec![UPropertyTombstone {
            key: "due".to_owned(),
            deleted_at: 1_762_300_100_000,
            deleted_lamport: 77,
            deleted_device: "local".to_owned(),
            deleted_instance: "a".to_owned(),
        }];
        let json = export_json(vec![filter_type()], vec![b.clone()], sample_options()).unwrap();

        let archive = import_json(json).unwrap();
        assert_eq!(archive.blocks, vec![b]);
    }
    // ───────────────────── 墓碑与仲裁（V2.25）─────────────────────

    /// 一个存活的属性。
    ///
    /// ⚠️ **Rust 侧的字段名是 snake_case** —— UniFFI 只在**生成 Kotlin 时**转成
    ///    camelCase，Rust 侧保持 Rust 命名。
    fn live_prop(lamport: u64) -> UProperty {
        UProperty {
            block_id: "b1".to_owned(),
            key: "due".to_owned(),
            value: UValue {
                kind: "Text".to_owned(),
                text: Some("2026-12-01".to_owned()),
                num: None,
                flag: None,
                list: None,
            },
            lamport,
            device_id: "dev-a".to_owned(),
            instance: "inst-1".to_owned(),
            ts: 1_000,
            deleted: false,
            deleted_lamport: 0,
            deleted_device: String::new(),
            deleted_instance: String::new(),
            deleted_at: 0,
        }
    }

    /// 一个属性级墓碑。
    ///
    /// ⚠️ **UniFFI 的 record 在 Rust 侧不是 data class** → 没有 `copy` 方法
    ///    （Kotlin 侧才是 data class）→ 只能显式构造。
    fn tombstone_of(p: &UProperty, deleted_lamport: u64) -> UProperty {
        UProperty {
            block_id: p.block_id.clone(),
            key: p.key.clone(),
            value: p.value.clone(),
            lamport: p.lamport,
            device_id: p.device_id.clone(),
            instance: p.instance.clone(),
            ts: p.ts,
            deleted: true,
            deleted_lamport,
            deleted_device: "dev-b".to_owned(),
            deleted_instance: "inst-1".to_owned(),
            deleted_at: 2_000,
        }
    }

    #[test]
    fn 属性级合并走权威规则_墓碑胜出() {
        let live = live_prop(10);
        let tomb = tombstone_of(&live, 20);
        let merged = merge_property(live, tomb).unwrap();
        assert!(merged.deleted, "墓碑 lamport 更大 → 属性应消失");
    }

    #[test]
    fn 属性级合并走权威规则_再写一次即复活() {
        let live = live_prop(10);
        let tomb = tombstone_of(&live, 20);
        let new_write = UProperty {
            lamport: 30,
            deleted: false,
            deleted_lamport: 0,
            ..tombstone_of(&live, 20)
        };
        let merged = merge_property(tomb, new_write).unwrap();
        assert!(!merged.deleted, "更大的 lamport 写入 → 属性复活");
        assert_eq!(merged.value.text, Some("2026-12-01".to_owned()));
    }

    #[test]
    fn 属性级合并拒绝不同属性() {
        let a = live_prop(10);
        let b = UProperty {
            key: "body".to_owned(),
            ..live_prop(11)
        };
        let error = merge_property(a, b).err();
        assert!(error.is_some(), "两侧不是同一属性时必须报错");
    }

    #[test]
    fn 块级删除状态合并走权威规则() {
        let deleted = UBlockDeletion {
            block_id: "b1".to_owned(),
            deleted: true,
            deleted_at: 2_000,
            deleted_lamport: 100,
            deleted_device: "dev-a".to_owned(),
            deleted_instance: "inst-1".to_owned(),
        };
        let restore = UBlockDeletion {
            block_id: "b1".to_owned(),
            deleted: false,
            deleted_at: 3_000,
            deleted_lamport: 200,
            deleted_device: "dev-b".to_owned(),
            deleted_instance: "inst-1".to_owned(),
        };
        let merged = merge_block_deletion(deleted, restore).unwrap();
        assert!(!merged.deleted, "更大的 deleted_lamport → 恢复胜出 → 块复活");
        assert_eq!(merged.deleted_lamport, 200);
    }

    #[test]
    fn 块级删除状态平手保持先到的值() {
        let first = UBlockDeletion {
            block_id: "b1".to_owned(),
            deleted: true,
            deleted_at: 2_000,
            deleted_lamport: 100,
            deleted_device: "dev-a".to_owned(),
            deleted_instance: "inst-1".to_owned(),
        };
        let same_meta = UBlockDeletion {
            block_id: "b1".to_owned(),
            deleted: false,
            deleted_at: 9_000,
            deleted_lamport: 100,
            deleted_device: "dev-a".to_owned(),
            deleted_instance: "inst-1".to_owned(),
        };
        let merged = merge_block_deletion(first, same_meta).unwrap();
        assert!(merged.deleted, "平手 → 保持先到的值");
        assert_eq!(merged.deleted_at, 2_000);
    }

    #[test]
    fn lamport_next_after严格递增() {
        assert_eq!(lamport_next_after(0), 1);
        assert_eq!(lamport_next_after(41), 42);
        assert_eq!(lamport_next_after(1_700_000_000_000), 1_700_000_000_001);
    }

    #[test]
    fn 仲裁比较与权威定义一致() {
        assert_eq!(
            cmp_arbitration_meta(10, "aaa".to_owned(), "i1".to_owned(), 11, "aaa".to_owned(), "i1".to_owned()),
            -1
        );
        assert_eq!(
            cmp_arbitration_meta(10, "aaa".to_owned(), "i1".to_owned(), 10, "bbb".to_owned(), "i1".to_owned()),
            -1
        );
        assert_eq!(
            cmp_arbitration_meta(10, "aaa".to_owned(), "i1".to_owned(), 10, "aaa".to_owned(), "i1".to_owned()),
            0
        );
        assert_eq!(
            cmp_arbitration_meta(11, "aaa".to_owned(), "i1".to_owned(), 10, "bbb".to_owned(), "i1".to_owned()),
            1
        );
    }

    #[test]
    fn 回收站可见期边界() {
        let now = 1_700_000_000_000_i64;
        let day = 86_400_000_i64;
        assert!(is_visible_in_trash(now, 3, now));
        assert!(!is_visible_in_trash(now - 3 * day, 3, now));
        assert!(is_visible_in_trash(now - 3 * day + 1, 3, now));
        assert!(!is_visible_in_trash(0, 3, now));
    }

    #[test]
    fn 回收站剩余天数向上取整() {
        let now = 1_700_000_000_000_i64;
        let day = 86_400_000_i64;
        assert_eq!(remaining_visibility_days(now - day, 3, now), 2);
        assert_eq!(remaining_visibility_days(now - 3 * day + 1, 3, now), 1);
        assert_eq!(remaining_visibility_days(now - 3 * day, 3, now), -1);
        assert_eq!(remaining_visibility_days(0, 3, now), 0);
    }

    // ---- S22 恢复码（首次设置向导）----

    #[test]
    fn 恢复码生成是十二个词且自校验通过() {
        let m = recovery_generate().unwrap();
        let words: Vec<&str> = m.split_whitespace().collect();
        assert_eq!(words.len(), 12, "16 字节熵在 BIP39 里恒对应 12 词");
        assert!(recovery_validate(m), "自己生成的恢复码必须能通过校验");
    }

    #[test]
    fn 两次生成的恢复码不同() {
        // 熵来自 CSPRNG —— 撞车概率 2^-128，出现即说明生成路径退化成常量
        let a = recovery_generate().unwrap();
        let b = recovery_generate().unwrap();
        assert_ne!(a, b);
    }

    #[test]
    fn 恢复码校验认bip39校验和() {
        // 全零熵的官方测试向量：11 个 abandon + about（校验和正确）
        let valid = "abandon abandon abandon abandon abandon abandon \
                     abandon abandon abandon abandon abandon about";
        assert!(recovery_validate(valid.to_owned()));
        // 同样 12 个词但校验和错（全 abandon）→ 必须判非法
        let bad_checksum = "abandon abandon abandon abandon abandon abandon \
                            abandon abandon abandon abandon abandon abandon";
        assert!(!recovery_validate(bad_checksum.to_owned()));
    }

    #[test]
    fn 恢复码校验拒绝非法输入() {
        // 空串 / 词数不足 / 词不在 BIP39 词表 / 尾部空白以外的多余分隔
        assert!(!recovery_validate(String::new()));
        assert!(!recovery_validate("abandon abandon abandon".to_owned()));
        assert!(!recovery_validate("zzzz zzzz zzzz zzzz zzzz zzzz zzzz zzzz zzzz zzzz zzzz zzzz".to_owned()));
    }
}

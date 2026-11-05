//! 类型定义的扁平存储编解码（D22）。
//!
//! `TypeDef` **不作为一个整体值存储**：它被打平成一组扁平的 `Property`，
//! 每条的 `key` 用路径语法寻址，`value` 只用 [`Value`] 已有的 7 个变体。
//!
//! 权威规格见 `docs/SPEC-core-model.md` §1.2.1，决策理由见
//! `docs/DESIGN-decisions.md` D22。
//!
//! **为什么这样切**：打平后 per-field LWW 才真正作用到类型定义上
//! （SPEC §6 用例 11/12 从「文档成立」变成「实现成立」），且 `Value` 枚举不变——
//! 序列化格式稳定，不影响加密方案与未来密文结构。
//!
//! 本模块是**纯函数**：不碰 IO、不产生 `Property` 的版本元信息
//! （`lamport` / `device_id` / `instance` / `ts` 由调用方补齐）。

use crate::types::{
    is_valid_identifier, DefinitionError, Dir, PropDef, SortKey, SortSpec, TypeDef, UiHint, Value,
    ValueOption, ValueType, Writer,
};
use std::collections::BTreeMap;
use thiserror::Error;

/// 类型定义编解码错误。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum TypeDefCodecError {
    /// 标识符不合法（属性 key / 枚举字面量 / 类型 ID）
    #[error("{kind} `{value}` 不合法：只允许 `[A-Za-z0-9_-]`，长度 1..=64")]
    InvalidIdentifier {
        /// 标识符的种类，如「属性 key」
        kind: &'static str,
        /// 出问题的字面量
        value: String,
    },
    /// 必填字段缺失
    #[error("类型定义缺少必填字段 `{field}`")]
    MissingField {
        /// 缺失的字段路径，如 `prop/body/value_type`
        field: String,
    },
    /// 已知 key 的取值非法
    #[error("类型定义字段 `{key}` 取值非法：{reason}")]
    InvalidValue {
        /// 出问题的 key
        key: String,
        /// 原因（固定短语，便于断言与本地化）
        reason: &'static str,
    },
    /// 同一属性重复定义
    #[error("类型定义中属性 `{key}` 重复定义")]
    DuplicateProp {
        /// 重复的属性 key
        key: String,
    },
    /// 同一枚举选项重复定义
    #[error("属性 `{prop}` 的枚举选项 `{literal}` 重复定义")]
    DuplicateValueOption {
        /// 所属属性 key
        prop: String,
        /// 重复的枚举字面量
        literal: String,
    },
    /// 同一默认属性值重复定义
    #[error("类型定义中默认属性值 `{key}` 重复定义")]
    DuplicateDefault {
        /// 重复的属性 key
        key: String,
    },
    /// 输入中存在完全相同的 key 两次
    #[error("类型定义中出现重复的 key `{key}`")]
    DuplicateKey {
        /// 重复的 key
        key: String,
    },
    /// 类型定义本身不合法（key 字符集、重复定义、默认值不自洽等）
    #[error("类型定义非法：{0}")]
    InvalidDefinition(#[from] DefinitionError),
}

/// 把 [`TypeDef`] 编码成一组扁平条目 `(key, value)`。
///
/// **输出顺序是确定的**：`props` 按 key 排序、`values` 按枚举字面量排序、
/// `defaults` 按 key 排序。相同输入永远得到相同字节序列——这是幂等同步的前提。
///
/// 顶层字段（`label` / `icon` / `schema_version`）不参与排序，固定排在最前。
///
/// # 错误
///
/// - 类型定义本身不合法（key 字符集、重复定义、默认值不自洽）→
///   [`TypeDefCodecError::InvalidDefinition`]，内层是 [`DefinitionError`]
pub fn encode_type_def(def: &TypeDef) -> Result<Vec<(String, Value)>, TypeDefCodecError> {
    // 合法性校验是**唯一入口**：`TypeDef::validate`。编解码两边共用同一套规则，
    // 避免"能编码但定义自相矛盾"或"解出来却不自洽"。
    def.validate()?;

    let mut out: Vec<(String, Value)> = Vec::new();

    out.push(("label".to_owned(), Value::Text(def.label.clone())));
    if let Some(icon) = &def.icon {
        out.push(("icon".to_owned(), Value::Text(icon.clone())));
    }
    out.push((
        "schema_version".to_owned(),
        Value::Num(f64::from(def.schema_version)),
    ));

    out.push((
        "sort/primary/prop".to_owned(),
        Value::Text(def.sort_spec.primary.prop.clone()),
    ));
    out.push((
        "sort/primary/dir".to_owned(),
        Value::Text(def.sort_spec.primary.dir.as_literal().to_owned()),
    ));
    if let Some(fallback) = &def.sort_spec.fallback {
        out.push((
            "sort/fallback/prop".to_owned(),
            Value::Text(fallback.prop.clone()),
        ));
        out.push((
            "sort/fallback/dir".to_owned(),
            Value::Text(fallback.dir.as_literal().to_owned()),
        ));
    }

    let mut defaults: Vec<&(String, Value)> = def.defaults.iter().collect();
    defaults.sort_by(|a, b| a.0.cmp(&b.0));
    for (key, value) in defaults {
        out.push((format!("default/{key}"), value.clone()));
    }

    let mut props: Vec<&PropDef> = def.props.iter().collect();
    props.sort_by(|a, b| a.key.cmp(&b.key));
    for prop in props {
        out.extend(encode_prop(prop));
    }

    Ok(out)
}

/// 把一组扁平条目解码回 [`TypeDef`]。
///
/// `type_id` 由调用方提供（`type:todo` 块 ID 已隐含它，无需在载荷里重复）。
///
/// **未知 key 一律忽略**（向前兼容：新版本写的字段，旧客户端跳过，
/// 而不是整个类型定义读不出来）。**已知 key 的取值非法一律报错**。
///
/// 缺省值（协议缺省，非业务规则）：`required`=`false`、`writer`=`User`、
/// `ui_hint`=`Body`、`max_len`=无、`default`=无、`icon`=无、`sort/fallback`=无。
///
/// # 错误
///
/// - 必填字段缺失 → [`TypeDefCodecError::MissingField`]
/// - 已知 key 取值非法 → [`TypeDefCodecError::InvalidValue`]
/// - 标识符不合法 → [`TypeDefCodecError::InvalidIdentifier`]
/// - 同一 key 出现两次 → [`TypeDefCodecError::DuplicateKey`]
pub fn decode_type_def(
    type_id: &str,
    entries: &[(String, Value)],
) -> Result<TypeDef, TypeDefCodecError> {
    if !is_valid_identifier(type_id) {
        return Err(TypeDefCodecError::InvalidIdentifier {
            kind: "类型 ID",
            value: type_id.to_owned(),
        });
    }

    let mut label: Option<String> = None;
    let mut icon: Option<String> = None;
    let mut schema_version: Option<u32> = None;
    let mut sort_primary = SortBuilder::default();
    let mut sort_fallback: Option<SortBuilder> = None;
    let mut defaults: BTreeMap<String, Value> = BTreeMap::new();
    let mut props: BTreeMap<String, PropBuilder> = BTreeMap::new();
    let mut seen_keys: BTreeMap<&str, ()> = BTreeMap::new();

    for (key, value) in entries {
        if seen_keys.insert(key.as_str(), ()).is_some() {
            return Err(TypeDefCodecError::DuplicateKey { key: key.clone() });
        }
        let segs: Vec<&str> = key.split('/').collect();
        match segs.as_slice() {
            ["label"] => label = Some(expect_text(key, value)?),
            ["icon"] => icon = Some(expect_text(key, value)?),
            ["schema_version"] => schema_version = Some(expect_u32(key, value)?),
            ["sort", "primary", "prop"] => sort_primary.prop = Some(expect_text(key, value)?),
            ["sort", "primary", "dir"] => sort_primary.dir = Some(expect_dir(key, value)?),
            ["sort", "fallback", "prop"] => {
                sort_fallback
                    .get_or_insert_with(SortBuilder::default)
                    .prop = Some(expect_text(key, value)?);
            }
            ["sort", "fallback", "dir"] => {
                sort_fallback
                    .get_or_insert_with(SortBuilder::default)
                    .dir = Some(expect_dir(key, value)?);
            }
            ["default", prop_key] => {
                check_identifier("属性 key", prop_key)?;
                defaults.insert((*prop_key).to_owned(), value.clone());
            }
            ["prop", prop_key, field] => {
                check_identifier("属性 key", prop_key)?;
                let builder = props.entry((*prop_key).to_owned()).or_default();
                match *field {
                    "label" => builder.label = Some(expect_text(key, value)?),
                    "value_type" => {
                        builder.value_type =
                            Some(expect_value_type(key, value)?);
                    }
                    "required" => builder.required = expect_bool(key, value)?,
                    "writer" => builder.writer = Some(expect_writer(key, value)?),
                    "ui_hint" => builder.ui_hint = Some(expect_ui_hint(key, value)?),
                    "max_len" => builder.max_len = Some(expect_u32(key, value)?),
                    "default" => builder.default_value = Some(value.clone()),
                    // 未知字段：忽略（向前兼容）
                    _ => {}
                }
            }
            ["prop", prop_key, "values", literal, field] => {
                check_identifier("属性 key", prop_key)?;
                check_identifier("枚举字面量", literal)?;
                let builder = props.entry((*prop_key).to_owned()).or_default();
                let option = builder.values.entry((*literal).to_owned()).or_default();
                match *field {
                    "label" => option.label = Some(expect_text(key, value)?),
                    "color" => option.color = Some(expect_text(key, value)?),
                    "terminal" => option.terminal = expect_bool(key, value)?,
                    "order" => option.order = expect_i32(key, value)?,
                    // 未知字段：忽略
                    _ => {}
                }
            }
            // 未知 key：忽略（向前兼容）
            _ => {}
        }
    }

    let props = props
        .into_iter()
        .map(|(key, builder)| builder.finish(key))
        .collect::<Result<Vec<PropDef>, _>>()?;

    let primary = SortKey {
        prop: sort_primary.prop.ok_or_else(|| TypeDefCodecError::MissingField {
            field: "sort/primary/prop".to_owned(),
        })?,
        dir: sort_primary.dir.ok_or_else(|| TypeDefCodecError::MissingField {
            field: "sort/primary/dir".to_owned(),
        })?,
    };
    let fallback = match sort_fallback {
        Some(f) => Some(SortKey {
            prop: f.prop.ok_or_else(|| TypeDefCodecError::MissingField {
                field: "sort/fallback/prop".to_owned(),
            })?,
            dir: f.dir.ok_or_else(|| TypeDefCodecError::MissingField {
                field: "sort/fallback/dir".to_owned(),
            })?,
        }),
        None => None,
    };

    let decoded = TypeDef {
        type_id: type_id.to_owned(),
        label: label.ok_or_else(|| TypeDefCodecError::MissingField {
            field: "label".to_owned(),
        })?,
        icon,
        props,
        defaults: defaults.into_iter().collect(),
        sort_spec: SortSpec {
            primary,
            fallback,
        },
        schema_version: schema_version.ok_or_else(|| TypeDefCodecError::MissingField {
            field: "schema_version".to_owned(),
        })?,
    };

    // 与编码走同一套合法性规则：解出来的定义必须自洽
    // （默认值类型对得上、`defaults` 引用的是已声明的属性）。
    decoded.validate()?;

    Ok(decoded)
}

/// 编码单个属性定义。
///
/// 合法性已由 [`TypeDef::validate`] 保证，这里只负责展开。
fn encode_prop(prop: &PropDef) -> Vec<(String, Value)> {
    let prefix = format!("prop/{}", prop.key);
    let mut out = Vec::new();
    out.push((format!("{prefix}/label"), Value::Text(prop.label.clone())));
    out.push((
        format!("{prefix}/value_type"),
        Value::Text(prop.value_type.variant_name().to_owned()),
    ));
    out.push((format!("{prefix}/required"), Value::Bool(prop.required)));
    out.push((
        format!("{prefix}/writer"),
        Value::Text(prop.writer.as_literal().to_owned()),
    ));
    out.push((
        format!("{prefix}/ui_hint"),
        Value::Text(prop.ui_hint.as_literal().to_owned()),
    ));
    if let Some(max_len) = prop.max_len {
        out.push((format!("{prefix}/max_len"), Value::Num(f64::from(max_len))));
    }
    if let Some(default_value) = &prop.default_value {
        out.push((format!("{prefix}/default"), default_value.clone()));
    }

    let mut options: Vec<&ValueOption> = prop.values.iter().collect();
    options.sort_by(|a, b| a.value.cmp(&b.value));
    for option in options {
        let opt_prefix = format!("{prefix}/values/{}", option.value);
        out.push((format!("{opt_prefix}/value"), Value::Text(option.value.clone())));
        out.push((format!("{opt_prefix}/label"), Value::Text(option.label.clone())));
        if let Some(color) = &option.color {
            out.push((format!("{opt_prefix}/color"), Value::Text(color.clone())));
        }
        out.push((format!("{opt_prefix}/terminal"), Value::Bool(option.terminal)));
        out.push((
            format!("{opt_prefix}/order"),
            Value::Num(f64::from(option.order)),
        ));
    }

    out
}

/// 排序键的中间构建态。
#[derive(Debug, Default)]
struct SortBuilder {
    prop: Option<String>,
    dir: Option<Dir>,
}

/// 属性定义的中间构建态。
///
/// 用 `Option<T>` 区分「未指定」与「显式取默认值」——
/// `max_len` 未指定 = 无上限，`default_value` 未指定 = 无默认值。
#[derive(Debug, Default)]
struct PropBuilder {
    label: Option<String>,
    value_type: Option<ValueType>,
    required: bool,
    writer: Option<Writer>,
    ui_hint: Option<UiHint>,
    max_len: Option<u32>,
    default_value: Option<Value>,
    values: BTreeMap<String, OptionBuilder>,
}

impl PropBuilder {
    /// 组装成最终的 [`PropDef`]。
    fn finish(self, key: String) -> Result<PropDef, TypeDefCodecError> {
        let mut values = self
            .values
            .into_iter()
            .map(|(literal, option)| {
                Ok(ValueOption {
                    value: literal.clone(),
                    label: option.label.ok_or_else(|| {
                        TypeDefCodecError::MissingField {
                            field: format!("prop/{key}/values/{literal}/label"),
                        }
                    })?,
                    color: option.color,
                    terminal: option.terminal,
                    order: option.order,
                })
            })
            .collect::<Result<Vec<ValueOption>, TypeDefCodecError>>()?;
        // 枚举选项的展示顺序由业务字段 `order` 决定，不是字面量字典序
        // （字面量字典序只用于编码时的确定性输出）。`order` 相同时用字面量兜底。
        values.sort_by(|a, b| a.order.cmp(&b.order).then(a.value.cmp(&b.value)));

        Ok(PropDef {
            label: self.label.ok_or_else(|| TypeDefCodecError::MissingField {
                field: format!("prop/{key}/label"),
            })?,
            value_type: self.value_type.ok_or_else(|| TypeDefCodecError::MissingField {
                field: format!("prop/{key}/value_type"),
            })?,
            required: self.required,
            writer: self.writer.unwrap_or(Writer::User),
            ui_hint: self.ui_hint.unwrap_or(UiHint::Body),
            max_len: self.max_len,
            default_value: self.default_value,
            key,
            values,
        })
    }
}

/// 枚举选项的中间构建态。
#[derive(Debug, Default)]
struct OptionBuilder {
    label: Option<String>,
    color: Option<String>,
    terminal: bool,
    order: i32,
}

/// 校验标识符合法性。
fn check_identifier(kind: &'static str, value: &str) -> Result<(), TypeDefCodecError> {
    if is_valid_identifier(value) {
        Ok(())
    } else {
        Err(TypeDefCodecError::InvalidIdentifier {
            kind,
            value: value.to_owned(),
        })
    }
}

/// 取文本值。
fn expect_text(key: &str, value: &Value) -> Result<String, TypeDefCodecError> {
    match value {
        Value::Text(s) => Ok(s.clone()),
        _ => Err(TypeDefCodecError::InvalidValue {
            key: key.to_owned(),
            reason: "期望文本",
        }),
    }
}

/// 取布尔值。
fn expect_bool(key: &str, value: &Value) -> Result<bool, TypeDefCodecError> {
    match value {
        Value::Bool(b) => Ok(*b),
        _ => Err(TypeDefCodecError::InvalidValue {
            key: key.to_owned(),
            reason: "期望布尔值",
        }),
    }
}

/// 取无符号整数。
fn expect_u32(key: &str, value: &Value) -> Result<u32, TypeDefCodecError> {
    match value {
        Value::Num(n) => {
            if n.is_finite() && *n >= 0.0 && n.fract() == 0.0 && *n <= f64::from(u32::MAX) {
                Ok(*n as u32)
            } else {
                Err(TypeDefCodecError::InvalidValue {
                    key: key.to_owned(),
                    reason: "期望非负整数",
                })
            }
        }
        _ => Err(TypeDefCodecError::InvalidValue {
            key: key.to_owned(),
            reason: "期望非负整数",
        }),
    }
}

/// 取有符号整数。
fn expect_i32(key: &str, value: &Value) -> Result<i32, TypeDefCodecError> {
    match value {
        Value::Num(n) => {
            if n.is_finite() && n.fract() == 0.0 && *n >= f64::from(i32::MIN) && *n <= f64::from(i32::MAX)
            {
                Ok(*n as i32)
            } else {
                Err(TypeDefCodecError::InvalidValue {
                    key: key.to_owned(),
                    reason: "期望整数",
                })
            }
        }
        _ => Err(TypeDefCodecError::InvalidValue {
            key: key.to_owned(),
            reason: "期望整数",
        }),
    }
}

/// 取值类型字面量。
fn expect_value_type(key: &str, value: &Value) -> Result<ValueType, TypeDefCodecError> {
    let text = expect_text(key, value)?;
    ValueType::from_literal(&text).ok_or_else(|| TypeDefCodecError::InvalidValue {
        key: key.to_owned(),
        reason: "不是合法的值类型",
    })
}

/// 取写入者字面量。
fn expect_writer(key: &str, value: &Value) -> Result<Writer, TypeDefCodecError> {
    let text = expect_text(key, value)?;
    Writer::from_literal(&text).ok_or_else(|| TypeDefCodecError::InvalidValue {
        key: key.to_owned(),
        reason: "不是合法的写入者",
    })
}

/// 取 UI 角色字面量。
fn expect_ui_hint(key: &str, value: &Value) -> Result<UiHint, TypeDefCodecError> {
    let text = expect_text(key, value)?;
    UiHint::from_literal(&text).ok_or_else(|| TypeDefCodecError::InvalidValue {
        key: key.to_owned(),
        reason: "不是合法的 UI 角色",
    })
}

/// 取排序方向字面量。
fn expect_dir(key: &str, value: &Value) -> Result<Dir, TypeDefCodecError> {
    let text = expect_text(key, value)?;
    Dir::from_literal(&text).ok_or_else(|| TypeDefCodecError::InvalidValue {
        key: key.to_owned(),
        reason: "不是合法的排序方向",
    })
}

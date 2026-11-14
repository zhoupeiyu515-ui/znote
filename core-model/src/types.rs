//! Z-Note 类型系统与数据模型。
//!
//! 本模块是**纯数据定义 + 纯校验**，不含 IO、网络或平台依赖。
//! 权威规格见 `docs/SPEC-core-model.md`（§1 数据模型、§2 写入者分区）。

use serde::{Deserialize, Serialize};
use std::cmp::Ordering;
use std::collections::BTreeMap;
use std::fmt;
use thiserror::Error;

/// 内容块 ID。普通块为 ULID（`01J...`）；类型定义为 `type:<type_id>`；元数据为 `meta:<name>`。
pub type BlockId = String;

/// 类型定义块的 ID 前缀。
pub const TYPE_BLOCK_PREFIX: &str = "type:";

/// 元数据块的 ID 前缀。
pub const META_BLOCK_PREFIX: &str = "meta:";

/// 从块 ID 取出类型 ID。
///
/// 块 ID 形如 `type:todo` → `Some("todo")`。普通内容块（ULID）与元数据块
/// （`meta:schema`）返回 `None`。
///
/// **存在的理由**：类型定义打平后（`SPEC-core-model.md` §1.2.1），类型 ID 不再
/// 重复存进载荷，而是由块 ID 隐含。这个函数是那条映射规则的**唯一**定义，
/// 避免各层各写一套前缀判断。
#[must_use]
pub fn type_id_from_block_id(block_id: &str) -> Option<&str> {
    block_id.strip_prefix(TYPE_BLOCK_PREFIX)
}

/// 由类型 ID 构造类型定义块的 ID。
#[must_use]
pub fn block_id_for_type(type_id: &str) -> String {
    format!("{TYPE_BLOCK_PREFIX}{type_id}")
}

/// 类型 ID（如 `todo`、`note`、`habit`）。
pub type TypeId = String;

/// 设备 ID。
///
/// **必须等长随机串**：合并算法的最终 tiebreak 用字典序比较 device_id，
/// 只有等长随机才能让字典序等价于随机序，避免设备 ID 的分配顺序影响胜负。
pub type DeviceId = String;

/// 标识符的合法字符集约束。
///
/// **属性 key** 与**枚举字面量**都要进类型定义扁平存储的路径段
/// （见 `docs/SPEC-core-model.md` §1.2.1），因此不能含 `/`。
/// 统一限定为 `[A-Za-z0-9_-]+`，长度 1..64。
///
/// [`ValueOption::label`]（显示名）**不受此约束**——它是自由文本。
#[must_use]
pub fn is_valid_identifier(s: &str) -> bool {
    !s.is_empty()
        && s.len() <= 64
        && s.bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-')
}

/// 属性值。
///
/// 使用**显式 tag**（`{"t":"Text","v":"..."}`）而非 untagged：untagged 下
/// `Text(String)` 与 `Enum(String)` 在反序列化时无法区分，会静默把枚举值变成普通文本。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(tag = "t", content = "v")]
pub enum Value {
    /// 普通文本
    Text(String),
    /// 数值
    Num(f64),
    /// 布尔
    Bool(bool),
    /// ISO8601 UTC 时间
    Date(String),
    /// 标签集合
    Tags(Vec<String>),
    /// 指向其他块的引用
    Ref(Vec<BlockId>),
    /// 枚举字面量。取值必须落在所属 [`PropDef::values`] 中。
    Enum(String),
}

impl Value {
    /// 取文本形式。非文本类型返回 `None`。
    #[must_use]
    pub fn as_text(&self) -> Option<&str> {
        match self {
            Self::Text(s) | Self::Date(s) | Self::Enum(s) => Some(s),
            _ => None,
        }
    }

    /// 取标签集合。非标签类型返回 `None`。
    #[must_use]
    pub fn as_tags(&self) -> Option<&[String]> {
        match self {
            Self::Tags(v) => Some(v),
            _ => None,
        }
    }

    /// 估算明文长度（字节）。用于 [`PropDef::max_len`] 校验。
    #[must_use]
    pub fn plain_len(&self) -> usize {
        match self {
            Self::Text(s) | Self::Date(s) | Self::Enum(s) => s.len(),
            Self::Num(_) | Self::Bool(_) => 8,
            Self::Tags(v) => v.iter().map(String::len).sum(),
            Self::Ref(v) => v.iter().map(String::len).sum(),
        }
    }

    /// 值里的数值是否都是**有限值**。
    ///
    /// `NaN` / `±Infinity` 会被 serde_json **序列化成 `null`（不报错）**，
    /// 而 `null` 反序列化回 `f64` 会失败 → **该 op 写得出去、读不回来**（静默损坏，
    /// 比直接报错更糟）。因此写入侧必须拒绝非有限值。
    ///
    /// 非 `Num` 变体恒为 `true`（只有数值才有有限性可言）。
    /// 见 `SPEC-core-model.md` §6 用例 20 / §7 INV-11。
    #[must_use]
    pub fn is_finite(&self) -> bool {
        match self {
            Self::Num(n) => n.is_finite(),
            _ => true,
        }
    }

    /// 值的**确定全序**。
    ///
    /// 仅用于仲裁元信息完全相同时的兜底（异常路径，见 [`crate::merge::resolve`]）：
    /// 这时两个候选来自同一来源的 lamport 复用，或同一写入的重传副本，
    /// 必须给出一个**与参数顺序无关**的确定结果，否则合并的交换律（INV-3）不成立。
    ///
    /// **不参与服务端仲裁**——中继看不到明文 `value`，无法比较它。
    ///
    /// 变体之间按声明序固定（`Text < Num < Bool < Date < Tags < Ref < Enum`）；
    /// 同变体内：`Text` / `Date` / `Enum` 按字符串字节序，`Num` 按 [`f64::total_cmp`]
    /// （IEEE 754 全序，`NaN` 与 `-0.0` 都有确定位置），`Bool` 按 `false < true`，
    /// `Tags` / `Ref` 按字典序（逐元素比，短者在前）。
    #[must_use]
    pub fn total_cmp(&self, other: &Self) -> Ordering {
        match (self, other) {
            (Self::Text(a), Self::Text(b)) => a.cmp(b),
            (Self::Num(a), Self::Num(b)) => a.total_cmp(b),
            (Self::Bool(a), Self::Bool(b)) => a.cmp(b),
            (Self::Date(a), Self::Date(b)) => a.cmp(b),
            (Self::Tags(a), Self::Tags(b)) => a.cmp(b),
            (Self::Ref(a), Self::Ref(b)) => a.cmp(b),
            (Self::Enum(a), Self::Enum(b)) => a.cmp(b),
            _ => variant_rank(self).cmp(&variant_rank(other)),
        }
    }
}

/// 枚举值的一个选项。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct ValueOption {
    /// 实际存储的字面量
    pub value: String,
    /// 显示名
    pub label: String,
    /// 颜色（`#RRGGBB` 或语义名）
    pub color: Option<String>,
    /// 终态（如 `done`）。终态可作为自动归档的触发条件。
    pub terminal: bool,
    /// 排序权重
    pub order: i32,
}

impl ValueOption {
    /// 构造一个非终态选项。
    #[must_use]
    pub fn new(value: &str, label: &str, order: i32) -> Self {
        Self {
            value: value.to_owned(),
            label: label.to_owned(),
            color: None,
            terminal: false,
            order,
        }
    }

    /// 校验枚举字面量是否符合字符集约束（`SPEC-core-model.md` §1.2.1）。
    ///
    /// 枚举**字面量**是程序标识符（要作类型定义扁平存储的路径段寻址），
    /// 显示名是 `label`（自由文本，不受此约束）。
    pub fn validate_literal(&self) -> Result<(), DefinitionError> {
        if is_valid_identifier(&self.value) {
            Ok(())
        } else {
            Err(DefinitionError::InvalidEnumLiteral {
                literal: self.value.clone(),
            })
        }
    }
}

/// 属性在 UI 上扮演的角色 —— 决定渲染方式。
///
/// 这是「**定义即数据**」的关键：卡片长什么样大部分由数据描述，
/// 代码只需要一个通用渲染器按 `ui_hint` 分派。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum UiHint {
    /// 卡片主标题
    Title,
    /// 正文块
    Body,
    /// 右上角小胶囊（状态）
    Badge,
    /// 行内标签
    Chip,
    /// 详情行
    Row,
    /// 数字计数器
    Counter,
    /// 只存不显示
    Hidden,
}

impl UiHint {
    /// 字面量（类型定义扁平存储用，见 `SPEC-core-model.md` §1.2.1）。
    #[must_use]
    pub fn as_literal(self) -> &'static str {
        match self {
            Self::Title => "Title",
            Self::Body => "Body",
            Self::Badge => "Badge",
            Self::Chip => "Chip",
            Self::Row => "Row",
            Self::Counter => "Counter",
            Self::Hidden => "Hidden",
        }
    }

    /// 从字面量解析。未知字面量返回 `None`。
    #[must_use]
    pub fn from_literal(s: &str) -> Option<Self> {
        match s {
            "Title" => Some(Self::Title),
            "Body" => Some(Self::Body),
            "Badge" => Some(Self::Badge),
            "Chip" => Some(Self::Chip),
            "Row" => Some(Self::Row),
            "Counter" => Some(Self::Counter),
            "Hidden" => Some(Self::Hidden),
            _ => None,
        }
    }
}

/// 谁有权写这个属性 —— 冲突避免的第一道防线。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Writer {
    /// 只有人（手机 / 编辑器）能写
    User,
    /// 只有 AI / 定时任务能写
    System,
}

impl fmt::Display for Writer {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::User => f.write_str("User"),
            Self::System => f.write_str("System"),
        }
    }
}

impl Writer {
    /// 字面量（类型定义扁平存储用，见 `SPEC-core-model.md` §1.2.1）。
    #[must_use]
    pub fn as_literal(self) -> &'static str {
        match self {
            Self::User => "User",
            Self::System => "System",
        }
    }

    /// 从字面量解析。未知字面量返回 `None`。
    #[must_use]
    pub fn from_literal(s: &str) -> Option<Self> {
        match s {
            "User" => Some(Self::User),
            "System" => Some(Self::System),
            _ => None,
        }
    }
}

/// 属性的值类型。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum ValueType {
    Text,
    Num,
    Bool,
    Date,
    Tags,
    Ref,
    /// 受 [`PropDef::values`] 约束，实际存储用 [`Value::Enum`]
    Enum,
}

impl ValueType {
    /// 该类型期望的值变体名（用于错误信息）。
    #[must_use]
    pub fn variant_name(self) -> &'static str {
        match self {
            Self::Text => "Text",
            Self::Num => "Num",
            Self::Bool => "Bool",
            Self::Date => "Date",
            Self::Tags => "Tags",
            Self::Ref => "Ref",
            Self::Enum => "Enum",
        }
    }

    /// 从字面量解析（类型定义扁平存储的取值映射，见 `SPEC-core-model.md` §1.2.1）。
    ///
    /// 字面量与 [`ValueType::variant_name`] 一致，未知字面量返回 `None`。
    #[must_use]
    pub fn from_literal(s: &str) -> Option<Self> {
        match s {
            "Text" => Some(Self::Text),
            "Num" => Some(Self::Num),
            "Bool" => Some(Self::Bool),
            "Date" => Some(Self::Date),
            "Tags" => Some(Self::Tags),
            "Ref" => Some(Self::Ref),
            "Enum" => Some(Self::Enum),
            _ => None,
        }
    }

    /// 校验一个值是否符合该类型。
    #[must_use]
    pub fn accepts(self, value: &Value) -> bool {
        matches!(
            (self, value),
            (Self::Text, Value::Text(_))
                | (Self::Num, Value::Num(_))
                | (Self::Bool, Value::Bool(_))
                | (Self::Date, Value::Date(_))
                | (Self::Tags, Value::Tags(_))
                | (Self::Ref, Value::Ref(_))
                | (Self::Enum, Value::Enum(_))
        )
    }
}

/// 一个属性的定义。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct PropDef {
    /// 属性名，全局唯一（同一 vault 内）
    pub key: String,
    /// 显示名
    pub label: String,
    pub value_type: ValueType,
    /// 非空即为枚举。**枚举属于属性，不属于类型**。
    pub values: Vec<ValueOption>,
    pub required: bool,
    /// 写入者分区
    pub writer: Writer,
    pub ui_hint: UiHint,
    /// 新建块时的默认值
    pub default_value: Option<Value>,
    /// 加密前明文字节上限。防止单条撑爆同步载荷。
    pub max_len: Option<u32>,
}

impl PropDef {
    /// 该属性是否为枚举属性。
    #[must_use]
    pub fn is_enum(&self) -> bool {
        self.value_type == ValueType::Enum
    }

    /// 校验属性 key 是否符合字符集约束（`SPEC-core-model.md` §1.2.1）。
    ///
    /// 属性 **key** 是程序标识符（要进类型定义扁平存储的路径段），显示名是 `label`
    /// （自由文本，可为中文）。这条约束的**产品含义**：`key` 是代码里用的稳定标识，
    /// `label` 才是给人看的名字——两者不可混用。
    pub fn validate_key(&self) -> Result<(), DefinitionError> {
        if is_valid_identifier(&self.key) {
            Ok(())
        } else {
            Err(DefinitionError::InvalidPropKey {
                key: self.key.clone(),
            })
        }
    }

    /// 校验值是否合法（类型、数值有限性、枚举取值、长度）。
    pub fn validate(&self, value: &Value) -> Result<(), ValueError> {
        if !self.value_type.accepts(value) {
            return Err(ValueError::TypeMismatch {
                key: self.key.clone(),
                expected: self.value_type,
                got: value_variant(value),
            });
        }
        // NaN / ±Infinity 在 serde_json 里被写成 `null`（不报错），但读不回来 →
        // 必须在这里挡住，否则该 op 会静默变成不可读的垃圾（用例 20 / INV-11）。
        if !value.is_finite() {
            return Err(ValueError::NotFinite {
                key: self.key.clone(),
            });
        }
        if let Some(max) = self.max_len {
            let len = value.plain_len();
            if len > max as usize {
                return Err(ValueError::TooLong {
                    key: self.key.clone(),
                    len,
                    max,
                });
            }
        }
        if self.is_enum() {
            if let Value::Enum(v) = value {
                if !self.values.iter().any(|o| &o.value == v) {
                    return Err(ValueError::NotInEnum {
                        key: self.key.clone(),
                        value: v.clone(),
                    });
                }
            }
        }
        Ok(())
    }
}

/// 排序方向。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum Dir {
    Asc,
    Desc,
}

impl Dir {
    /// 字面量（类型定义扁平存储用，见 `SPEC-core-model.md` §1.2.1）。
    #[must_use]
    pub fn as_literal(self) -> &'static str {
        match self {
            Self::Asc => "Asc",
            Self::Desc => "Desc",
        }
    }

    /// 从字面量解析。未知字面量返回 `None`。
    #[must_use]
    pub fn from_literal(s: &str) -> Option<Self> {
        match s {
            "Asc" => Some(Self::Asc),
            "Desc" => Some(Self::Desc),
            _ => None,
        }
    }
}

/// 排序键。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SortKey {
    pub prop: String,
    pub dir: Dir,
}

/// 排序规格。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct SortSpec {
    pub primary: SortKey,
    pub fallback: Option<SortKey>,
}

/// 一个类型的定义。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct TypeDef {
    pub type_id: TypeId,
    pub label: String,
    pub icon: Option<String>,
    /// 该类型允许的属性
    pub props: Vec<PropDef>,
    /// 新建块时的默认属性值
    pub defaults: Vec<(String, Value)>,
    pub sort_spec: SortSpec,
    pub schema_version: u32,
}

impl TypeDef {
    /// 按 key 取属性定义。
    #[must_use]
    pub fn prop(&self, key: &str) -> Option<&PropDef> {
        self.props.iter().find(|p| p.key == key)
    }

    /// 检查一次写入是否合法：属性存在、类型匹配、枚举取值合法、长度合规、
    /// **且写入者分区未被违反**（INV-7）。
    pub fn check_write(&self, key: &str, value: &Value, actor: Writer) -> Result<(), WriteError> {
        let prop = self
            .prop(key)
            .ok_or_else(|| WriteError::UnknownProperty { key: key.to_owned() })?;
        if prop.writer != actor {
            return Err(WriteError::WriterViolation {
                key: key.to_owned(),
                expected: prop.writer,
                actual: actor,
            });
        }
        prop.validate(value).map_err(WriteError::Value)
    }

    /// 校验类型定义本身是否自洽（`SPEC-core-model.md` §1.2.1）。
    ///
    /// 覆盖五件事：
    /// 1. 属性 key 合法（字符集 + 长度）且**不重复**
    /// 2. 枚举字面量合法且**不重复**
    /// 3. `PropDef.default_value` 符合该属性自身的类型与枚举取值
    /// 4. `defaults` 里的 key 必须是**已声明**的属性
    /// 5. `defaults` 里的值符合对应属性的类型
    ///
    /// 这是**定义写入前**的唯一校验入口——`check_write` 管的是"往某个属性写值"，
    /// 两者不是一回事。
    pub fn validate(&self) -> Result<(), DefinitionError> {
        let mut seen_props: BTreeMap<&str, ()> = BTreeMap::new();
        for prop in &self.props {
            prop.validate_key()?;
            if seen_props.insert(prop.key.as_str(), ()).is_some() {
                return Err(DefinitionError::DuplicateProp {
                    key: prop.key.clone(),
                });
            }

            let mut seen_values: BTreeMap<&str, ()> = BTreeMap::new();
            for option in &prop.values {
                option.validate_literal()?;
                if seen_values.insert(option.value.as_str(), ()).is_some() {
                    return Err(DefinitionError::DuplicateValueOption {
                        prop: prop.key.clone(),
                        literal: option.value.clone(),
                    });
                }
            }

            // ⚠️ **枚举选项属于属性** —— 若 `value_type` 不是 `Enum`，
            //    这些选项永远无法被写入（写入路径只接受 `Value::Enum`）→ 定义自相矛盾。
            if !prop.values.is_empty() && prop.value_type != ValueType::Enum {
                return Err(DefinitionError::EnumValuesWithoutEnumType {
                    key: prop.key.clone(),
                });
            }

            if let Some(default_value) = &prop.default_value {
                prop.validate(default_value).map_err(|e| {
                    DefinitionError::InvalidDefaultValue {
                        key: prop.key.clone(),
                        reason: e.to_string(),
                    }
                })?;
            }
        }

        let mut seen_defaults: BTreeMap<&str, ()> = BTreeMap::new();
        for (key, value) in &self.defaults {
            if seen_defaults.insert(key.as_str(), ()).is_some() {
                return Err(DefinitionError::DuplicateDefault {
                    key: key.clone(),
                });
            }
            let prop = self
                .prop(key)
                .ok_or_else(|| DefinitionError::UnknownDefaultProp { key: key.clone() })?;
            prop.validate(value).map_err(|e| DefinitionError::InvalidDefaultValue {
                key: key.clone(),
                reason: e.to_string(),
            })?;
        }

        Ok(())
    }
}

/// 内容块：只含身份与时间，**不含业务字段**。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Block {
    pub id: BlockId,
    pub type_id: TypeId,
    /// wall clock，仅用于显示
    pub created_at: i64,
    /// wall clock，仅用于显示
    pub updated_at: i64,
    /// 是否已删除（墓碑）
    pub deleted: bool,
    /// 删除时间（wall clock，仅用于显示）
    pub deleted_at: i64,
    /// 删除的仲裁元信息。**墓碑永不清理**。
    pub deleted_lamport: u64,
    pub deleted_device: DeviceId,
    pub deleted_instance: String,
}

impl Block {
    /// 构造一个新建块。
    #[must_use]
    pub fn new(id: BlockId, type_id: TypeId, ts: i64) -> Self {
        Self {
            id,
            type_id,
            created_at: ts,
            updated_at: ts,
            deleted: false,
            deleted_at: 0,
            deleted_lamport: 0,
            deleted_device: String::new(),
            deleted_instance: String::new(),
        }
    }
}

/// 一个属性的当前值。
///
/// ## 属性级墓碑（`SPEC-core-model.md` §3.6.2）
///
/// `deleted == true` 时本行是**属性级墓碑**：该属性已删除，但**块本身还在**。
/// 墓碑行**仍然带着最后一次的值** —— 那个值**不参与**属性级仲裁
/// （墓碑行的生效事件是「删除事件」），但它让**恢复只是状态翻转、零数据搬运**（§3.6.5）。
///
/// ⚠️ 与块级规则**不同**（层级不同，**删除的粒度决定谁能撤销它**）：
/// - **块级**：墓碑在 `Block` 上，属性写入**不触碰**它 → 普通编辑**不能**复活块（§3.3.1）。
/// - **属性级**：墓碑在 `Property` 上，与同属性的写入**平等仲裁** → 写一次即复活（§3.6.3）。
///
/// ⚠️ **缺省**：`deleted = false`、`deleted_lamport = 0`、`deleted_device = ""`、
/// `deleted_instance = ""`、`deleted_at = 0`。**新写入的属性一律 `deleted = false`**
/// —— 复活就是一次普通写入。
///
/// ⚠️ **墓碑永不清理**（D14）的载体是 **oplog / 服务端 `block_property_history`**，
///    **不是**这一行当前状态 —— 复活会把墓碑的仲裁元信息从当前状态行里清掉，
///    但历史仍在 oplog 里（§3.4）。
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Property {
    pub block_id: BlockId,
    pub key: String,
    pub value: Value,
    /// 合并仲裁用（逻辑时钟）
    pub lamport: u64,
    pub device_id: DeviceId,
    /// 同设备多实例的 tiebreak
    pub instance: String,
    /// wall clock，仅用于显示排序
    pub ts: i64,
    /// 【v1.5】属性级墓碑：该属性已删除，但块本身还在。
    #[serde(default)]
    pub deleted: bool,
    /// 【v1.5】属性级删除的仲裁元信息（与块级**同构**）。
    #[serde(default)]
    pub deleted_lamport: u64,
    /// 【v1.5】属性级删除的写入设备（仲裁三要素之一）。
    #[serde(default)]
    pub deleted_device: DeviceId,
    /// 【v1.5】属性级删除的设备实例（仲裁三要素之一）。
    #[serde(default)]
    pub deleted_instance: String,
    /// 【v1.6】属性级删除时间（wall clock，仅用于回收站可见期，**不参与仲裁**）。
    #[serde(default)]
    pub deleted_at: i64,
}

impl Property {
    /// 构造一个属性值。
    ///
    /// 新建属性的墓碑字段一律取缺省（`deleted = false`）—— **存活**是唯一初始状态。
    #[must_use]
    pub fn new(
        block_id: BlockId,
        key: &str,
        value: Value,
        lamport: u64,
        device_id: DeviceId,
        instance: &str,
        ts: i64,
    ) -> Self {
        Self {
            block_id,
            key: key.to_owned(),
            value,
            lamport,
            device_id,
            instance: instance.to_owned(),
            ts,
            deleted: false,
            deleted_lamport: 0,
            deleted_device: String::new(),
            deleted_instance: String::new(),
            deleted_at: 0,
        }
    }

    /// 把该属性转成**属性级墓碑**（`SPEC-core-model.md` §3.6.2）。
    ///
    /// 值保留（最后一次的值）—— 恢复后可直接显示，**无需重新上传**（§3.6.5）。
    ///
    /// ⚠️ `lamport` 必须**大于**该属性当前生效事件的 lamport，
    ///    否则墓碑会被现存的写入压过 → 删除不生效（§3.6.3）。
    ///
    /// @param lamport 删除事件的逻辑时钟
    /// @param device_id 删除事件的写入设备（仲裁三要素之一）
    /// @param instance 删除事件的设备实例（仲裁三要素之一）
    /// @param deleted_at 删除时间（wall clock，**仅显示** / 回收站可见期，不参与仲裁）
    #[must_use]
    pub fn to_tombstone(
        &self,
        lamport: u64,
        device_id: DeviceId,
        instance: &str,
        deleted_at: i64,
    ) -> Self {
        let mut out = self.clone();
        out.deleted = true;
        out.deleted_lamport = lamport;
        out.deleted_device = device_id;
        out.deleted_instance = instance.to_owned();
        out.deleted_at = deleted_at;
        out
    }

    /// 复活该属性（撤销属性级删除）—— 写 `deleted = false` + **清空**删除元信息。
    ///
    /// ⚠️ 这就是 §3.6.5 的 **Undo 路径**：属性级删除**再写一次即复活**。
    /// 删除元信息被清空 → 之后的写入**不会**再被旧墓碑压制。
    ///
    /// ⚠️ 与块级撤销**不同**：块级必须走**显式的块级状态写入**（恢复事件），
    ///    属性级复活**就是一次普通写入**（层级不同 → 规则不同，不是不一致）。
    ///
    /// @param value 复活后的新值
    /// @param lamport 新写入的逻辑时钟（**必须大于**墓碑的 `deleted_lamport`）
    /// @param device_id 新写入的设备
    /// @param instance 新写入的设备实例
    /// @param ts 墙钟（仅显示）
    #[must_use]
    pub fn revived(
        &self,
        value: Value,
        lamport: u64,
        device_id: DeviceId,
        instance: &str,
        ts: i64,
    ) -> Self {
        Self::new(
            self.block_id.clone(),
            &self.key,
            value,
            lamport,
            device_id,
            instance,
            ts,
        )
    }
}

/// 值校验错误。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum ValueError {
    /// 类型不匹配
    #[error("属性 `{key}` 期望类型 {expected:?}，实际为 {got}")]
    TypeMismatch {
        key: String,
        expected: ValueType,
        got: &'static str,
    },
    /// 枚举取值不在允许集合内
    #[error("属性 `{key}` 的取值 `{value}` 不在允许的枚举集合内")]
    NotInEnum { key: String, value: String },
    /// 超出长度上限
    #[error("属性 `{key}` 长度 {len} 字节，超出上限 {max}")]
    TooLong { key: String, len: usize, max: u32 },
    /// 数值不是有限值（NaN / ±Infinity）
    ///
    /// 这种值**序列化时不报错**（serde_json 写成 `null`），但**反序列化会失败** →
    /// 该 op 写得出去、读不回来。因此必须在写入侧拒绝。
    #[error("属性 `{key}` 的数值必须是有限值（不能是 NaN 或 ±Infinity）")]
    NotFinite { key: String },
}

/// 写入校验错误。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum WriteError {
    /// 属性未在类型定义中声明
    #[error("属性 `{key}` 未在类型定义中声明")]
    UnknownProperty { key: String },
    /// 写入者分区被违反（INV-7）
    #[error("属性 `{key}` 的写入者分区被违反：期望 {expected}，实际 {actual}")]
    WriterViolation {
        key: String,
        expected: Writer,
        actual: Writer,
    },
    /// 值本身不合法
    #[error("{0}")]
    Value(#[from] ValueError),
}

/// 取值变体名（用于错误信息）。
fn value_variant(value: &Value) -> &'static str {
    match value {
        Value::Text(_) => "Text",
        Value::Num(_) => "Num",
        Value::Bool(_) => "Bool",
        Value::Date(_) => "Date",
        Value::Tags(_) => "Tags",
        Value::Ref(_) => "Ref",
        Value::Enum(_) => "Enum",
    }
}

/// 值变体的排序权重（用于 [`Value::total_cmp`] 的跨变体比较）。
fn variant_rank(value: &Value) -> u8 {
    match value {
        Value::Text(_) => 0,
        Value::Num(_) => 1,
        Value::Bool(_) => 2,
        Value::Date(_) => 3,
        Value::Tags(_) => 4,
        Value::Ref(_) => 5,
        Value::Enum(_) => 6,
    }
}

/// 类型定义自洽性校验错误。
///
/// 与 [`WriteError`] 的区别：那个管「往某个属性写一个值」，这个管
/// **类型定义本身是否合法**（key 是否合法、是否重复、默认值是否自洽）。
#[derive(Debug, Clone, PartialEq, Eq, Error)]
pub enum DefinitionError {
    /// 属性 key 不符合字符集约束
    #[error("属性 key `{key}` 不合法：只允许 `[A-Za-z0-9_-]`，长度 1..=64")]
    InvalidPropKey {
        /// 出问题的属性 key
        key: String,
    },
    /// 枚举字面量不符合字符集约束
    #[error("枚举字面量 `{literal}` 不合法：只允许 `[A-Za-z0-9_-]`，长度 1..=64")]
    InvalidEnumLiteral {
        /// 出问题的枚举字面量
        literal: String,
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
    /// 带枚举选项的属性，其值类型却不是 `Enum`
    ///
    /// ⚠️ **枚举选项属于属性**（`PropDef::values`）—— 若属性的 `value_type` 不是
    /// `Enum`，那些选项**永远无法被写入**（写入路径只接受 `Value::Enum`），
    /// 定义自相矛盾 → 必须拒绝。
    #[error("属性 `{key}` 声明了枚举选项，但它的值类型不是 Enum")]
    EnumValuesWithoutEnumType {
        /// 出问题的属性 key
        key: String,
    },
    /// 默认属性值引用了未声明的属性
    #[error("默认属性值引用了未声明的属性 `{key}`")]
    UnknownDefaultProp {
        /// 出问题的属性 key
        key: String,
    },
    /// 同一默认属性值重复定义
    #[error("类型定义中默认属性值 `{key}` 重复定义")]
    DuplicateDefault {
        /// 重复的属性 key
        key: String,
    },
    /// 默认值不合法
    #[error("属性 `{key}` 的默认值不合法：{reason}")]
    InvalidDefaultValue {
        /// 出问题的属性 key
        key: String,
        /// 原因
        reason: String,
    },
}
